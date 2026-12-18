/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.nodes.ide.relex;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexOptions;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.ModeStack;
import de.splatgames.aether.nodes.lex.ModeTable;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenStream;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Rebuilds the affected token interval after one contiguous source-text change.
 *
 * <p>The relexer backs up over tokens whose recorded lookahead reached the edit, then finds a restartable recorded mode
 * state. It scans the edited unit from that point and reuses the previous suffix after the first matching token offset
 * and mode state. Prefix and suffix diagnostics are retargeted to the edited unit. Full tokenization remains the
 * semantic reference: every returned {@link RelexResult#tokens()} is observably equal to {@link #tokenize(SourceUnit)}
 * when the supplied {@link TextDelta} describes the edit and the lexer is translation-local.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=relexAfterEdit :
 * final ModeTable states = ModeTable.create(LexOptions.defaults().initialModes());
 * final IncrementalRelexer relexer = IncrementalRelexer.of(LEXER, KINDS.vocabulary(),
 *         LexOptions.defaults().withStates(states).withLookahead(true));
 * final TokenBuffer before = relexer.tokenize(SourceUnit.standalone(SourceText.of("demo", "a + b")));
 * final TextReplacement edit = new TextReplacement(TextRange.of(4, 5), "cd");
 * final SourceUnit after = SourceUnit.standalone(SourceText.of("demo", edit.applyTo("a + b")));
 * final RelexResult result = relexer.relex(before, after, TextDelta.of(edit));
 * return RelexVerifier.firstDifference(result.tokens(), relexer.tokenize(after)) == null;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The previous buffer must have been tokenized with the same vocabulary identity, mode table and complete-unit
 * recording settings. The new unit may belong to another source map; copied diagnostic spans naming the previous unit
 * are retargeted to it. The delta is checked against both text lengths, but the texts themselves are not compared
 * because that would make every edit linear in the complete text. A length-consistent delta that does not describe the
 * actual change can therefore produce a valid token buffer that differs from a full tokenization; use
 * {@link RelexVerifier} to
 * detect that caller error.
 *
 * <p>Translation locality is an additional requirement on the supplied lexer: after a uniform offset translation,
 * matching source text and starting modes must produce the same kinds, virtual tokens, diagnostics and mode payloads.
 * Only token and diagnostic positions may change by that translation. In particular, lexical output and diagnostic
 * messages must not encode absolute offsets or derive output from {@code rangeStart()} or direct {@code text()} reads.
 * A mode reported as restartable must satisfy this requirement when scanning resumes at a matching token with that
 * mode. {@link Lexer#isRestartable(ModeStack)} alone does not establish translation locality; callers can use
 * {@link RelexVerifier} to detect a lexer that violates it.
 *
 * <p>Run-level token limits, mode-depth reporting, lexer-contract diagnostics and EOF-only diagnostics cannot be
 * resumed exactly through the public lexer stream. Those cases use full tokenization and return a result whose
 * {@link RelexResult#incremental()} is false. A non-zero offset shift that would copy an old diagnostic tail also
 * uses full tokenization so arbitrary diagnostic message content is not reused at a different offset.
 *
 * <h2>Cancellation and performance</h2>
 * Prefix searches and copies poll cancellation at intervals of at most
 * {@link LexOptions#CANCELLATION_INTERVAL} tokens. The lexer stream uses the same bound. Cancellation leaves no mutable
 * result, although the shared append-only {@link ModeTable} may retain states interned before cancellation. The final
 * {@link TokenBuffer.Builder#build(int)} pass recomputes derived flags over the complete result and is not cancellable.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe when the supplied {@link Lexer} honors its statelessness contract. The mode
 * table referenced by the options is append-only and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tokenizer
 * @see RelexVerifier
 */
@ApiStatus.Experimental
public final class IncrementalRelexer {

    /**
     * Stateless lexer callback used for full and incremental scans.
     */
    @NotNull
    private final Lexer lexer;

    /**
     * Vocabulary identity governing token kinds.
     */
    @NotNull
    private final Vocabulary vocabulary;

    /**
     * Complete-unit options with state and lookahead recording enabled.
     */
    @NotNull
    private final LexOptions options;

    /**
     * Captures one validated immutable relexer configuration.
     *
     * @param lexer the stateless lexer callback
     * @param vocabulary the token-kind vocabulary
     * @param options the complete-unit recording and limit options
     */
    private IncrementalRelexer(@NotNull final Lexer lexer, @NotNull final Vocabulary vocabulary,
                               @NotNull final LexOptions options) {
        this.lexer = lexer;
        this.vocabulary = vocabulary;
        this.options = options;
    }

    /**
     * Creates a relexer with the restart metadata required for incremental work.
     *
     * @param lexer the stateless lexer callback
     * @param vocabulary the token-kind vocabulary
     * @param options complete-unit options that record mode states and lookahead extents
     * @return a new immutable relexer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if states or lookahead are not recorded, or a sub-range is configured
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new", pure = true)
    public static IncrementalRelexer of(@NotNull final Lexer lexer, @NotNull final Vocabulary vocabulary,
                                        @NotNull final LexOptions options) {
        Objects.requireNonNull(lexer, "lexer");
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(options, "options");
        if (!options.recordsStates()) {
            throw new IllegalArgumentException(
                    "options must record mode states: use LexOptions.withStates(table)");
        }
        if (!options.recordsLookahead()) {
            throw new IllegalArgumentException(
                    "options must record lookahead extents: use LexOptions.withLookahead(true)");
        }
        if (options.hasRange()) {
            throw new IllegalArgumentException("options must cover the whole unit; remove withRange");
        }
        return new IncrementalRelexer(lexer, vocabulary, options);
    }

    /**
     * Returns the stateless lexer callback used for every scan.
     *
     * @return the exact configured lexer
     */
    @NotNull
    @Contract(pure = true)
    public Lexer lexer() {
        return this.lexer;
    }

    /**
     * Returns the vocabulary governing every input and output buffer.
     *
     * @return the exact configured vocabulary
     */
    @NotNull
    @Contract(pure = true)
    public Vocabulary vocabulary() {
        return this.vocabulary;
    }

    /**
     * Returns the complete-unit lexer options used as the base for every operation.
     *
     * @return the exact configured immutable options
     */
    @NotNull
    @Contract(pure = true)
    public LexOptions options() {
        return this.options;
    }

    /**
     * Fully tokenizes a source unit with the configured incremental columns.
     *
     * <p>The previous buffer passed to {@link #relex(TokenBuffer, SourceUnit, TextDelta)} normally comes from a call to
     * {@link #tokenize(SourceUnit)}, preserving the required vocabulary and mode-table identities.
     *
     * @param unit the complete source unit to tokenize
     * @return a new complete token buffer
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalStateException if the unit text cannot be materialized
     * @throws de.splatgames.aether.nodes.lex.LexerContractException if the configured policy is
     *         {@link de.splatgames.aether.nodes.lex.GrammarBugPolicy#THROW} and the lexer violates its contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if the configured cancellation source is cancelled
     */
    @NotNull
    @CheckReturnValue
    public TokenBuffer tokenize(@NotNull final SourceUnit unit) {
        return this.tokenize(unit, Cancellation.NONE);
    }

    /**
     * Fully tokenizes a source unit with combined configured and call cancellation.
     *
     * @param unit the complete source unit to tokenize
     * @param cancellation additional cancellation for this call
     * @return a new complete token buffer
     * @throws NullPointerException if {@code unit} or {@code cancellation} is {@code null}
     * @throws IllegalStateException if the unit text cannot be materialized
     * @throws de.splatgames.aether.nodes.lex.LexerContractException if the configured policy is
     *         {@link de.splatgames.aether.nodes.lex.GrammarBugPolicy#THROW} and the lexer violates its contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if either cancellation source is cancelled
     */
    @NotNull
    @CheckReturnValue
    public TokenBuffer tokenize(@NotNull final SourceUnit unit, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(cancellation, "cancellation");
        final Cancellation combined = Cancellation.anyOf(this.options.cancellation(), cancellation);
        return Tokenizer.tokenize(unit, this.vocabulary, this.lexer, this.options.withCancellation(combined));
    }

    /**
     * Relexes one edited complete unit without additional call cancellation.
     *
     * @param previous the complete tokens before the edit
     * @param unit the complete source unit after the edit
     * @param delta the contiguous interval changed by the edit
     * @return a new result equal to full tokenization when {@code delta} describes the edit and the lexer is
     *         translation-local
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the previous buffer is incompatible or the delta does not fit both text
     *                                  lengths
     * @throws IllegalStateException if either unit text cannot be materialized
     * @throws de.splatgames.aether.nodes.lex.LexerContractException if the configured policy is
     *         {@link de.splatgames.aether.nodes.lex.GrammarBugPolicy#THROW} and the lexer violates its contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if the configured cancellation source is cancelled
     */
    @NotNull
    @CheckReturnValue
    public RelexResult relex(@NotNull final TokenBuffer previous, @NotNull final SourceUnit unit,
                             @NotNull final TextDelta delta) {
        return this.relex(previous, unit, delta, Cancellation.NONE);
    }

    /**
     * Relexes one edited complete unit with combined configured and call cancellation.
     *
     * <p>Cancellation is observed before any proportional scan, while copying token ranges and during lexer streaming.
     * The final derived-flag pass is not cancellable.
     *
     * @param previous the complete tokens before the edit
     * @param unit the complete source unit after the edit
     * @param delta the contiguous interval changed by the edit
     * @param cancellation additional cancellation for this call
     * @return a new result equal to full tokenization when {@code delta} describes the edit and the lexer is
     *         translation-local
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the previous buffer is incompatible or the delta does not fit both text
     *                                  lengths
     * @throws IllegalStateException if either unit text cannot be materialized
     * @throws de.splatgames.aether.nodes.lex.LexerContractException if the configured policy is
     *         {@link de.splatgames.aether.nodes.lex.GrammarBugPolicy#THROW} and the lexer violates its contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if either cancellation source is cancelled
     */
    @NotNull
    @CheckReturnValue
    @SuppressWarnings("ReferenceEquality")
    public RelexResult relex(@NotNull final TokenBuffer previous, @NotNull final SourceUnit unit,
                             @NotNull final TextDelta delta, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(delta, "delta");
        Objects.requireNonNull(cancellation, "cancellation");
        this.validate(previous, unit, delta);

        final Cancellation combined = Cancellation.anyOf(this.options.cancellation(), cancellation);
        combined.checkCancelled();
        final int previousSize = previous.size();
        if (hasRunLevelDiagnostic(previous.diagnostics(), combined)) {
            return this.fullFallback(unit, cancellation, previousSize);
        }

        final int editStart = delta.start();
        final int candidate = previous.indexAt(editStart);
        int first = candidate;
        boolean affected = false;
        int scanned = 0;
        for (int index = candidate; index >= 0; index--) {
            if (previous.lookaheadEnd(index) >= editStart) {
                first = index;
                affected = true;
            }
            scanned++;
            if (scanned == LexOptions.CANCELLATION_INTERVAL) {
                combined.checkCancelled();
                scanned = 0;
            }
        }
        if (!affected) {
            first = candidate;
        }

        final ModeTable table = Objects.requireNonNull(this.options.states(), "options.states");
        while (first > 0 && !isRestartable(previous, first, table)) {
            first--;
            scanned++;
            if (scanned == LexOptions.CANCELLATION_INTERVAL) {
                combined.checkCancelled();
                scanned = 0;
            }
        }
        while (first > 0 && previous.start(first - 1) == previous.start(first)) {
            first--;
            scanned++;
            if (scanned == LexOptions.CANCELLATION_INTERVAL) {
                combined.checkCancelled();
                scanned = 0;
            }
        }
        final ModeStack modes = first == 0 ? this.options.initialModes() : table.stack(previous.state(first));

        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, this.vocabulary)
                .recordStates(table)
                .recordLookahead();
        builder.appendShifted(previous, 0, first, 0, combined);

        final LexOptions streamOptions = this.options
                .withRange(previous.start(first), LexOptions.TO_END)
                .withInitialModes(modes)
                .withCancellation(combined);
        final TokenStream stream = Tokenizer.stream(unit, this.vocabulary, this.lexer, streamOptions);
        int inserted = 0;
        int synchronizedAt = -1;
        int precedingStart = -1;
        boolean hasPreceding = false;
        while (stream.advance()) {
            final int tokenStart = stream.start();
            if (stream.kind().isEof()) {
                if (!stream.diagnostics().isEmpty()) {
                    return this.fullFallback(unit, cancellation, previousSize);
                }
                break;
            }
            if (hasRunLevelDiagnostic(stream.diagnostics(), combined)) {
                return this.fullFallback(unit, cancellation, previousSize);
            }

            final boolean firstAtStart = !hasPreceding || precedingStart != tokenStart;
            if (tokenStart >= delta.newEnd() && firstAtStart && stream.state() != ModeTable.UNINTERNED) {
                final int oldStart = tokenStart - delta.shift();
                int oldIndex = previous.indexAt(oldStart);
                while (oldIndex > 0 && previous.start(oldIndex - 1) == oldStart) {
                    oldIndex--;
                    scanned++;
                    if (scanned == LexOptions.CANCELLATION_INTERVAL) {
                        combined.checkCancelled();
                        scanned = 0;
                    }
                }
                if (previous.start(oldIndex) == oldStart && previous.state(oldIndex) == stream.state()) {
                    synchronizedAt = oldIndex;
                    break;
                }
            }

            builder.add(stream.kind(), tokenStart, stream.flags(), stream.state(), stream.lookaheadEnd());
            for (final Diagnostic diagnostic : stream.diagnostics()) {
                builder.diagnostic(diagnostic);
            }
            inserted++;
            if (first + inserted >= this.options.maxTokens()) {
                return this.fullFallback(unit, cancellation, previousSize);
            }
            precedingStart = tokenStart;
            hasPreceding = true;
        }

        if (synchronizedAt >= 0) {
            final int copiedNonEof = previousSize - 1 - synchronizedAt;
            if (first + inserted + copiedNonEof >= this.options.maxTokens()
                    || (delta.shift() != 0 && hasDiagnostics(previous, synchronizedAt, previousSize, combined))) {
                return this.fullFallback(unit, cancellation, previousSize);
            }
            builder.appendShifted(previous, synchronizedAt, previousSize, delta.shift(), combined);
            final TokenBuffer tokens = builder.build(unit.length());
            return new RelexResult(tokens, first, synchronizedAt - first, inserted, true, true);
        }

        final TokenBuffer tokens = builder.build(unit.length());
        return new RelexResult(tokens, first, previousSize - first, tokens.size() - first, false, true);
    }

    /**
     * Validates identities, recording columns, full-unit coverage and delta lengths in public contract order.
     *
     * @param previous the previous complete buffer
     * @param unit the edited complete unit
     * @param delta the claimed edit interval
     * @throws IllegalArgumentException if any compatibility rule fails
     */
    @SuppressWarnings("ReferenceEquality")
    private void validate(@NotNull final TokenBuffer previous, @NotNull final SourceUnit unit,
                          @NotNull final TextDelta delta) {
        if (previous.vocabulary() != this.vocabulary) {
            throw new IllegalArgumentException("previous tokens use a different vocabulary");
        }
        if (!previous.hasStates() || !previous.hasLookahead()) {
            throw new IllegalArgumentException(
                    "previous tokens lack incremental data: tokenize with this relexer's options");
        }
        if (previous.modeTable() != this.options.states()) {
            throw new IllegalArgumentException("previous tokens use a different mode table");
        }
        if (previous.startOffset() != 0 || previous.endOffset() != previous.source().length()) {
            throw new IllegalArgumentException("previous tokens must cover their whole unit");
        }

        final int oldLength = previous.endOffset();
        final int newLength = unit.length();
        if (delta.oldEnd() > oldLength || delta.newEnd() > newLength
                || newLength - delta.newEnd() != oldLength - delta.oldEnd()) {
            throw new IllegalArgumentException("delta " + delta + " does not fit texts of length "
                    + oldLength + " and " + newLength);
        }
    }

    /**
     * Reports whether the previous token state can restart a stream exactly.
     *
     * @param previous the previous buffer
     * @param index the candidate token index
     * @param table the shared mode table
     * @return {@code true} for an interned state accepted by the lexer
     */
    private boolean isRestartable(@NotNull final TokenBuffer previous, final int index,
                                  @NotNull final ModeTable table) {
        final int state = previous.state(index);
        return state != ModeTable.UNINTERNED && this.lexer.isRestartable(table.stack(state));
    }

    /**
     * Detects diagnostics in a token interval that a shifted tail would otherwise copy.
     *
     * @param tokens the previous complete token buffer
     * @param from the inclusive first copied token index
     * @param to the exclusive copied-token limit
     * @param cancellation cancellation checked while scanning the token interval
     * @return {@code true} when a shifted diagnostic must be regenerated by a full run
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean hasDiagnostics(@NotNull final TokenBuffer tokens, final int from, final int to,
                                          @NotNull final Cancellation cancellation) {
        int scanned = 0;
        for (int index = from; index < to; index++) {
            if (!tokens.diagnostics(index).isEmpty()) {
                return true;
            }
            scanned++;
            if (scanned == LexOptions.CANCELLATION_INTERVAL) {
                cancellation.checkCancelled();
                scanned = 0;
            }
        }
        return false;
    }

    /**
     * Detects diagnostics whose once-per-run or absolute state cannot be resumed.
     *
     * @param diagnostics diagnostics attached to a buffer or stream token
     * @param cancellation cancellation checked while scanning a potentially large list
     * @return {@code true} when exact incremental reproduction requires a full run
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    private static boolean hasRunLevelDiagnostic(@NotNull final List<Diagnostic> diagnostics,
                                                 @NotNull final Cancellation cancellation) {
        int scanned = 0;
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.code() == LexCodes.TOO_MANY_TOKENS
                    || diagnostic.code() == LexCodes.MODE_DEPTH_EXCEEDED
                    || diagnostic.code() == LexCodes.LEXER_CONTRACT_VIOLATED) {
                return true;
            }
            scanned++;
            if (scanned == LexOptions.CANCELLATION_INTERVAL) {
                cancellation.checkCancelled();
                scanned = 0;
            }
        }
        return false;
    }

    /**
     * Produces the exact reference result when incremental assembly cannot preserve run-level behavior.
     *
     * @param unit the edited unit
     * @param cancellation additional call cancellation
     * @param previousSize the complete previous token count
     * @return a full-tokenization result marked non-incremental
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws de.splatgames.aether.nodes.lex.LexerContractException if throwing contract policy observes a lexer
     *                                                               violation
     */
    @NotNull
    private RelexResult fullFallback(@NotNull final SourceUnit unit, @NotNull final Cancellation cancellation,
                                     final int previousSize) {
        final TokenBuffer tokens = this.tokenize(unit, cancellation);
        return new RelexResult(tokens, 0, previousSize, tokens.size(), false, false);
    }

    /**
     * Returns a bounded summary through the immutable lexer options.
     *
     * @return the configured options without lexer or vocabulary identity details
     */
    @NotNull
    @Override
    public String toString() {
        return "IncrementalRelexer[" + this.options + "]";
    }
}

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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Runs hand-written lexers into immutable buffers or a pull-based token stream.
 *
 * <p>The driver enforces progress, registry ownership and real-token rules before a scan is made visible. Malformed
 * source is represented by language error tokens and diagnostics. A lexer implementation bug follows
 * {@link GrammarBugPolicy}: production runs stop with {@code AN0108} and a lossless fallback token, while tests may
 * request the unchanged {@link LexerContractException}. Cancellation always propagates unchanged.
 *
 * <h2>Ranges and coverage</h2>
 * Every output covers exactly the selected half-open source-unit range in UTF-16 offsets and ends with one EOF token.
 * Token limits count real and virtual tokens but exclude the fallback error token and EOF. A limit reports
 * {@code AN0106}, closes the uncovered suffix with an error token and skips {@link Lexer#finish(LexContext)} only
 * when source or a final virtual token remains unaccepted. A run that exactly fills its budget otherwise completes
 * normally.
 *
 * <h2>Restarting</h2>
 * {@link #stream(SourceUnit, Vocabulary, Lexer, LexOptions)} exposes modes at every token start. State and lookahead
 * columns can additionally be recorded in a buffer for later restart selection. {@link #relexFrom(TokenBuffer, int,
 * ModeStack, Lexer, LexOptions)} preserves an existing prefix and scans only its suffix; it does not perform resync or
 * shifted-token reuse.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=restartFromState :
 * final ModeStack base = ModeStack.of(new Interpolation(0));
 * final ModeTable states = ModeTable.create(base);
 * final LexOptions options = LexOptions.defaults()
 *         .withInitialModes(base)
 *         .withStates(states)
 *         .withLookahead(true);
 * final TokenBuffer tokens = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
 * final int state = tokens.state(0);
 * final TokenStream suffix = Tokenizer.stream(unit, KINDS.vocabulary(), LEXER,
 *         options.withRange(tokens.start(0), tokens.endOffset())
 *                 .withInitialModes(states.stack(state)));
 * return suffix.advance();
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=relexSuffix :
 * final ModeStack base = ModeStack.of(new Interpolation(0));
 * final ModeTable states = ModeTable.create(base);
 * final LexOptions options = LexOptions.defaults().withInitialModes(base).withStates(states);
 * final TokenBuffer original = Tokenizer.tokenize(unit, KINDS.vocabulary(), LEXER, options);
 * final TokenBuffer relexed = Tokenizer.relexFrom(original, 0, states.stack(original.state(0)),
 *         LEXER, options);
 * return relexed.dump();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Static methods retain no shared mutable state and may run concurrently on distinct inputs. A supplied lexer is
 * stateless, and a shared {@link ModeTable} is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lexer
 * @see TokenBuffer
 * @see TokenStream
 */
public final class Tokenizer {

    /**
     * Prevents construction of the stateless facade.
     */
    private Tokenizer() {
        throw new AssertionError("no instances");
    }

    /**
     * Tokenizes a complete immutable text in a fresh single-unit source map with default options.
     *
     * <p>Diagnostic spans in the result refer to the ad-hoc unit created by this call.
     *
     * @param text the immutable source text
     * @param vocabulary the vocabulary governing token kinds
     * @param lexer the stateless scanner callback
     * @return a new immutable token buffer covering the complete text
     * @throws NullPointerException if an argument is {@code null}
     * @throws LexerContractException if the default policy is replaced internally by a throwing policy
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new")
    public static TokenBuffer tokenize(@NotNull final SourceText text, @NotNull final Vocabulary vocabulary,
                                       @NotNull final Lexer lexer) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(lexer, "lexer");
        return tokenize(SourceUnit.standalone(text), vocabulary, lexer, LexOptions.defaults());
    }

    /**
     * Tokenizes a complete source unit with default options.
     *
     * @param unit the source unit to scan
     * @param vocabulary the vocabulary governing token kinds
     * @param lexer the stateless scanner callback
     * @return a new immutable token buffer covering the complete unit
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if the source unit can no longer materialize its text
     * @throws LexerContractException if the active contract policy is {@link GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new")
    public static TokenBuffer tokenize(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary,
                                       @NotNull final Lexer lexer) {
        return tokenize(unit, vocabulary, lexer, LexOptions.defaults());
    }

    /**
     * Tokenizes a validated source-unit range according to immutable run options.
     *
     * <p>A pre-cancelled operation aborts before entering the lexer, including for an empty range. State and lookahead
     * columns are configured before the first token. The lexer finish callback runs once after a successful scan that
     * consumed the selected range, including when its final real token exactly fills the token budget.
     *
     * @param unit the source unit to scan
     * @param vocabulary the vocabulary governing token kinds
     * @param lexer the stateless scanner callback
     * @param options the range, recording, limit, cancellation and contract settings
     * @return a new immutable lossless token buffer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the selected range is outside the unit or the initial modes exceed the
     *         configured maximum depth
     * @throws IllegalStateException if the source unit can no longer materialize its text
     * @throws LexerContractException if the active contract policy is {@link GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _, _ -> new")
    public static TokenBuffer tokenize(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary,
                                       @NotNull final Lexer lexer, @NotNull final LexOptions options) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(lexer, "lexer");
        Objects.requireNonNull(options, "options");
        final int end = validateRange(unit, options);
        final int start = options.rangeStart();
        final TokenBuffer.Builder builder = configuredBuilder(unit, vocabulary, start, options);
        final LexRun run = new LexRun(unit, vocabulary, lexer, options, start, end, options.initialModes(), 0);
        return complete(run, builder, 0);
    }

    /**
     * Creates a pull cursor that scans a validated source-unit range on demand.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=pullTokens :
     * final TokenStream stream = Tokenizer.stream(unit, KINDS.vocabulary(), LEXER, LexOptions.defaults());
     * final List<String> names = new ArrayList<>();
     * while (stream.advance()) {
     *     names.add(stream.kind().name());
     * }
     * return names;
     * }
     * <!-- @formatter:on -->
     *
     * <p>Construction checks cancellation once, so an already cancelled empty range throws before a cursor is returned.
     * EOF is delivered once as the final current token.
     *
     * @param unit the source unit to scan
     * @param vocabulary the vocabulary governing token kinds
     * @param lexer the stateless scanner callback
     * @param options the range, recording, limit, cancellation and contract settings
     * @return a new thread-confined pull cursor before its first token
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the selected range is outside the unit or the initial modes exceed the
     *         configured maximum depth
     * @throws IllegalStateException if the source unit can no longer materialize its text
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is already requested
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _, _ -> new")
    public static TokenStream stream(@NotNull final SourceUnit unit, @NotNull final Vocabulary vocabulary,
                                     @NotNull final Lexer lexer, @NotNull final LexOptions options) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(vocabulary, "vocabulary");
        Objects.requireNonNull(lexer, "lexer");
        Objects.requireNonNull(options, "options");
        final int end = validateRange(unit, options);
        final LexRun run = new LexRun(unit, vocabulary, lexer, options, options.rangeStart(), end,
                options.initialModes(), 0);
        return new TokenStream(run);
    }

    /**
     * Copies a token-buffer prefix and relexes its suffix from explicit modes.
     *
     * <p>The returned buffer covers exactly the original buffer's range. Range and initial-mode settings in
     * {@code options} are ignored; limits, cancellation and the contract policy apply. Recording settings must match
     * the existing buffer, and recorded state ids require the identical {@link ModeTable} instance. Prefix lexer flags,
     * states, lookahead extents and diagnostics are copied; derived adjacency flags are recomputed after the suffix is
     * complete. Cancellation is checked before prefix copying and every {@link LexOptions#CANCELLATION_INTERVAL}
     * copied tokens. A non-EOF selection moves the restart back across virtual tokens at its source offset because the
     * lexer re-emits them before the following real token. Selecting the existing EOF copies its complete terminal
     * sequence verbatim and does not repeat {@link Lexer#finish(LexContext)} because its virtual tokens and diagnostics
     * are already materialized immediately before or on that EOF; no suffix token limit applies because no suffix is
     * scanned.
     *
     * @param tokens the existing immutable buffer
     * @param tokenIndex the requested first token to replace, including EOF as the last legal index; virtual tokens
     *                   immediately before a non-EOF selection are replaced with it
     * @param modes the mode stack at {@code tokens.start(tokenIndex)}
     * @param lexer the stateless scanner callback for the suffix
     * @param options matching recording settings plus suffix limits and policy
     * @return a new immutable buffer with the preserved prefix and relexed suffix
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code tokenIndex} is outside {@code [0, tokens.size())}
     * @throws IllegalArgumentException if state or lookahead recording does not match the existing buffer
     * @throws LexerContractException if the active contract policy is {@link GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _, _, _ -> new")
    @SuppressWarnings("ReferenceEquality")
    public static TokenBuffer relexFrom(@NotNull final TokenBuffer tokens,
                                        @Range(from = 0, to = Integer.MAX_VALUE) final int tokenIndex,
                                        @NotNull final ModeStack modes, @NotNull final Lexer lexer,
                                        @NotNull final LexOptions options) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(modes, "modes");
        Objects.requireNonNull(lexer, "lexer");
        Objects.requireNonNull(options, "options");
        Objects.checkIndex(tokenIndex, tokens.size());
        if (options.recordsStates() != tokens.hasStates()) {
            throw new IllegalArgumentException("state recording mismatch: options=" + options.recordsStates()
                    + ", buffer=" + tokens.hasStates());
        }
        if (options.recordsStates() && options.states() != tokens.modeTable()) {
            throw new IllegalArgumentException("state table mismatch: options and buffer use different tables");
        }
        if (options.recordsLookahead() != tokens.hasLookahead()) {
            throw new IllegalArgumentException("lookahead recording mismatch: options=" + options.recordsLookahead()
                    + ", buffer=" + tokens.hasLookahead());
        }
        validateModeDepth(modes, options);

        final boolean selectedEof = tokens.kind(tokenIndex).isEof();
        int restartIndex = tokenIndex;
        if (!selectedEof) {
            final int restartOffset = tokens.start(tokenIndex);
            while (restartIndex > 0 && tokens.start(restartIndex - 1) == restartOffset) {
                restartIndex--;
            }
        }

        final TokenBuffer.Builder builder = configuredBuilder(
                tokens.unit(), tokens.vocabulary(), tokens.startOffset(), options);
        if (selectedEof) {
            return builder.appendShifted(tokens, 0, tokens.size(), 0, options.cancellation())
                    .build(tokens.endOffset());
        }
        builder.appendShifted(tokens, 0, restartIndex, 0, options.cancellation());

        final int suffixStart = tokens.start(restartIndex);
        final LexRun run = new LexRun(tokens.unit(), tokens.vocabulary(), lexer, options,
                suffixStart, tokens.endOffset(), modes, restartIndex, true);
        return complete(run, builder, restartIndex);
    }

    /**
     * Configures token storage columns before the first token is added.
     *
     * @param unit the source unit
     * @param vocabulary the governing vocabulary
     * @param start the covered range start
     * @param options the recording settings
     * @return a new configured builder
     */
    @NotNull
    private static TokenBuffer.Builder configuredBuilder(@NotNull final SourceUnit unit,
                                                          @NotNull final Vocabulary vocabulary,
                                                          final int start,
                                                          @NotNull final LexOptions options) {
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, vocabulary, start);
        final ModeTable table = options.states();
        if (table != null) {
            builder.recordStates(table);
        }
        if (options.recordsLookahead()) {
            builder.recordLookahead();
        }
        return builder;
    }

    /**
     * Consumes a run into one configured builder and appends its terminal fallback and EOF.
     *
     * @param run the step engine
     * @param builder the configured destination
     * @param existingTokens copied prefix tokens already in the builder
     * @return the completed immutable buffer
     */
    @NotNull
    private static TokenBuffer complete(@NotNull final LexRun run, @NotNull final TokenBuffer.Builder builder,
                                        final int existingTokens) {
        int appended = existingTokens;
        while (run.scan()) {
            appended += appendScanStep(run, builder);
        }
        if (!run.aborted()) {
            run.finish();
            final int finishVirtuals = appendVirtuals(run, builder);
            appended += finishVirtuals;
            attachFinishDiagnostics(run.diagnostics(), builder, appended, finishVirtuals);
        }
        if (run.aborted()) {
            appendAbort(run, builder);
        }
        return builder.build(run.rangeEnd());
    }

    /**
     * Appends virtuals, the optional real token and its diagnostics from one scan snapshot.
     *
     * <p>A budget-exhausted scan can retain virtuals while discarding its real token. Diagnostics from that scan attach
     * to the last retained virtual so accepted diagnostics are not lost.
     *
     * @param run the completed scan step
     * @param builder the destination
     * @return the number of budgeted tokens appended
     */
    private static int appendScanStep(@NotNull final LexRun run, @NotNull final TokenBuffer.Builder builder) {
        int appended = appendVirtuals(run, builder);
        if (run.hasToken()) {
            builder.add(run.kind(), run.tokenStart(), run.flags(), run.state(),
                    run.options().recordsLookahead() ? run.lookaheadEnd() : -1);
            appended++;
        }
        if (appended > 0) {
            for (final Diagnostic diagnostic : run.diagnostics()) {
                builder.diagnostic(diagnostic);
            }
        }
        return appended;
    }

    /**
     * Appends the latest step's virtual queue with token-start metadata.
     *
     * @param run the completed scan or finish step
     * @param builder the destination
     * @return the number of virtuals appended
     */
    private static int appendVirtuals(@NotNull final LexRun run, @NotNull final TokenBuffer.Builder builder) {
        for (final SyntaxKind virtual : run.virtuals()) {
            builder.add(virtual, run.tokenStart(), 0, run.state(),
                    run.options().recordsLookahead() ? run.tokenStart() : -1);
        }
        return run.virtuals().size();
    }

    /**
     * Attaches finish diagnostics to the last produced token or defers them to EOF when none exists.
     *
     * @param diagnostics the finish diagnostics in call order
     * @param builder the destination
     * @param appended total caller-added tokens after finish virtuals
     * @param finishVirtuals number of virtuals produced by finish
     */
    private static void attachFinishDiagnostics(@NotNull final List<Diagnostic> diagnostics,
                                                @NotNull final TokenBuffer.Builder builder,
                                                final int appended, final int finishVirtuals) {
        for (final Diagnostic diagnostic : diagnostics) {
            if (finishVirtuals > 0 || appended > 0) {
                builder.diagnostic(diagnostic);
            } else {
                builder.eofDiagnostic(diagnostic);
            }
        }
    }

    /**
     * Adds a lossless fallback error token when input remains and attaches the abort diagnostic.
     *
     * @param run the aborted engine
     * @param builder the destination
     */
    private static void appendAbort(@NotNull final LexRun run, @NotNull final TokenBuffer.Builder builder) {
        final Diagnostic diagnostic = Objects.requireNonNull(run.abortDiagnostic(), "abortDiagnostic");
        if (run.abortStart() < run.rangeEnd()) {
            builder.add(run.vocabulary().errorToken(), run.abortStart(), 0, run.abortState(),
                    run.options().recordsLookahead() ? run.rangeEnd() : -1);
            builder.diagnostic(diagnostic);
        } else {
            builder.eofDiagnostic(diagnostic);
        }
    }

    /**
     * Resolves and validates the configured range and initial mode depth for a source unit.
     *
     * @param unit the materializable source unit
     * @param options the immutable run settings
     * @return the resolved exclusive range end
     * @throws IllegalArgumentException if the range is outside the unit or initial modes exceed the depth limit
     */
    private static int validateRange(@NotNull final SourceUnit unit, @NotNull final LexOptions options) {
        final int length = unit.length();
        final int start = options.rangeStart();
        final int end = options.rangeEnd() == LexOptions.TO_END ? length : options.rangeEnd();
        if (start < 0 || start > end || end > length) {
            throw new IllegalArgumentException(
                    "lexer range [" + start + ", " + end + ") outside unit length " + length);
        }
        validateModeDepth(options.initialModes(), options);
        return end;
    }

    /**
     * Rejects an initial stack already deeper than the configured run limit.
     *
     * @param modes the proposed initial stack
     * @param options the settings carrying the depth limit
     * @throws IllegalArgumentException if the stack is too deep
     */
    private static void validateModeDepth(@NotNull final ModeStack modes, @NotNull final LexOptions options) {
        if (modes.depth() > options.maxModeDepth()) {
            throw new IllegalArgumentException("initial mode depth " + modes.depth() + " exceeds maxModeDepth "
                    + options.maxModeDepth());
        }
    }
}

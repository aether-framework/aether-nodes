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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;

/**
 * Pulls tokens from one bounded lexer run while retaining restart information for the current token.
 *
 * <p>{@link #advance()} delivers queued virtual tokens before the real token of their scan and delivers EOF exactly
 * once. A call after EOF returns {@code false}; all accessors continue to describe EOF. Before the first successful
 * advance every accessor throws {@link IllegalStateException}.
 *
 * <h2>Usage</h2>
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
 * <h2>Metadata</h2>
 * {@link #flags()} exposes only lexer-settable bits because adjacency flags require completed neighbours. The complete
 * starting {@link #modes()} are available even when integer state recording is disabled. An unrecorded or unavailable
 * state is {@link ModeTable#UNINTERNED}; EOF always has {@link ModeTable#UNINTERNED} because it has no token-start
 * state; an unrecorded lookahead extent equals the token end.
 *
 * <h2>Limits and failures</h2>
 * Token limits, cancellation and contract policy match {@link Tokenizer#tokenize}. Under production policy, a limit or
 * lexer bug yields one lossless error token carrying its diagnostic and then EOF. Under throwing policy, the original
 * {@link LexerContractException} propagates from {@link #advance()}.
 *
 * <h2>Thread safety</h2>
 * Instances are mutable and confined to one thread. They hold no external resource and require no close operation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Tokenizer#stream(de.splatgames.aether.nodes.source.SourceUnit,
 *         de.splatgames.aether.nodes.kind.Vocabulary, Lexer, LexOptions)
 * @see TokenBuffer
 */
@ApiStatus.Experimental
public final class TokenStream {

    /**
     * Shared step engine.
     */
    @NotNull
    private final LexRun run;

    /**
     * Tokens prepared by one scan plus optional finish and terminal handling.
     */
    @NotNull
    private final List<StreamToken> pending = new ArrayList<>();

    /**
     * Diagnostics that must attach to EOF because no preceding token exists.
     */
    @NotNull
    private final List<Diagnostic> eofDiagnostics = new ArrayList<>();

    /**
     * Index of the next prepared token.
     */
    private int pendingIndex;

    /**
     * Current token after a successful advance.
     */
    @Nullable
    private StreamToken current;

    /**
     * Whether the terminal fallback and EOF have been prepared.
     */
    private boolean terminalQueued;

    /**
     * Whether EOF was returned by the preceding successful advance.
     */
    private boolean eofDelivered;

    /**
     * Creates a cursor before its first token over a pre-cancel-checked run.
     *
     * @param run the shared step engine
     */
    TokenStream(@NotNull final LexRun run) {
        this.run = run;
    }

    /**
     * Makes the next virtual, real, fallback or EOF token current.
     *
     * @return {@code true} when a token became current, or {@code false} after EOF was already delivered
     * @throws LexerContractException if the active policy is {@link GrammarBugPolicy#THROW}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    public boolean advance() {
        if (this.eofDelivered) {
            return false;
        }
        if (this.pendingIndex >= this.pending.size()) {
            this.pending.clear();
            this.pendingIndex = 0;
            this.fillPending();
        }
        this.current = this.pending.get(this.pendingIndex++);
        if (this.current.kind().isEof()) {
            this.eofDelivered = true;
        }
        return true;
    }

    /**
     * Returns the current registered token kind.
     *
     * @return the virtual, real, fallback or EOF kind
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @NotNull
    @Contract(pure = true)
    public SyntaxKind kind() {
        return this.requireCurrent().kind();
    }

    /**
     * Returns the inclusive source-unit start of the current token.
     *
     * @return a non-negative UTF-16 offset
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int start() {
        return this.requireCurrent().start();
    }

    /**
     * Returns the exclusive source-unit end of the current token.
     *
     * @return a non-negative UTF-16 offset no smaller than {@link #start()}
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int end() {
        return this.requireCurrent().end();
    }

    /**
     * Returns lexer-settable flags of the current token.
     *
     * <p>Derived adjacency and line bits are zero because they require a completed {@link TokenBuffer}.
     *
     * @return a subset of {@link TokenFlags#LEXER_SETTABLE}
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @Contract(pure = true)
    public int flags() {
        return this.requireCurrent().flags();
    }

    /**
     * Returns the interned modes at the current token start.
     *
     * <p>EOF has no token-start state and returns {@link ModeTable#UNINTERNED}.
     *
     * @return a non-negative table state or {@link ModeTable#UNINTERNED}
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @Contract(pure = true)
    public int state() {
        return this.requireCurrent().state();
    }

    /**
     * Reports whether the lexer accepts the current token's starting modes as a restart point.
     *
     * @return the lexer's restart decision for {@link #modes()}
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @Contract(pure = true)
    public boolean isRestartable() {
        return this.run.lexer().isRestartable(this.requireCurrent().modes());
    }

    /**
     * Returns the exclusive end of source inspected while producing the current token.
     *
     * <p>The value is no smaller than {@link #end()} and at most one beyond the configured range end. When lookahead
     * recording is disabled it equals {@code end()}.
     *
     * @return the absolute exclusive inspected end
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int lookaheadEnd() {
        return this.requireCurrent().lookaheadEnd();
    }

    /**
     * Returns the complete immutable mode stack at the current token start.
     *
     * @return the retained starting stack
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @NotNull
    @Contract(pure = true)
    public ModeStack modes() {
        return this.requireCurrent().modes();
    }

    /**
     * Returns diagnostics attached to the current token in call order.
     *
     * @return an unmodifiable list, empty when none were reported
     * @throws IllegalStateException before the first successful {@link #advance()}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Diagnostic> diagnostics() {
        return this.requireCurrent().diagnostics();
    }

    /**
     * Returns a bounded progress summary without source contents.
     *
     * @return the current unit, range and kind, or a before-first-token marker
     */
    @NotNull
    @Override
    public String toString() {
        if (this.current == null) {
            return "TokenStream[unit=" + this.run.context().unit().index() + ", before first token]";
        }
        return "TokenStream[unit=" + this.run.context().unit().index() + ", at="
                + this.current.start() + ".." + this.current.end() + ", kind=" + this.current.kind().name() + "]";
    }

    /**
     * Produces one scan batch or the terminal sequence when no prepared token remains.
     *
     * @throws IllegalStateException if an internal terminal sequence contains no EOF token
     */
    private void fillPending() {
        if (this.terminalQueued) {
            throw new IllegalStateException("token stream terminal sequence was exhausted without EOF");
        }
        if (this.run.scan()) {
            this.appendScanStep();
            if (!this.run.aborted() && this.run.offset() >= this.run.rangeEnd()) {
                this.run.finish();
                this.appendFinishStep();
            }
            if (this.run.aborted() || this.run.finished()) {
                this.appendTerminal();
            }
            return;
        }
        if (!this.run.aborted()) {
            this.run.finish();
            this.appendFinishStep();
        }
        this.appendTerminal();
    }

    /**
     * Copies one scan snapshot into the pending delivery queue.
     */
    private void appendScanStep() {
        for (final SyntaxKind virtual : this.run.virtuals()) {
            this.pending.add(new StreamToken(virtual, this.run.tokenStart(), this.run.tokenStart(), 0,
                    this.run.state(), this.run.tokenStart(), this.run.tokenModes(), List.of()));
        }
        if (this.run.hasToken()) {
            final int lookahead = this.run.options().recordsLookahead()
                    ? this.run.lookaheadEnd() : this.run.tokenEnd();
            this.pending.add(new StreamToken(this.run.kind(), this.run.tokenStart(), this.run.tokenEnd(),
                    this.run.flags(), this.run.state(), lookahead, this.run.tokenModes(), this.run.diagnostics()));
        } else if (!this.run.diagnostics().isEmpty()) {
            final int lastIndex = this.pending.size() - 1;
            final StreamToken last = this.pending.get(lastIndex);
            this.pending.set(lastIndex, last.withDiagnostics(this.run.diagnostics()));
        }
    }

    /**
     * Copies finish virtuals and attaches finish diagnostics to the last available token or EOF.
     */
    private void appendFinishStep() {
        for (final SyntaxKind virtual : this.run.virtuals()) {
            this.pending.add(new StreamToken(virtual, this.run.rangeEnd(), this.run.rangeEnd(), 0,
                    this.run.state(), this.run.rangeEnd(), this.run.tokenModes(), List.of()));
        }
        if (this.run.diagnostics().isEmpty()) {
            return;
        }
        if (this.pending.isEmpty()) {
            this.eofDiagnostics.addAll(this.run.diagnostics());
            return;
        }
        final int lastIndex = this.pending.size() - 1;
        final StreamToken last = this.pending.get(lastIndex);
        final List<Diagnostic> merged = new ArrayList<>(last.diagnostics());
        merged.addAll(this.run.diagnostics());
        this.pending.set(lastIndex, last.withDiagnostics(merged));
    }

    /**
     * Appends an optional lossless abort token followed by the sole EOF token.
     */
    private void appendTerminal() {
        if (this.terminalQueued) {
            return;
        }
        if (this.run.aborted()) {
            final Diagnostic diagnostic = java.util.Objects.requireNonNull(
                    this.run.abortDiagnostic(), "abortDiagnostic");
            if (this.run.abortStart() < this.run.rangeEnd()) {
                this.pending.add(new StreamToken(this.run.vocabulary().errorToken(), this.run.abortStart(),
                        this.run.rangeEnd(), 0, this.run.abortState(), this.run.rangeEnd(),
                        this.run.abortModes(), List.of(diagnostic)));
            } else {
                this.eofDiagnostics.add(diagnostic);
            }
        }
        final ModeStack eofModes = this.run.modes();
        this.pending.add(new StreamToken(this.run.vocabulary().eof(), this.run.rangeEnd(), this.run.rangeEnd(),
                0, ModeTable.UNINTERNED, this.run.rangeEnd(), eofModes, this.eofDiagnostics));
        this.terminalQueued = true;
    }

    /**
     * Returns the current token or fails before the first advance.
     *
     * @return the current immutable stream token
     * @throws IllegalStateException when no token has become current
     */
    @NotNull
    private StreamToken requireCurrent() {
        if (this.current == null) {
            throw new IllegalStateException("no current token");
        }
        return this.current;
    }

    /**
     * Holds one immutable token prepared for pull delivery.
     *
     * @param kind the registered token kind
     * @param start the inclusive source offset
     * @param end the exclusive source offset
     * @param flags lexer-settable flags
     * @param state the optional interned state
     * @param lookaheadEnd the exclusive inspected extent
     * @param modes the complete starting modes
     * @param diagnostics attached diagnostics in order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record StreamToken(@NotNull SyntaxKind kind, int start, int end, int flags, int state,
                               int lookaheadEnd, @NotNull ModeStack modes,
                               @NotNull @Unmodifiable List<Diagnostic> diagnostics) {

        /**
         * Defensively copies diagnostic storage prepared by mutable driver code.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private StreamToken {
            diagnostics = List.copyOf(diagnostics);
        }

        /**
         * Returns a copy carrying replacement diagnostics.
         *
         * @param replacement the replacement list in attachment order
         * @return a new immutable token
         */
        @NotNull
        private StreamToken withDiagnostics(@NotNull final List<Diagnostic> replacement) {
            return new StreamToken(this.kind, this.start, this.end, this.flags, this.state,
                    this.lookaheadEnd, this.modes, replacement);
        }
    }
}

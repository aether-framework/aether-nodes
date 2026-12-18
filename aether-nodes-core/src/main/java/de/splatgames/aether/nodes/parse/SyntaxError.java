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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Associates an immutable parser diagnostic with the significant-token position where it was recorded.
 *
 * <p>The position is an index in the parser's trivia-filtered token sequence, not a source offset. The diagnostic owns
 * its source labels. Suppression and grammar-report flags are retained even when a sink ignores error events, allowing
 * tools to distinguish parser-generated errors from errors supplied by a grammar.
 *
 * <h2>Equality</h2>
 * Equality and hashing include the diagnostic, position and all three flags. Values are therefore suitable for query
 * results and collections containing repeated diagnostics at different positions.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParseEvents#errors()
 * @see SyntaxSink#error(SyntaxError)
 */
public final class SyntaxError {

    /**
     * Immutable diagnostic value emitted for the parser error.
     */
    @NotNull
    private final Diagnostic diagnostic;

    /**
     * Trivia-filtered token position at recording time.
     */
    private final int position;

    /**
     * Whether cascade policy suppressed presentation of the entry.
     */
    private final boolean suppressed;

    /**
     * Whether recording happened at the final EOF position.
     */
    private final boolean atEndOfInput;

    /**
     * Whether a grammar supplied the diagnostic rather than the parser constructing it.
     */
    private final boolean fromGrammarReport;

    /**
     * Creates one parser-owned error-table entry.
     *
     * @param diagnostic the immutable diagnostic
     * @param position the non-negative significant-token position
     * @param suppressed whether cascade policy suppressed the entry
     * @param atEndOfInput whether the position was EOF
     * @param fromGrammarReport whether a grammar supplied the diagnostic
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     * @throws IllegalArgumentException if {@code position} is negative
     */
    SyntaxError(@NotNull final Diagnostic diagnostic, final int position, final boolean suppressed,
                final boolean atEndOfInput, final boolean fromGrammarReport) {
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        if (position < 0) {
            throw new IllegalArgumentException("position must be non-negative: " + position);
        }
        this.position = position;
        this.suppressed = suppressed;
        this.atEndOfInput = atEndOfInput;
        this.fromGrammarReport = fromGrammarReport;
    }

    /**
     * Returns the immutable diagnostic emitted for the parser error.
     *
     * @return the complete diagnostic including message and source labels
     */
    @NotNull
    @Contract(pure = true)
    public Diagnostic diagnostic() {
        return this.diagnostic;
    }

    /**
     * Returns the trivia-filtered token position where the error was recorded.
     *
     * @return a non-negative significant-token index
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int position() {
        return this.position;
    }

    /**
     * Reports whether cascade policy suppressed presentation of the entry.
     *
     * @return {@code true} only for a retained suppressed parser error
     */
    @Contract(pure = true)
    public boolean suppressed() {
        return this.suppressed;
    }

    /**
     * Reports whether the error was recorded at the final EOF position.
     *
     * @return {@code true} when the parser position denoted EOF
     */
    @Contract(pure = true)
    public boolean atEndOfInput() {
        return this.atEndOfInput;
    }

    /**
     * Reports whether a grammar supplied the diagnostic explicitly.
     *
     * @return {@code false} for parser-generated diagnostics such as {@code AN0203}
     */
    @Contract(pure = true)
    public boolean fromGrammarReport() {
        return this.fromGrammarReport;
    }

    /**
     * Compares every semantic component of two parser error entries.
     *
     * @param other the candidate value
     * @return {@code true} when diagnostics, positions and flags are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof SyntaxError that)) {
            return false;
        }
        return this.position == that.position
                && this.suppressed == that.suppressed
                && this.atEndOfInput == that.atEndOfInput
                && this.fromGrammarReport == that.fromGrammarReport
                && this.diagnostic.equals(that.diagnostic);
    }

    /**
     * Hashes the diagnostic, position and all flags in equality order.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.diagnostic.hashCode();
        result = 31 * result + this.position;
        result = 31 * result + (this.suppressed ? 1 : 0);
        result = 31 * result + (this.atEndOfInput ? 1 : 0);
        result = 31 * result + (this.fromGrammarReport ? 1 : 0);
        return result;
    }

    /**
     * Returns a bounded summary with the code, token position and suppression state.
     *
     * @return a string such as {@code SyntaxError[AN0203, position=3, suppressed=false]}
     */
    @NotNull
    @Override
    public String toString() {
        final DiagnosticCode code = this.diagnostic.code();
        return "SyntaxError[" + (code == null ? "-" : code.id()) + ", position=" + this.position
                + ", suppressed=" + this.suppressed + "]";
    }
}

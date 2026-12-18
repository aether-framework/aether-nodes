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
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Signals that a grammar operation violated the parser contract or exhausted a parser resource limit.
 *
 * <p>{@link Parser} throws this exception under both grammar-bug policies. A later parse boundary applies
 * {@link ParseOptions#grammarBugPolicy()}: bug codes may become diagnostics under the reporting policy, while
 * {@link ParseCodes#INPUT_TOO_LARGE} is always converted to an aborted diagnostic result because its severity is
 * {@link Severity#ERROR} and the failure depends on input size rather than a grammar defect.
 *
 * <p>The retained {@link #diagnostic()} is ready to emit: it carries the code's severity and bound message, a primary
 * label on the current token, and actionable help. The exception keeps its stack trace because a grammar contract
 * violation is a programming defect and the throw site is useful for diagnosis.
 *
 * <h2>Thread safety</h2>
 * The retained values are immutable. Like other throwable instances, an exception is normally confined to the failing
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Parser
 * @see ParseCodes
 */
public final class GrammarException extends IllegalStateException {

    /**
     * Serialization version for the grammar-exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Code naming the violated contract or exhausted limit.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final DiagnosticCode code;

    /**
     * Significant-token position at failure time, or minus one when unavailable.
     */
    private final int position;

    /**
     * Complete immutable diagnostic for boundary conversion.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final Diagnostic diagnostic;

    /**
     * Creates an actionable parser-contract exception from a complete diagnostic.
     *
     * @param diagnostic the complete diagnostic with a non-null code
     * @param position the significant-token position, or {@code -1} when unknown
     * @param message the actionable exception message
     * @throws NullPointerException if {@code diagnostic}, its code or {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code position} is below {@code -1}
     */
    GrammarException(@NotNull final Diagnostic diagnostic, final int position, @NotNull final String message) {
        super(Objects.requireNonNull(message, "message"));
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.code = Objects.requireNonNull(diagnostic.code(), "diagnostic.code()");
        if (position < -1) {
            throw new IllegalArgumentException("position must be at least -1: " + position);
        }
        this.position = position;
    }

    /**
     * Returns the code naming the failure family.
     *
     * <p>The value is one of {@link ParseCodes#NO_PROGRESS}, {@link ParseCodes#OUT_OF_FUEL},
     * {@link ParseCodes#GRAMMAR_CONTRACT_VIOLATED}, {@link ParseCodes#REPEATED_ERRORS} or
     * {@link ParseCodes#INPUT_TOO_LARGE}. A boundary converting the last code to a result does so regardless of
     * {@link ParseOptions#grammarBugPolicy()}.
     *
     * @return the retained parser diagnostic code
     */
    @NotNull
    @Contract(pure = true)
    public DiagnosticCode code() {
        return this.code;
    }

    /**
     * Returns the trivia-filtered token position at failure time.
     *
     * @return a non-negative significant-token index, or {@code -1} when unavailable
     */
    @Contract(pure = true)
    public int position() {
        return this.position;
    }

    /**
     * Returns the complete diagnostic ready for parse-boundary emission.
     *
     * @return the immutable coded diagnostic with a primary source label and help note
     */
    @NotNull
    @Contract(pure = true)
    public Diagnostic diagnostic() {
        return this.diagnostic;
    }
}

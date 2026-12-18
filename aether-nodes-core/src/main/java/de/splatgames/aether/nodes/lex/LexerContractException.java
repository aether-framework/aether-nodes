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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.io.Serial;
import java.util.Objects;

/**
 * Reports that a lexer implementation broke the scanning contract at a source offset.
 *
 * <p>The message identifies the invalid operation and the required replacement behavior. A lexer may throw this type
 * for its own invariant failures; the active {@link GrammarBugPolicy} then handles it in the same way as a violation
 * detected by the driver. Other exceptions thrown by lexer code propagate unchanged.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable after construction. The retained mode stack is immutable and thread-safe.
 *
 * <h2>Serialization</h2>
 * Java serialization retains the message and offset but not the mode stack. Consequently, {@link #modes()} returns
 * {@code null} after deserialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Lexer
 * @see GrammarBugPolicy
 */
public final class LexerContractException extends IllegalStateException {

    /**
     * Serialization version for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Source-unit UTF-16 offset at which the violation was observed.
     */
    private final int offset;

    /**
     * Lexer modes active at the violation, excluded from Java serialization.
     */
    @Nullable
    private final transient ModeStack modes;

    /**
     * Creates a contract failure with its exact source and mode context.
     *
     * @param message the actionable contract-failure description
     * @param offset the non-negative source-unit UTF-16 offset
     * @param modes the modes active at the failure
     * @throws NullPointerException if {@code message} or {@code modes} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    public LexerContractException(@NotNull final String message,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                  @NotNull final ModeStack modes) {
        super(Objects.requireNonNull(message, "message"));
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be non-negative: " + offset);
        }
        this.offset = offset;
        this.modes = Objects.requireNonNull(modes, "modes");
    }

    /**
     * Returns the source-unit UTF-16 offset at which the violation was observed.
     *
     * @return the non-negative failure offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
        return this.offset;
    }

    /**
     * Returns the immutable lexer modes active at the violation.
     *
     * @return the retained mode stack, or {@code null} after Java deserialization
     */
    @Nullable
    @Contract(pure = true)
    public ModeStack modes() {
        return this.modes;
    }
}

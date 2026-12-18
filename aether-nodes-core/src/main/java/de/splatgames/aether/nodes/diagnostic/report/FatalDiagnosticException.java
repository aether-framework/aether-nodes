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

package de.splatgames.aether.nodes.diagnostic.report;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Carries an already-emitted fatal diagnostic through an internal control-flow boundary.
 *
 * <p>{@link Diagnostics#fatal(Diagnostic)} is the only public factory and emits before returning the exception. The
 * exception is stackless: {@link #getStackTrace()} is empty and {@link #fillInStackTrace()} returns the same instance.
 * API boundaries convert it into their ordinary result representation rather than exposing it as malformed-input
 * failure.
 *
 * <p>The exception and its immutable payload are safe to share between threads, though throwing is normally confined
 * to one operation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Diagnostics#fatal(Diagnostic)
 */
public final class FatalDiagnosticException extends RuntimeException {

    /**
     * Serialization identity for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Diagnostic emitted before construction.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final Diagnostic diagnostic;

    /**
     * Proof minted by the collector that accepted the diagnostic.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final ErrorReported proof;

    /**
     * Creates a stackless exception for an already-emitted diagnostic.
     *
     * @param diagnostic the emitted error or bug
     * @param proof the collector proof
     * @throws NullPointerException if an argument is {@code null}
     */
    FatalDiagnosticException(@NotNull final Diagnostic diagnostic, @NotNull final ErrorReported proof) {
        super(messageOf(diagnostic), null, false, false);
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
        this.proof = Objects.requireNonNull(proof, "proof");
    }

    /**
     * Returns the diagnostic emitted before the exception was created.
     *
     * @return the immutable diagnostic
     */
    @NotNull
    @Contract(pure = true)
    public Diagnostic diagnostic() {
        return this.diagnostic;
    }

    /**
     * Returns the proof minted for the emitted fatal diagnostic.
     *
     * @return the collector proof
     */
    @NotNull
    @Contract(pure = true)
    public ErrorReported proof() {
        return this.proof;
    }

    /**
     * Formats a useful message without rendering source context.
     *
     * @param diagnostic the diagnostic to summarize
     * @return plain message text prefixed by the code id when present
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @NotNull
    private static String messageOf(@NotNull final Diagnostic diagnostic) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        final String message = diagnostic.message().toPlainString();
        return diagnostic.code() == null ? message : diagnostic.code().id() + ": " + message;
    }
}

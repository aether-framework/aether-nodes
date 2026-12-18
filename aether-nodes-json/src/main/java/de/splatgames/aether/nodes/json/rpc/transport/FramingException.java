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

package de.splatgames.aether.nodes.json.rpc.transport;

import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Serial;
import java.util.Objects;

/**
 * Reports a malformed frame after which a stream cannot be resynchronized.
 *
 * <p>The diagnostic code identifies the stable condition. Instances deliberately omit stack traces because an
 * untrusted peer can produce framing failures repeatedly. Exception state is immutable and safe to inspect from
 * multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RejectedFrameException
 */
public final class FramingException extends IOException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stable diagnostic code associated with the failure.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final DiagnosticCode code;

    /**
     * Creates a framing failure without an underlying channel cause.
     *
     * @param code the stable diagnostic code
     * @param message the already rendered diagnostic message
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     */
    public FramingException(@NotNull final DiagnosticCode code, @NotNull final String message) {
        this(code, message, null);
    }

    /**
     * Creates a framing failure with an optional underlying channel cause.
     *
     * @param code the stable diagnostic code
     * @param message the already rendered diagnostic message
     * @param cause the underlying failure, or {@code null}
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     */
    public FramingException(@NotNull final DiagnosticCode code,
            @NotNull final String message,
            @Nullable final Throwable cause) {
        super(Objects.requireNonNull(message, "message"), cause);
        this.code = Objects.requireNonNull(code, "code");
    }

    /**
     * Returns the stable diagnostic code.
     *
     * @return the code supplied at construction
     */
    @NotNull
    public DiagnosticCode code() {
        return this.code;
    }

    /**
     * Keeps hostile-input failures stackless.
     *
     * @return this same exception without changing its empty stack trace
     */
    @NotNull
    @Override
    public synchronized Throwable fillInStackTrace() {
        return this;
    }
}

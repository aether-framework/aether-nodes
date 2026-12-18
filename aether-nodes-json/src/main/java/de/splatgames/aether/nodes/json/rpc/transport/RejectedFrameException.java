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
import org.jetbrains.annotations.Range;

import java.io.IOException;
import java.io.Serial;
import java.util.Objects;

/**
 * Reports one complete discarded frame after which receiving can continue.
 *
 * <p>The declared byte count lets callers account for rejected input without retaining it. Instances deliberately omit
 * stack traces because an untrusted peer can produce rejected frames repeatedly. Exception state is immutable and safe
 * to inspect from multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FramingException
 */
public final class RejectedFrameException extends IOException {

    /**
     * Serialization id for the stable exception shape.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stable diagnostic code associated with the rejection.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final DiagnosticCode code;

    /**
     * Complete declared or counted payload size.
     */
    private final long declaredBytes;

    /**
     * Creates a recoverable frame rejection.
     *
     * @param code the stable diagnostic code
     * @param message the already rendered diagnostic message
     * @param declaredBytes the non-negative declared or counted payload bytes
     * @throws NullPointerException if {@code code} or {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code declaredBytes} is negative
     */
    public RejectedFrameException(@NotNull final DiagnosticCode code,
            @NotNull final String message,
            @Range(from = 0, to = Long.MAX_VALUE) final long declaredBytes) {
        super(Objects.requireNonNull(message, "message"));
        this.code = Objects.requireNonNull(code, "code");
        if (declaredBytes < 0L) {
            throw new IllegalArgumentException("declaredBytes must not be negative: " + declaredBytes);
        }
        this.declaredBytes = declaredBytes;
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
     * Returns the complete payload size associated with the rejected frame.
     *
     * @return the non-negative declared or counted byte count
     */
    public long declaredBytes() {
        return this.declaredBytes;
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

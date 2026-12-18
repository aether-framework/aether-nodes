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

package de.splatgames.aether.nodes.pipeline;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Converts a non-cancelled unsuccessful pipeline result into diagnostic failure.
 *
 * <p>{@link PipelineResult#outputOrThrow()} is the only public creation path. Completed results return their output,
 * and cancelled results rethrow their original cancellation exception instead. {@link #diagnostics()} is the exact
 * list from {@link #result()}; {@link #getCause()} is the result failure and is null for stop-on-error. The inherited
 * message summarizes the first retained error without source lineage because pipeline diagnostics are locationless.
 *
 * <h2>Thread safety</h2>
 * The exception retains an immutable result and eager message and is safe to inspect from multiple threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PipelineResult#outputOrThrow()
 */
public final class PipelineException extends DiagnosticException {

    /**
     * Serialization identity for the exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Exact result converted at the fail-fast boundary.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final PipelineResult<?> result;

    /**
     * Creates a boundary exception for one non-cancelled unsuccessful result.
     *
     * @param result the exact result being converted
     * @throws NullPointerException if {@code result} is {@code null}
     */
    PipelineException(@NotNull final PipelineResult<?> result) {
        super(Objects.requireNonNull(result, "result").diagnostics(), null, result.failure());
        this.result = result;
    }

    /**
     * Returns the exact result converted by {@link PipelineResult#outputOrThrow()}.
     *
     * @return the immutable unsuccessful result
     */
    @NotNull
    @Contract(pure = true)
    public PipelineResult<?> result() {
        return this.result;
    }
}

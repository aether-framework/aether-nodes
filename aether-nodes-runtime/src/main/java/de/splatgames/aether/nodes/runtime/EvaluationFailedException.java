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

package de.splatgames.aether.nodes.runtime;

import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;

/**
 * Converts a non-cancelled unsuccessful evaluation result into diagnostic failure.
 *
 * <p>{@link EvaluationResult#valueOrThrow()} is the public creation path. Completed results return their values, and
 * cancelled results rethrow {@link de.splatgames.aether.nodes.control.CancelledException#shared()} instead. The exact
 * unsuccessful result remains available through {@link #result()}, and inherited diagnostics preserve result order.
 * The cause is the abort or host failure and is {@code null} for an unresponsive evaluation.
 *
 * <h2>Thread safety</h2>
 * The exception retains an immutable result and eager message and is safe to inspect from multiple threads when its
 * retained payload is safe to share.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EvaluationResult#valueOrThrow()
 */
public final class EvaluationFailedException extends DiagnosticException {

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
    private final EvaluationResult<?> result;

    /**
     * Creates a boundary exception for one non-cancelled unsuccessful result.
     *
     * @param result the exact unsuccessful result
     * @throws NullPointerException if {@code result} is {@code null}
     * @throws IllegalArgumentException if {@code result} is completed or represents cancellation
     */
    EvaluationFailedException(@NotNull final EvaluationResult<?> result) {
        final EvaluationResult<?> validated = validate(result);
        super(validated.diagnostics(), null, cause(validated));
        this.result = validated;
    }

    /**
     * Returns the exact result converted by {@link EvaluationResult#valueOrThrow()}.
     *
     * @return the immutable unsuccessful result
     */
    @NotNull
    @Contract(pure = true)
    public EvaluationResult<?> result() {
        return this.result;
    }

    /**
     * Validates the internal fail-fast conversion precondition.
     *
     * @param result candidate result
     * @return the same non-cancelled unsuccessful result
     * @throws NullPointerException if {@code result} is {@code null}
     * @throws IllegalArgumentException if {@code result} is completed or cancelled
     */
    @NotNull
    private static EvaluationResult<?> validate(@NotNull final EvaluationResult<?> result) {
        Objects.requireNonNull(result, "result");
        if (result instanceof EvaluationResult.Completed<?>) {
            throw new IllegalArgumentException("a completed evaluation does not fail");
        }
        if (result instanceof final EvaluationResult.Aborted<?> aborted
                && aborted.abort() instanceof EvaluationCancelled) {
            throw new IllegalArgumentException("a cancelled evaluation rethrows CancelledException");
        }
        return result;
    }

    /**
     * Selects the original failure retained as the exception cause.
     *
     * @param result validated unsuccessful result
     * @return the abort or host failure, or {@code null} for an unresponsive result
     */
    @Nullable
    private static Throwable cause(@NotNull final EvaluationResult<?> result) {
        if (result instanceof final EvaluationResult.Aborted<?> aborted) {
            return aborted.abort();
        }
        if (result instanceof final EvaluationResult.Failed<?> failed) {
            return failed.failure();
        }
        return null;
    }
}

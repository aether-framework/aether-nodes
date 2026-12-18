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

package de.splatgames.aether.nodes.driver;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies the process status associated with a compiler-driver result.
 *
 * <p>Exit status precedence is independent of the numeric status: an internal error is worst, followed by an
 * environment failure, cancellation, a usage failure, a compilation failure, and success. Constants are immutable and
 * thread-safe. The set of statuses is closed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ExitCode {

    /**
     * Indicates that the invocation completed without errors.
     */
    SUCCESS(0, 0),

    /**
     * Indicates compilation errors, warnings promoted to errors, or a stop after reaching the error limit.
     */
    COMPILATION_FAILED(1, 1),

    /**
     * Indicates bad options, missing inputs or argument files, or invalid configuration.
     */
    USAGE(2, 2),

    /**
     * Indicates an output or cache I/O failure, a permission failure, a full disk, or exhausted memory.
     */
    ENVIRONMENT(3, 4),

    /**
     * Indicates an unexpected throwable, a bug diagnostic, or a delayed bug that fired.
     */
    INTERNAL_ERROR(4, 5),

    /**
     * Indicates cancellation requested by the user or embedding application.
     */
    CANCELLED(130, 3);

    /**
     * Stores the unsigned process status.
     */
    private final int code;

    /**
     * Stores the semantic failure precedence.
     */
    private final int rank;

    /**
     * Creates a driver status with its process code and semantic precedence.
     *
     * @param code process status in the unsigned byte range
     * @param rank semantic failure precedence
     */
    ExitCode(final int code, final int rank) {
        this.code = code;
        this.rank = rank;
    }

    /**
     * Returns the process status represented by the constant.
     *
     * @return an integer from {@code 0} through {@code 255}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 255) int code() {
        return this.code;
    }

    /**
     * Returns the status with the greater semantic failure precedence.
     *
     * <p>The operation is commutative and idempotent. Numeric process status does not define the ordering; in
     * particular, cancellation status {@code 130} ranks below environment and internal failures.
     *
     * @param other status to combine with this status
     * @return this status when its precedence is at least the other's, otherwise {@code other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ExitCode worst(@NotNull final ExitCode other) {
        Objects.requireNonNull(other, "other");
        return this.rank >= other.rank ? this : other;
    }
}

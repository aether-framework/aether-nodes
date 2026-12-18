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

package de.splatgames.aether.nodes.kit.config.value;

import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents a configuration value that is unavailable or invalid for a stated reason.
 *
 * <p>An unpoisoned value models unavailable input, such as tooling that cannot access an environment value. A poisoned
 * value carries an {@link ErrorReported} proof that an earlier error was emitted and can suppress redundant follow-up
 * errors. Values are immutable and thread-safe.
 *
 * @param reason the non-null human-readable reason
 * @param poison proof of an earlier reported error, or {@code null} when the value is merely unavailable
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ErrorReported
 */
public record UnknownValue(@NotNull String reason, @Nullable ErrorReported poison) implements ConfigValue {

    /**
     * The stable explanation attached by {@link #poisoned(ErrorReported)}.
     */
    @NotNull
    private static final String POISONED_REASON = "poisoned by an earlier error";

    /**
     * Validates and creates an unknown value.
     *
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public UnknownValue {
        Objects.requireNonNull(reason, "reason");
    }

    /**
     * Creates an unpoisoned unknown value with a caller-supplied reason.
     *
     * @param reason the non-null explanation
     * @return a new unpoisoned unknown value
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static UnknownValue of(@NotNull final String reason) {
        return new UnknownValue(reason, null);
    }

    /**
     * Creates an unknown value proving that an earlier error was already reported.
     *
     * @param proof the unforgeable proof returned by an error diagnostic
     * @return a new poisoned unknown value with the standard reason
     * @throws NullPointerException if {@code proof} is {@code null}
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    public static UnknownValue poisoned(@NotNull final ErrorReported proof) {
        return new UnknownValue(POISONED_REASON, Objects.requireNonNull(proof, "proof"));
    }

    /**
     * Reports whether an earlier error proof accompanies the value.
     *
     * @return {@code true} when {@link #poison()} is non-null
     */
    @Contract(pure = true)
    public boolean isPoisoned() {
        return this.poison != null;
    }

    /**
     * Returns the built-in unknown type name.
     *
     * @return {@code unknown}
     */
    @Override
    @Contract(pure = true)
    @NotNull
    public String typeName() {
        return "unknown";
    }

    /**
     * Compares the reason and poisoned state without depending on a particular proof instance.
     *
     * @param other the value to compare with
     * @return {@code true} when {@code other} has the same reason and poisoned state
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public boolean sameAs(@NotNull final ConfigValue other) {
        Objects.requireNonNull(other, "other");
        return other instanceof final UnknownValue unknown
                && this.reason.equals(unknown.reason)
                && this.isPoisoned() == unknown.isPoisoned();
    }
}

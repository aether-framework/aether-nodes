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

package de.splatgames.aether.nodes.testkit.invariant;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines one executable property over a generated or fuzzed input.
 *
 * <p>Implementations return normally when the property holds and throw {@link InvariantViolation} when it does not.
 * Checked exceptions are permitted for a property that cannot complete. Callers may invoke a lambda directly or pass it
 * to {@link de.splatgames.aether.nodes.testkit.fuzz.FuzzChecks}, which adds bounded input and seed context to failures.
 *
 * <h2>Thread safety</h2>
 * The interface imposes no synchronization. Invariants returned by {@link Invariants} are immutable and are thread-safe
 * when their supplied functions are thread-safe.
 *
 * @param <I> checked input type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InvariantViolation
 */
@FunctionalInterface
public interface Invariant<I> {

    /**
     * Checks one non-null input.
     *
     * @param input input to check
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws InvariantViolation if the property does not hold
     * @throws Exception if the check cannot complete
     */
    void check(@NotNull final I input) throws Exception;

    /**
     * Returns an invariant that checks this property and then another property.
     *
     * <p>The first failure propagates unchanged and prevents the second check from running. Each composition adds one
     * invocation frame; callers control composition depth.
     *
     * @param other property checked after this one succeeds
     * @return a new sequential composite invariant
     * @throws NullPointerException if {@code other} is {@code null}, or when the composite receives a null input
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    default Invariant<I> and(@NotNull final Invariant<? super I> other) {
        Objects.requireNonNull(other, "other");
        return input -> {
            Objects.requireNonNull(input, "input");
            this.check(input);
            other.check(input);
        };
    }
}

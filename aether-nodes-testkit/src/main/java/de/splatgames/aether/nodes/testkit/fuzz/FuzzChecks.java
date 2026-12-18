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

package de.splatgames.aether.nodes.testkit.fuzz;

import de.splatgames.aether.nodes.testkit.invariant.Invariant;
import de.splatgames.aether.nodes.testkit.invariant.InvariantViolation;
import de.splatgames.aether.nodes.testkit.dump.DumpText;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.List;
import java.util.Objects;

/**
 * Runs dependency-free invariant bodies and bounds text accepted from a fuzz engine.
 *
 * <p>The testkit does not depend on a fuzz engine. A Jazzer test declares {@code @FuzzTest}, consumes text from a
 * {@code FuzzedDataProvider}, caps that text, then calls {@link #check(String, List)}. Crashing inputs belong under
 * {@code src/test/resources/<package>/<TestClass>Inputs/<method>/} so regression mode replays them on every build.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fuzzBody :
 * final List<Invariant<String>> invariants = List.of(
 *         Invariants.lossless(text -> DumpSnippets.parseTiny(text).value()),
 *         Invariants.rangeConsistency(text -> DumpSnippets.parseTiny(text).value()),
 *         Invariants.total(DumpSnippets::parseTiny));
 * FuzzChecks.check(FuzzChecks.cap(raw, 4_096), invariants);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Failure conversion</h2>
 * Invariants run in list order on the calling thread. Existing invariant violations preserve their case seed and add
 * the supplied outer seed as a separate rerun instruction; otherwise the supplied seed is attached. An
 * {@link AssertionError}, {@link Exception} or {@link StackOverflowError} becomes a bounded
 * {@link InvariantViolation} with the original cause. An {@link InterruptedException} restores the caller thread's
 * interrupt status. Other errors propagate unchanged.
 *
 * <h2>Thread safety</h2>
 * All operations are stateless and thread-safe. Work is linear in the invariant list plus each invariant's own bound;
 * capping copies at most the selected UTF-16 prefix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Invariant
 * @see InvariantViolation
 */
public final class FuzzChecks {

    /**
     * Prevents construction of the fuzz-operation container.
     *
     * @throws AssertionError always
     */
    private FuzzChecks() {
        throw new AssertionError("no instances");
    }

    /**
     * Runs invariant checks without attaching a generator seed.
     *
     * @param input checked input
     * @param invariants checks in execution order
     * @throws NullPointerException if {@code input}, {@code invariants} or an invariant element is {@code null}
     * @throws InvariantViolation if an invariant fails, throws an exception or overflows the stack
     */
    public static void check(@NotNull final String input,
                             @NotNull final List<? extends Invariant<? super String>> invariants) {
        check(input, invariants, InvariantViolation.NO_SEED);
    }

    /**
     * Runs invariant checks and attaches a reproduction seed to unseeded failures.
     *
     * <p>The complete list is validated before the first check runs. The first failure short-circuits later checks. A
     * violation already carrying a per-case seed keeps that seed and reports the supplied outer seed as the complete
     * generator-loop rerun value. Converted assertion failures and exceptions use a bounded escaped exception message
     * in their detail; converted interruptions restore the calling thread's interrupt status.
     *
     * @param input checked input
     * @param invariants checks in execution order
     * @param seed reproduction seed, or {@link InvariantViolation#NO_SEED}
     * @throws NullPointerException if {@code input}, {@code invariants} or an invariant element is {@code null}
     * @throws InvariantViolation if an invariant fails, throws an exception or overflows the stack
     */
    public static void check(@NotNull final String input,
                             @NotNull final List<? extends Invariant<? super String>> invariants,
                             final long seed) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(invariants, "invariants");
        for (int index = 0; index < invariants.size(); index++) {
            Objects.requireNonNull(invariants.get(index), "invariants[" + index + "]");
        }
        for (int index = 0; index < invariants.size(); index++) {
            final Invariant<? super String> invariant = invariants.get(index);
            try {
                invariant.check(input);
            } catch (final InvariantViolation violation) {
                if (violation.hasCaseSeed() && seed != InvariantViolation.NO_SEED) {
                    throw violation.withRerunSeed(seed);
                }
                if (violation.hasSeed() || seed == InvariantViolation.NO_SEED) {
                    throw violation;
                }
                throw violation.withSeed(seed);
            } catch (final AssertionError | StackOverflowError | Exception failure) {
                if (failure instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                }
                final String detail = failure instanceof StackOverflowError
                        ? "stack overflow" : throwableDetail(failure);
                throw new InvariantViolation(
                        "invariants[" + index + "]", detail, input, seed, failure);
            }
        }
    }

    /**
     * Renders a throwable message for a bounded printable violation detail.
     *
     * @param failure converted assertion failure or exception
     * @return escaped detail including binary class name
     */
    @NotNull
    private static String throwableDetail(@NotNull final Throwable failure) {
        // Kept in step with Invariants throwable-detail conversion at its separate catch boundary.
        final String message = String.valueOf(failure.getMessage());
        final int end = Utf16Boundaries.capEnd(message, InvariantViolation.EXCERPT_LENGTH);
        final String detail = "threw " + failure.getClass().getName() + ": "
                + DumpText.escape(message.substring(0, end));
        return end < message.length() ? detail + " (first " + InvariantViolation.EXCERPT_LENGTH + " shown)" : detail;
    }

    /**
     * Returns a prefix no longer than a maximum without splitting a surrogate pair.
     *
     * <p>The same string instance is returned when no truncation is needed. Otherwise the returned prefix contains at
     * most {@code maxLength} UTF-16 units.
     *
     * @param input input to cap
     * @param maxLength maximum UTF-16 length
     * @return {@code input} itself or a safe prefix
     * @throws NullPointerException if {@code input} is {@code null}
     * @throws IllegalArgumentException if {@code maxLength} is negative
     */
    @NotNull
    @Contract(pure = true)
    public static String cap(@NotNull final String input,
            @Range(from = 0, to = Integer.MAX_VALUE) final int maxLength) {
        Objects.requireNonNull(input, "input");
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must be non-negative: " + maxLength);
        }
        if (input.length() <= maxLength) {
            return input;
        }
        return input.substring(0, Utf16Boundaries.capEnd(input, maxLength));
    }
}

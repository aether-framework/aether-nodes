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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.SplittableRandom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Compares windowed step accounting with an independent exact counter model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetPropertyTest {

    @Test
    @DisplayName("random step sequences match an exact counter across intervals and long limits")
    void randomSequencesMatchExactCounter() {
        final SplittableRandom random = new SplittableRandom(0x5EEDL);
        for (int sample = 0; sample < 20_000; sample++) {
            final long maxSteps = random.nextInt(10) == 0 ? Long.MAX_VALUE : random.nextLong(1L, 5_001L);
            final int interval = random.nextInt(1, 2_001);
            final Budget budget = Budget.builder()
                    .limits(BudgetLimits.defaults().withMaxSteps(maxSteps))
                    .checkInterval(interval)
                    .build();
            final CounterModel model = new CounterModel(maxSteps);
            BudgetExceededException sticky = null;

            for (int operation = 0; operation < 60; operation++) {
                final int kind = random.nextInt(4);
                if (kind == 0) {
                    final boolean expected = model.step(1L);
                    if (expected) {
                        budget.step();
                    } else {
                        final BudgetExceededException thrown =
                                assertThrows(BudgetExceededException.class, budget::step);
                        sticky = verifySticky(sticky, thrown);
                    }
                } else if (kind == 1) {
                    final long count = randomCount(random);
                    final boolean expected = model.step(count);
                    if (expected) {
                        budget.step(count);
                    } else {
                        final BudgetExceededException thrown =
                                assertThrows(BudgetExceededException.class, () -> budget.step(count));
                        sticky = verifySticky(sticky, thrown);
                    }
                } else if (kind == 2) {
                    final long count = randomCount(random);
                    final boolean expected = model.tryCharge(count);
                    assertEquals(expected, budget.tryChargeSteps(count));
                } else {
                    final boolean expected = model.check();
                    if (expected) {
                        budget.check();
                    } else {
                        final BudgetExceededException thrown =
                                assertThrows(BudgetExceededException.class, budget::check);
                        sticky = verifySticky(sticky, thrown);
                    }
                }

                assertEquals(model.used(), budget.steps());
                assertEquals(maxSteps, budget.steps() + budget.remainingSteps());
                if (sticky == null) {
                    assertNull(budget.exhaustion());
                } else {
                    assertSame(sticky, budget.exhaustion());
                }
            }
        }
    }

    /**
     * Chooses literal boundary and ordinary counts independently of the budget algorithm.
     *
     * @param random the deterministic random source
     * @return zero, one, a value below 3,000, or {@link Long#MAX_VALUE}
     */
    private static long randomCount(@NotNull final SplittableRandom random) {
        return switch (random.nextInt(4)) {
            case 0 -> 0L;
            case 1 -> 1L;
            case 2 -> random.nextLong(3_000L);
            default -> Long.MAX_VALUE;
        };
    }

    /**
     * Establishes or verifies sticky exception identity after an expected failed step operation.
     *
     * @param previous the prior exception, or {@code null} on first exhaustion
     * @param thrown the exception from the current operation
     * @return the first exception instance
     */
    @NotNull
    private static BudgetExceededException verifySticky(@Nullable final BudgetExceededException previous,
                                                         @NotNull final BudgetExceededException thrown) {
        if (previous == null) {
            assertEquals(BudgetDimension.STEPS, thrown.dimension());
            return thrown;
        }
        assertSame(previous, thrown);
        return previous;
    }

    /**
     * Models step accounting as one exact used counter with no unchecked windows.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CounterModel {

        /**
         * Maximum count accepted by the model.
         */
        private final long maximum;

        /**
         * Successfully charged count.
         */
        private long used;

        /**
         * Whether an over-limit step made failure sticky.
         */
        private boolean exhausted;

        /**
         * Creates an empty exact counter.
         *
         * @param maximum the positive maximum
         */
        private CounterModel(final long maximum) {
            this.maximum = maximum;
        }

        /**
         * Applies an ordinary step charge or establishes sticky exhaustion.
         *
         * @param count the non-negative requested charge
         * @return {@code true} when the operation succeeds
         */
        private boolean step(final long count) {
            if (this.exhausted) {
                return false;
            }
            if (count > this.maximum - this.used) {
                this.exhausted = true;
                return false;
            }
            this.used += count;
            return true;
        }

        /**
         * Applies an all-or-nothing reservation without establishing exhaustion.
         *
         * @param count the non-negative requested charge
         * @return {@code true} when the whole reservation succeeds
         */
        private boolean tryCharge(final long count) {
            if (this.exhausted || count > this.maximum - this.used) {
                return false;
            }
            this.used += count;
            return true;
        }

        /**
         * Models an explicit check that only observes sticky exhaustion.
         *
         * @return {@code true} while the counter is live
         */
        private boolean check() {
            return !this.exhausted;
        }

        /**
         * Returns the exact successful charge count.
         *
         * @return the used count
         */
        private long used() {
            return this.used;
        }
    }
}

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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Fuzzes all budget dimensions against an independent counter model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BudgetFuzzTest {

    @FuzzTest
    @DisplayName("fuzzed budget operations match an independent counter model")
    void budgetMatchesCounter(@NotNull final FuzzedDataProvider data) {
        final long maxSteps = data.consumeBoolean() ? Long.MAX_VALUE : data.consumeLong(1L, 10_000L);
        final int maxDepth = data.consumeInt(1, 16);
        final long maxSize = data.consumeLong(1L, 1_000L);
        final int interval = data.consumeInt(1, 64);
        final BudgetLimits limits = new BudgetLimits(maxSteps, maxDepth, maxSize, null);
        final Budget budget = Budget.builder()
                .limits(limits)
                .clock(() -> {
                    throw new AssertionError("a timeout-free budget must not read the clock");
                })
                .checkInterval(interval)
                .build();
        final CounterModel model = new CounterModel(maxSteps, maxDepth, maxSize);
        BudgetExceededException sticky = null;
        final int operationCount = data.consumeInt(0, 512);

        for (int operation = 0; operation < operationCount; operation++) {
            final int kind = data.consumeInt(0, 6);
            if (kind == 0) {
                final boolean expected = model.step(1L);
                if (expected) {
                    budget.step();
                } else {
                    sticky = verifySticky(sticky,
                            assertThrows(BudgetExceededException.class, budget::step));
                }
            } else if (kind == 1) {
                final long count = fuzzCount(data);
                final boolean expected = model.step(count);
                if (expected) {
                    budget.step(count);
                } else {
                    sticky = verifySticky(sticky,
                            assertThrows(BudgetExceededException.class, () -> budget.step(count)));
                }
            } else if (kind == 2) {
                final long count = fuzzCount(data);
                assertEquals(model.tryCharge(count), budget.tryChargeSteps(count));
            } else if (kind == 3) {
                final boolean expected = model.enter();
                if (expected) {
                    budget.enter();
                } else {
                    sticky = verifySticky(sticky,
                            assertThrows(BudgetExceededException.class, budget::enter));
                }
            } else if (kind == 4) {
                if (model.depth() > 0) {
                    model.exit();
                    budget.exit();
                }
            } else if (kind == 5) {
                final long units = fuzzCount(data);
                final boolean expected = model.charge(units);
                if (expected) {
                    budget.charge(units);
                } else {
                    sticky = verifySticky(sticky,
                            assertThrows(BudgetExceededException.class, () -> budget.charge(units)));
                }
            } else {
                final BudgetDimension dimension = switch (data.consumeInt(0, 3)) {
                    case 0 -> BudgetDimension.STEPS;
                    case 1 -> BudgetDimension.DEPTH;
                    case 2 -> BudgetDimension.SIZE;
                    default -> BudgetDimension.TIME;
                };
                model.exhaust(dimension);
                final BudgetExceededException exhausted = budget.exhaust(dimension);
                sticky = verifySticky(sticky, exhausted);
            }

            assertEquals(model.steps(), budget.steps());
            assertEquals(maxSteps, budget.steps() + budget.remainingSteps());
            assertEquals(model.depth(), budget.depth());
            assertEquals(model.size(), budget.size());
            if (sticky == null) {
                assertNull(budget.exhaustion());
            } else {
                assertSame(sticky, budget.exhaustion());
                assertEquals(model.exhaustion(), sticky.dimension());
                assertEquals(model.limitOf(model.exhaustion()), sticky.limit());
            }
        }
    }

    /**
     * Chooses a non-negative ordinary or boundary charge.
     *
     * @param data the remaining fuzzer input
     * @return zero, one, a bounded value, or {@link Long#MAX_VALUE}
     */
    private static long fuzzCount(@NotNull final FuzzedDataProvider data) {
        return switch (data.consumeInt(0, 3)) {
            case 0 -> 0L;
            case 1 -> 1L;
            case 2 -> data.consumeLong(0L, 2_000L);
            default -> Long.MAX_VALUE;
        };
    }

    /**
     * Establishes or verifies the exact sticky exception instance.
     *
     * @param previous the previous exhaustion, or {@code null}
     * @param thrown the current exhaustion
     * @return the first exhaustion instance
     */
    @NotNull
    private static BudgetExceededException verifySticky(@Nullable final BudgetExceededException previous,
                                                         @NotNull final BudgetExceededException thrown) {
        if (previous == null) {
            return thrown;
        }
        assertSame(previous, thrown);
        return previous;
    }

    /**
     * Models steps, depth, size and sticky exhaustion without budget windows.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CounterModel {

        /**
         * Maximum successful step count.
         */
        private final long maxSteps;

        /**
         * Maximum active depth.
         */
        private final int maxDepth;

        /**
         * Maximum successful size count.
         */
        private final long maxSize;

        /**
         * Exact successful step count.
         */
        private long steps;

        /**
         * Current active depth.
         */
        private int depth;

        /**
         * Exact successful size count.
         */
        private long size;

        /**
         * First exhausted dimension, or {@code null} while live.
         */
        @Nullable
        private BudgetDimension exhausted;

        /**
         * Creates an empty exact model.
         *
         * @param maxSteps the positive step limit
         * @param maxDepth the positive depth limit
         * @param maxSize the positive size limit
         */
        private CounterModel(final long maxSteps, final int maxDepth, final long maxSize) {
            this.maxSteps = maxSteps;
            this.maxDepth = maxDepth;
            this.maxSize = maxSize;
        }

        /**
         * Applies an ordinary step charge or records step exhaustion.
         *
         * @param count the non-negative requested count
         * @return {@code true} when the operation succeeds
         */
        private boolean step(final long count) {
            if (this.exhausted != null) {
                return false;
            }
            if (count > this.maxSteps - this.steps) {
                this.exhaust(BudgetDimension.STEPS);
                return false;
            }
            this.steps += count;
            return true;
        }

        /**
         * Applies an all-or-nothing reservation without recording exhaustion.
         *
         * @param count the non-negative requested count
         * @return {@code true} when the reservation succeeds
         */
        private boolean tryCharge(final long count) {
            if (this.exhausted != null || count > this.maxSteps - this.steps) {
                return false;
            }
            this.steps += count;
            return true;
        }

        /**
         * Enters a level or records depth exhaustion.
         *
         * @return {@code true} when the operation succeeds
         */
        private boolean enter() {
            if (this.exhausted != null) {
                return false;
            }
            if (this.depth >= this.maxDepth) {
                this.exhaust(BudgetDimension.DEPTH);
                return false;
            }
            this.depth++;
            return true;
        }

        /**
         * Leaves one active model level.
         */
        private void exit() {
            this.depth--;
        }

        /**
         * Applies a size charge or records size exhaustion.
         *
         * @param units the non-negative requested units
         * @return {@code true} when the operation succeeds
         */
        private boolean charge(final long units) {
            if (this.exhausted != null) {
                return false;
            }
            if (units > this.maxSize - this.size) {
                this.exhaust(BudgetDimension.SIZE);
                return false;
            }
            this.size += units;
            return true;
        }

        /**
         * Records the first explicit or implicit exhaustion.
         *
         * @param dimension the proposed dimension
         */
        private void exhaust(@NotNull final BudgetDimension dimension) {
            if (this.exhausted == null) {
                this.exhausted = dimension;
            }
        }

        /**
         * Returns the exact step count.
         *
         * @return successful steps
         */
        private long steps() {
            return this.steps;
        }

        /**
         * Returns the current active depth.
         *
         * @return active levels
         */
        private int depth() {
            return this.depth;
        }

        /**
         * Returns the exact size count.
         *
         * @return successful size units
         */
        private long size() {
            return this.size;
        }

        /**
         * Returns the first exhausted dimension.
         *
         * @return the sticky dimension, or {@code null}
         */
        @Nullable
        private BudgetDimension exhaustion() {
            return this.exhausted;
        }

        /**
         * Maps a non-null exhausted dimension to its configured numeric limit.
         *
         * @param dimension the exhausted dimension
         * @return the model limit in the dimension's unit
         */
        private long limitOf(@NotNull final BudgetDimension dimension) {
            return switch (dimension) {
                case STEPS -> this.maxSteps;
                case DEPTH -> this.maxDepth;
                case SIZE -> this.maxSize;
                case TIME -> Long.MAX_VALUE;
            };
        }
    }
}

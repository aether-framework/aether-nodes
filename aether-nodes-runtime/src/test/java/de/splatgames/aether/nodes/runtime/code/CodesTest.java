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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.runtime.frame.Frame;
import de.splatgames.aether.nodes.runtime.frame.SlotKind;
import de.splatgames.aether.nodes.runtime.frame.SlotScope;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed-code factory behavior, validation, completion handling and exact metering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodesTest {

    @Test
    @DisplayName("a block runs in order and stops at the first non-normal completion")
    void blockStopsAtFirstCompletion() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] visits = {0};
        final StatementCode code = Codes.block(
                (ignoredFrame, ignoredContext) -> {
                    visits[0]++;
                    return Completion.NORMAL;
                },
                (ignoredFrame, ignoredContext) -> {
                    visits[0] += 10;
                    return Completion.RETURN;
                },
                (ignoredFrame, ignoredContext) -> {
                    visits[0] += 100;
                    return Completion.NORMAL;
                });

        final Completion completion = code.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.RETURN),
                () -> assertThat(visits[0]).isEqualTo(11),
                () -> assertThat(context.stepsUsed()).isZero(),
                () -> assertThat(Codes.block().execute(frame, context)).isEqualTo(Completion.NORMAL));
    }

    @Test
    @DisplayName("a list block snapshots through iteration and ignores later source mutation")
    void blockSnapshotsListWithoutIndexedReads() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] visits = {0};
        final StatementCode original = (ignoredFrame, ignoredContext) -> {
            visits[0]++;
            return Completion.NORMAL;
        };
        final List<StatementCode> source = new ArrayList<>();
        source.add(original);
        final StatementCode fromMutable = Codes.block(source);
        source.set(0, (ignoredFrame, ignoredContext) -> {
            visits[0] += 100;
            return Completion.NORMAL;
        });
        final StatementCode fromIterationOnly = Codes.block(new IterationOnlyList(List.of(original)));

        fromMutable.execute(frame, context);
        fromIterationOnly.execute(frame, context);

        assertThat(visits[0]).isEqualTo(2);
    }

    @Test
    @DisplayName("block validation names null arrays, lists, elements and completion results")
    void blockRejectsNulls() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final StatementCode returnsNull = (ignoredFrame, ignoredContext) -> null;
        final List<StatementCode> withNull = new ArrayList<>();
        withNull.add(normal());
        withNull.add(null);
        withNull.add(normal());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.block((StatementCode[]) null))
                        .withMessage("statements"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.block((List<StatementCode>) null))
                        .withMessage("statements"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.block(normal(), null, normal()))
                        .withMessage("statements[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.block(withNull))
                        .withMessage("statements[1]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.block(List.of(normal(), returnsNull)).execute(frame, context))
                        .withMessage("statements[1] returned null"));
    }

    @Test
    @Timeout(60)
    @DisplayName("a normally completing block does not allocate failure messages")
    void blockDoesNotAllocateFailureMessages() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final StatementCode block = Codes.block(
                normal(), normal(), normal(), normal(), normal(), normal(), normal(), normal());
        final com.sun.management.ThreadMXBean allocationBean = allocationBean();
        final long threadId = Thread.currentThread().threadId();
        for (int iteration = 0; iteration < 100_000; iteration++) {
            block.execute(frame, context);
        }

        final long before = allocationBean.getThreadAllocatedBytes(threadId);
        Completion completion = Completion.NORMAL;
        for (int iteration = 0; iteration < 100_000; iteration++) {
            completion = block.execute(frame, context);
        }
        final long allocated = allocationBean.getThreadAllocatedBytes(threadId) - before;
        final Completion completionResult = completion;

        assertAll(
                () -> assertThat(completionResult).isEqualTo(Completion.NORMAL),
                () -> assertThat(allocated)
                        .as("post-warmup block success-path allocations")
                        .isLessThan(1_024L));
    }

    @Test
    @DisplayName("while charges before each condition including the final false test")
    void whileLoopChargesExactSteps() {
        final Frame frame = frame(0, 1, null);
        final ExecutionContext context = context();
        final StatementCode loop = Codes.whileLoop(
                Codes.localLessThan(0, 3L),
                Codes.incrementLocal(0, 1L));

        final Completion completion = loop.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.getLong(0)).isEqualTo(3L),
                () -> assertThat(context.stepsUsed()).isEqualTo(4L));
    }

    @Test
    @DisplayName("do-while charges before each body and evaluates false after one body")
    void doWhileLoopChargesExactSteps() {
        final Frame frame = frame(0, 1, null);
        final ExecutionContext context = context();
        final StatementCode loop = Codes.doWhileLoop(
                Codes.incrementLocal(0, 1L),
                (ignoredFrame, ignoredContext) -> false);

        final Completion completion = loop.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.getLong(0)).isEqualTo(1L),
                () -> assertThat(context.stepsUsed()).isEqualTo(1L));
    }

    @Test
    @DisplayName("a consumed do-while continue evaluates the condition next")
    void doWhileContinueEvaluatesCondition() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] conditions = {0};
        final StatementCode loop = Codes.doWhileLoop(
                Codes.continueLoop(Frame.NO_LABEL),
                (ignoredFrame, ignoredContext) -> {
                    conditions[0]++;
                    return false;
                });

        final Completion completion = loop.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(conditions[0]).isEqualTo(1),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL),
                () -> assertThat(context.stepsUsed()).isEqualTo(1L));
    }

    @Test
    @DisplayName("a matching do-while break completes normally and clears its label")
    void doWhileConsumesMatchingBreak() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] conditions = {0};
        final StatementCode loop = Codes.doWhileLoop(4,
                Codes.breakLoop(4),
                (ignoredFrame, ignoredContext) -> {
                    conditions[0]++;
                    return true;
                });

        final Completion completion = loop.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL),
                () -> assertThat(conditions[0]).isZero(),
                () -> assertThat(context.stepsUsed()).isEqualTo(1L));
    }

    @Test
    @DisplayName("a matching labelled do-while continue clears its label before testing the condition")
    void doWhileConsumesMatchingLabelledContinue() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] conditions = {0};
        final StatementCode loop = Codes.doWhileLoop(4,
                Codes.continueLoop(4),
                (ignoredFrame, ignoredContext) -> {
                    conditions[0]++;
                    return false;
                });

        final Completion completion = loop.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL),
                () -> assertThat(conditions[0]).isEqualTo(1),
                () -> assertThat(context.stepsUsed()).isEqualTo(1L));
    }

    @Test
    @DisplayName("an inner loop propagates an outer break which the outer loop consumes")
    void propagatesLabelledBreakToOuterLoop() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final StatementCode inner = Codes.whileLoop(2, alwaysTrue(), Codes.breakLoop(1));
        final StatementCode outer = Codes.whileLoop(1, alwaysTrue(), inner);

        final Completion completion = outer.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL),
                () -> assertThat(context.stepsUsed()).isEqualTo(2L));
    }

    @Test
    @DisplayName("consuming a labelled break clears the label before a later bare break")
    void clearsConsumedLabel() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final Completion first = Codes.whileLoop(7, alwaysTrue(), Codes.breakLoop(7)).execute(frame, context);
        final StatementCode bareBreak = (ignoredFrame, ignoredContext) -> Completion.BREAK;
        final Completion second = Codes.whileLoop(alwaysTrue(), bareBreak).execute(frame, context);

        assertAll(
                () -> assertThat(first).isEqualTo(Completion.NORMAL),
                () -> assertThat(second).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL));
    }

    @Test
    @DisplayName("a do-while clears a consumed label before a later bare break")
    void doWhileClearsConsumedLabel() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final Completion first = Codes.doWhileLoop(7, Codes.breakLoop(7), alwaysTrue()).execute(frame, context);
        final StatementCode bareBreak = (ignoredFrame, ignoredContext) -> Completion.BREAK;
        final Completion second = Codes.doWhileLoop(bareBreak, alwaysTrue()).execute(frame, context);

        assertAll(
                () -> assertThat(first).isEqualTo(Completion.NORMAL),
                () -> assertThat(second).isEqualTo(Completion.NORMAL),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL));
    }

    @Test
    @DisplayName("a matching labelled while continue clears its label before the next condition")
    void whileConsumesMatchingLabelledContinue() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] conditions = {0};
        final StatementCode loop = Codes.whileLoop(4,
                (ignoredFrame, ignoredContext) -> conditions[0]++ == 0,
                Codes.continueLoop(4));

        final Completion completion = loop.execute(frame, context);

        assertAll(
                () -> assertThat(completion).isEqualTo(Completion.NORMAL),
                () -> assertThat(conditions[0]).isEqualTo(2),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL),
                () -> assertThat(context.stepsUsed()).isEqualTo(2L));
    }

    @Test
    @DisplayName("unmatched continue and break completions preserve their label")
    void preservesPropagatedLabels() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final Completion continued = Codes.whileLoop(1, alwaysTrue(), Codes.continueLoop(2))
                .execute(frame, context);

        assertAll(
                () -> assertThat(continued).isEqualTo(Completion.CONTINUE),
                () -> assertThat(frame.completionLabel()).isEqualTo(2));
        final Completion broken = Codes.doWhileLoop(1, Codes.breakLoop(3), alwaysTrue())
                .execute(frame, context);
        assertAll(
                () -> assertThat(broken).isEqualTo(Completion.BREAK),
                () -> assertThat(frame.completionLabel()).isEqualTo(3));
    }

    @Test
    @DisplayName("return completion propagates unchanged through blocks and both loop forms")
    void propagatesReturn() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final StatementCode returning = (ignoredFrame, ignoredContext) -> Completion.RETURN;

        assertAll(
                () -> assertThat(Codes.block(returning).execute(frame, context)).isEqualTo(Completion.RETURN),
                () -> assertThat(Codes.whileLoop(alwaysTrue(), returning).execute(frame, context))
                        .isEqualTo(Completion.RETURN),
                () -> assertThat(Codes.doWhileLoop(returning, alwaysTrue()).execute(frame, context))
                        .isEqualTo(Completion.RETURN));
    }

    @Test
    @DisplayName("loops reject null body completions")
    void loopsRejectNullCompletion() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final StatementCode returnsNull = (ignoredFrame, ignoredContext) -> null;

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.whileLoop(alwaysTrue(), returnsNull).execute(frame, context))
                        .withMessage("body returned null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.doWhileLoop(returnsNull, alwaysTrue()).execute(frame, context))
                        .withMessage("body returned null"));
    }

    @Test
    @DisplayName("step limit behavior is exact and independent of the check window")
    void loopStepLimitIsWindowIndependent() {
        for (final int window : new int[]{1, 7, 4_096}) {
            final ExecutionContext context = ExecutionContext.builder()
                    .limits(ExecutionLimits.DEFAULTS.withMaxSteps(10L).withCheckWindow(window))
                    .build();
            final Frame frame = frame(0, 0, null);
            final StatementCode infinite = Codes.whileLoop(alwaysTrue(), normal());

            assertThatThrownBy(() -> infinite.execute(frame, context)).isInstanceOf(StepLimitExceeded.class);
            assertThat(context.stepsUsed()).isEqualTo(10L);
        }
    }

    @Test
    @DisplayName("conditionals execute only the selected branch and preserve its completion")
    void executesConditionalBranches() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] branch = {0};
        final StatementCode thenCode = (ignoredFrame, ignoredContext) -> {
            branch[0] = 1;
            return Completion.BREAK;
        };
        final StatementCode otherwise = (ignoredFrame, ignoredContext) -> {
            branch[0] = 2;
            return Completion.CONTINUE;
        };

        assertAll(
                () -> assertThat(Codes.ifThen((ignoredFrame, ignoredContext) -> false, thenCode)
                        .execute(frame, context)).isEqualTo(Completion.NORMAL),
                () -> assertThat(branch[0]).isZero(),
                () -> assertThat(Codes.ifThen((ignoredFrame, ignoredContext) -> true, thenCode)
                        .execute(frame, context)).isEqualTo(Completion.BREAK),
                () -> assertThat(branch[0]).isEqualTo(1),
                () -> assertThat(Codes.ifThenElse(
                                (ignoredFrame, ignoredContext) -> false, thenCode, otherwise)
                        .execute(frame, context)).isEqualTo(Completion.CONTINUE),
                () -> assertThat(branch[0]).isEqualTo(2));
    }

    @Test
    @DisplayName("conditionals reject a null completion from their selected branch")
    void conditionalsRejectNullCompletions() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final StatementCode returnsNull = (ignoredFrame, ignoredContext) -> null;

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.ifThen(alwaysTrue(), returnsNull).execute(frame, context))
                        .withMessage("thenCode returned null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.ifThenElse(alwaysTrue(), returnsNull, normal()).execute(frame, context))
                        .withMessage("thenCode returned null"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.ifThenElse(
                                (ignoredFrame, ignoredContext) -> false, normal(), returnsNull).execute(frame, context))
                        .withMessage("otherwise returned null"));
    }

    @Test
    @DisplayName("evaluation and return factories update only their documented registers")
    void evaluatesAndReturnsValues() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        final int[] visits = {0};
        final Completion evaluated = Codes.evaluate((ignoredFrame, ignoredContext) -> {
            visits[0]++;
            return "discarded";
        }).execute(frame, context);
        final Completion objectReturn = Codes.returnValue(Codes.constant("value")).execute(frame, context);
        final Completion longReturn = Codes.returnLong(Codes.constantLong(42L)).execute(frame, context);

        assertAll(
                () -> assertThat(evaluated).isEqualTo(Completion.NORMAL),
                () -> assertThat(visits[0]).isEqualTo(1),
                () -> assertThat(objectReturn).isEqualTo(Completion.RETURN),
                () -> assertThat(frame.returnValue()).isEqualTo("value"),
                () -> assertThat(longReturn).isEqualTo(Completion.RETURN),
                () -> assertThat(frame.returnLong()).isEqualTo(42L));
    }

    @Test
    @DisplayName("break and continue factories always write even the unlabelled sentinel")
    void writesCompletionLabels() {
        final Frame frame = frame(0, 0, null);
        final ExecutionContext context = context();
        frame.completionLabel(9);

        final Completion broken = Codes.breakLoop(Frame.NO_LABEL).execute(frame, context);
        assertAll(
                () -> assertThat(broken).isEqualTo(Completion.BREAK),
                () -> assertThat(frame.completionLabel()).isEqualTo(Frame.NO_LABEL));
        final Completion continued = Codes.continueLoop(5).execute(frame, context);
        assertAll(
                () -> assertThat(continued).isEqualTo(Completion.CONTINUE),
                () -> assertThat(frame.completionLabel()).isEqualTo(5));
    }

    @Test
    @DisplayName("constant, local, captured and assignment factories use the selected slots")
    void loadsAndAssignsSlots() {
        final Frame parent = frame(1, 1, null);
        final Frame frame = frame(1, 2, parent);
        final ExecutionContext context = context();
        parent.set(0, "captured");

        final Completion objectAssigned = Codes.assignLocal(0, Codes.constant("local")).execute(frame, context);
        final Completion longAssigned = Codes.assignLocalLong(0, Codes.constantLong(7L)).execute(frame, context);
        final Object local = Codes.local(0).execute(frame, context);
        final long localLong = Codes.localLong(0).executeLong(frame, context);
        final Object captured = Codes.captured(1, 0).execute(frame, context);

        assertAll(
                () -> assertThat(objectAssigned).isEqualTo(Completion.NORMAL),
                () -> assertThat(longAssigned).isEqualTo(Completion.NORMAL),
                () -> assertThat(local).isEqualTo("local"),
                () -> assertThat(localLong).isEqualTo(7L),
                () -> assertThat(captured).isEqualTo("captured"),
                () -> assertThat(Codes.constant(null).execute(frame, context)).isNull());
    }

    @Test
    @DisplayName("captured loads follow every requested parent link and reject a short chain")
    void loadsCapturedSlotAtEveryDepth() {
        final Frame outer = frame(1, 0, null);
        final Frame middle = frame(1, 0, outer);
        final Frame frame = frame(1, 0, middle);
        final ExecutionContext context = context();
        outer.set(0, "outer");

        assertAll(
                () -> assertThat(Codes.captured(2, 0).execute(frame, context)).isEqualTo("outer"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Codes.captured(3, 0).execute(frame, context)));
    }

    @Test
    @DisplayName("comparison, wrapping increment and boxing factories preserve primitive semantics")
    void computesPrimitiveOperations() {
        final Frame frame = frame(0, 1, null);
        final ExecutionContext context = context();
        frame.setLong(0, Long.MAX_VALUE);

        final boolean less = Codes.localLessThan(0, Long.MAX_VALUE).executeBoolean(frame, context);
        Codes.incrementLocal(0, 1L).execute(frame, context);

        assertAll(
                () -> assertThat(less).isFalse(),
                () -> assertThat(frame.getLong(0)).isEqualTo(Long.MIN_VALUE),
                () -> assertThat(Codes.boxed(Codes.constantLong(7L)).execute(frame, context)).isEqualTo(7L),
                () -> assertThat(Codes.boxedDouble((ignoredFrame, ignoredContext) -> -0.0)
                        .execute(frame, context)).isEqualTo(-0.0),
                () -> assertThat(Codes.boxedBoolean((ignoredFrame, ignoredContext) -> true)
                        .execute(frame, context)).isEqualTo(true));
    }

    @Test
    @DisplayName("labels, slots and capture depths are validated at construction")
    void validatesNumericArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Codes.whileLoop(-2, alwaysTrue(), normal())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Codes.doWhileLoop(-2, normal(), alwaysTrue())),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.breakLoop(-2)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.continueLoop(-2)),
                () -> assertThat(Codes.breakLoop(-1)).isNotNull(),
                () -> assertThat(Codes.continueLoop(0)).isNotNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.local(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.localLong(65_536)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.captured(0, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.captured(65_536, 0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.captured(1, 65_536)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Codes.assignLocal(-1, Codes.constant(null))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> Codes.assignLocalLong(65_536, Codes.constantLong(0L))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.localLessThan(-1, 0L)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Codes.incrementLocal(65_536, 0L)));
    }

    @Test
    @DisplayName("every required child code argument is rejected when null")
    void rejectsNullCodeArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.whileLoop(null, normal())),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.whileLoop(alwaysTrue(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.doWhileLoop(null, alwaysTrue())),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.doWhileLoop(normal(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.ifThen(null, normal())),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.ifThen(alwaysTrue(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.ifThenElse(null, normal(), normal())),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.ifThenElse(alwaysTrue(), null, normal())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Codes.ifThenElse(alwaysTrue(), normal(), null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.evaluate(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.returnValue(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.returnLong(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.assignLocal(0, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.assignLocalLong(0, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.boxed(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.boxedDouble(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> Codes.boxedBoolean(null)));
    }

    /**
     * Returns the platform allocation bean used to detect success-path allocations.
     *
     * @return an enabled allocation-measurement bean
     * @throws AssertionError if the current VM cannot measure thread allocations
     */
    @NotNull
    private static com.sun.management.ThreadMXBean allocationBean() {
        final java.lang.management.ThreadMXBean platformBean = ManagementFactory.getThreadMXBean();
        if (!(platformBean instanceof final com.sun.management.ThreadMXBean allocationBean)) {
            throw new AssertionError("the platform VM must expose ThreadMXBean allocation measurement");
        }
        if (!allocationBean.isThreadAllocatedMemorySupported()) {
            throw new AssertionError("the platform VM must support ThreadMXBean allocation measurement");
        }
        if (!allocationBean.isThreadAllocatedMemoryEnabled()) {
            allocationBean.setThreadAllocatedMemoryEnabled(true);
        }
        return allocationBean;
    }

    /**
     * Creates a normally completing statement for concise composite tests.
     *
     * @return a stateless normal statement
     */
    @NotNull
    private static StatementCode normal() {
        return (frame, context) -> Completion.NORMAL;
    }

    /**
     * Creates an always-true condition for concise loop tests.
     *
     * @return a stateless true condition
     */
    @NotNull
    private static BooleanCode alwaysTrue() {
        return (frame, context) -> true;
    }

    /**
     * Creates a fresh unlimited execution context.
     *
     * @return a new context
     */
    @NotNull
    private static ExecutionContext context() {
        return ExecutionContext.builder().limits(ExecutionLimits.UNLIMITED).build();
    }

    /**
     * Creates a frame with sequentially declared slots and an optional parent.
     *
     * @param objectSlots number of object slots
     * @param primitiveSlots number of primitive slots
     * @param parent optional parent frame
     * @return a new frame
     */
    @NotNull
    private static Frame frame(final int objectSlots,
                               final int primitiveSlots,
                               @Nullable final Frame parent) {
        final SlotScope scope = SlotScope.function("test");
        for (int slot = 0; slot < objectSlots; slot++) {
            scope.declare("o" + slot, null, SlotKind.OBJECT);
        }
        for (int slot = 0; slot < primitiveSlots; slot++) {
            scope.declare("p" + slot, null, SlotKind.PRIMITIVE);
        }
        scope.close();
        return new Frame(scope.layout(), parent);
    }

    /**
     * Exposes iteration and array conversion while making any indexed read fail.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IterationOnlyList extends AbstractList<StatementCode> {

        /**
         * Backing values exposed only through iteration.
         */
        @NotNull
        private final List<StatementCode> values;

        /**
         * Creates an iteration-only view over fixed values.
         *
         * @param values backing values
         */
        private IterationOnlyList(@NotNull final List<StatementCode> values) {
            this.values = values;
        }

        /**
         * Rejects indexed access deliberately.
         *
         * @param index ignored index
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public StatementCode get(final int index) {
            throw new AssertionError("indexed access is forbidden");
        }

        /**
         * Returns the fixed number of backing values.
         *
         * @return backing size
         */
        @Override
        public int size() {
            return this.values.size();
        }

        /**
         * Iterates the backing values without indexed reads.
         *
         * @return backing iterator
         */
        @NotNull
        @Override
        public Iterator<StatementCode> iterator() {
            return this.values.iterator();
        }
    }
}

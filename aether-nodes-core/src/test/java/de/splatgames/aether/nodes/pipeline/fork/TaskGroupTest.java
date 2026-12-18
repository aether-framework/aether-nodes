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

package de.splatgames.aether.nodes.pipeline.fork;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies fixed-size task execution, capture and deterministic failure selection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TaskGroupTest {

    @Test
    @DisplayName("an empty group runs once without invoking its body")
    void runsEmptyGroup() {
        final TaskGroup group = group(0, Cancellation.NONE);

        group.run(index -> {
            throw new AssertionError("empty body invoked");
        });

        assertAll(
                () -> assertThat(group.size()).isZero(),
                () -> assertThat(group.failureCount()).isZero(),
                () -> assertThat(group.selectFailure()).isNull(),
                () -> assertThat(group.toString()).isEqualTo("TaskGroup[size=0, completed=0, failures=0]"),
                () -> assertThatIllegalStateException().isThrownBy(() -> group.run(index -> null))
                        .withMessage("this task group has already run"));
    }

    @Test
    @DisplayName("inline execution preserves index order and captures results")
    void runsInlineInIndexOrder() {
        final List<Integer> order = new ArrayList<>();
        final TaskGroup group = group(4, Cancellation.NONE);

        group.run(index -> {
            order.add(index);
            return "r" + index;
        });

        assertAll(
                () -> assertThat(order).containsExactly(0, 1, 2, 3),
                () -> assertThat(group.result(0)).isEqualTo("r0"),
                () -> assertThat(group.result(3)).isEqualTo("r3"),
                () -> assertThat(group.failure(2)).isNull(),
                () -> assertThat(group.toString()).isEqualTo("TaskGroup[size=4, completed=4, failures=0]"));
    }

    @Test
    @DisplayName("runtime failures are captured by index and cancel the group token")
    void capturesFailureAndCancels() {
        final IllegalStateException expected = new IllegalStateException("broken");
        final TaskGroup group = group(3, Cancellation.NONE);

        group.run(index -> {
            if (index == 1) {
                throw expected;
            }
            return index;
        });

        assertAll(
                () -> assertThat(group.failure(1)).isSameAs(expected),
                () -> assertThat(group.failureCount()).isEqualTo(1),
                () -> assertThat(group.selectFailure()).isSameAs(expected),
                () -> assertThat(group.cancellation().isCancelledLocally()).isTrue());
    }

    @Test
    @DisplayName("a cancellation failure does not request sibling cancellation")
    void doesNotCancelForCancellationFailure() {
        final TaskGroup group = group(2, Cancellation.NONE);

        group.run(index -> {
            if (index == 0) {
                throw CancelledException.shared();
            }
            return "ok";
        });

        assertAll(
                () -> assertThat(group.cancellation().isCancelledLocally()).isFalse(),
                () -> assertThat(group.result(1)).isEqualTo("ok"),
                () -> assertThat(group.selectFailure()).isSameAs(CancelledException.shared()));
    }

    @Test
    @DisplayName("virtual machine errors outrank lower-index ordinary failures")
    void prioritizesVirtualMachineError() {
        final IllegalStateException ordinary = new IllegalStateException("ordinary");
        final StackOverflowError fatal = new StackOverflowError("fatal");
        final TaskGroup group = group(3, Cancellation.NONE);

        group.run(index -> {
            if (index == 0) {
                throw ordinary;
            }
            if (index == 2) {
                throw fatal;
            }
            return null;
        });

        assertThat(group.selectFailure()).isSameAs(fatal);
    }

    @Test
    @DisplayName("parent cancellation selects the lowest-index cancellation failure")
    void prioritizesCancellationWhenParentIsCancelled() {
        final IllegalStateException ordinary = new IllegalStateException("ordinary");
        final CancelledException cancellation = CancelledException.shared();
        final TaskGroup group = group(3, () -> true);

        group.run(index -> {
            if (index == 0) {
                throw ordinary;
            }
            if (index == 1) {
                throw cancellation;
            }
            return null;
        });

        assertThat(group.selectFailure()).isSameAs(cancellation);
    }

    @Test
    @DisplayName("without parent cancellation the lowest-index non-cancellation failure wins")
    void prioritizesOrdinaryFailure() {
        final CancelledException cancellation = CancelledException.shared();
        final IllegalArgumentException firstOrdinary = new IllegalArgumentException("first");
        final IllegalStateException secondOrdinary = new IllegalStateException("second");
        final TaskGroup group = group(4, Cancellation.NONE);

        group.run(index -> switch (index) {
            case 0 -> throw cancellation;
            case 1 -> throw firstOrdinary;
            case 2 -> throw secondOrdinary;
            default -> null;
        });

        assertThat(group.selectFailure()).isSameAs(firstOrdinary);
    }

    @Test
    @DisplayName("a submission error follows completed executor-backed children")
    void completesExecutorBackedChildrenBeforeRethrowingSubmissionError() {
        final LinkageError expected = new LinkageError("submission failure");
        final Executor executor = command -> {
            throw expected;
        };
        final TaskGroup group = new TaskGroup(2, new LinkedCancellation(Cancellation.NONE), executor);

        assertThatThrownBy(() -> group.run(index -> "r" + index)).isSameAs(expected);

        assertAll(
                () -> assertThat(group.result(0)).isEqualTo("r0"),
                () -> assertThat(group.result(1)).isEqualTo("r1"),
                () -> assertThat(group.failureCount()).isZero(),
                () -> assertThat(group.cancellation().isCancelledLocally()).isTrue());
    }

    @Test
    @DisplayName("a checked submission failure becomes an illegal state after every child completes")
    void wrapsCheckedSubmissionFailureAfterExecutorBackedChildrenComplete() {
        final Exception expected = new Exception("submission failure");
        final Executor executor = command -> TaskGroupTest.<RuntimeException>throwUnchecked(expected);
        final TaskGroup group = new TaskGroup(2, new LinkedCancellation(Cancellation.NONE), executor);

        assertThatThrownBy(() -> group.run(index -> "r" + index))
                .isInstanceOfSatisfying(IllegalStateException.class,
                        failure -> assertThat(failure.getCause()).isSameAs(expected))
                .hasMessage("the executor threw a checked failure");

        assertAll(
                () -> assertThat(group.result(0)).isEqualTo("r0"),
                () -> assertThat(group.result(1)).isEqualTo("r1"),
                () -> assertThat(group.failureCount()).isZero());
    }

    @Test
    @DisplayName("indexed result access rejects values outside the fixed group range")
    void rejectsOutOfRangeResultAndFailureAccess() {
        final TaskGroup group = group(1, Cancellation.NONE);

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> group.result(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> group.result(1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> group.failure(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> group.failure(1)));
    }

    @Test
    @DisplayName("constructor and run validate size cancellation and body")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesArguments() {
        final LinkedCancellation cancellation = new LinkedCancellation(Cancellation.NONE);
        final TaskGroup group = new TaskGroup(1, cancellation, null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new TaskGroup(-1, cancellation, null))
                        .withMessage("size must not be negative: -1"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new TaskGroup(0, null, null)).withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> group.run(null)).withMessage("body"));
    }

    /**
     * Throws one checked throwable through the executor's unchecked callback boundary.
     *
     * @param <T> declared unchecked type used only for compiler typing
     * @param failure the throwable to raise
     * @throws T always
     */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void throwUnchecked(@NotNull final Throwable failure) throws T {
        throw (T) failure;
    }

    /**
     * Creates one inline group with a linked token.
     *
     * @param size fixed child count
     * @param parent parent cancellation token
     * @return a new task group
     */
    @NotNull
    private static TaskGroup group(final int size, @NotNull final Cancellation parent) {
        return new TaskGroup(size, new LinkedCancellation(parent), null);
    }
}

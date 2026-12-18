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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Cancels one fan-out child after its parent or a lower-index sibling fails.
 *
 * <p>Every child of a group shares an atomic lowest-failed-index counter. A failure at index {@code k} therefore
 * cancels only children with indices greater than {@code k}; a higher-index failure never prevents a lower-index child
 * from producing the deterministic selected outcome. When configured with a task group, a failed executor submission
 * stops every child because it has no ordered child index. Nested fan-outs may form token chains, so both polling
 * methods walk those chains iteratively.
 *
 * <p>The token is immutable apart from the shared thread-safe counter and is safe for concurrent polling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TaskGroup
 * @see LinkedCancellation
 */
@ApiStatus.Internal
public final class ForkCancellation implements Cancellation {

    /**
     * Parent task token, possibly another fork token.
     */
    @NotNull
    private final Cancellation parent;

    /**
     * Group whose failed executor submission stops all of its unstarted children.
     */
    @Nullable
    private final TaskGroup taskGroup;

    /**
     * Lowest index whose child failed with a non-cancellation throwable.
     */
    @NotNull
    private final AtomicInteger failedIndex;

    /**
     * Index of the child governed by this token.
     */
    private final int index;

    /**
     * Creates one child token over a group's shared failure index.
     *
     * @param parent the parent task token
     * @param failedIndex the shared lowest-failed-index counter
     * @param index the child index
     * @throws NullPointerException if {@code parent} or {@code failedIndex} is {@code null}
     */
    public ForkCancellation(@NotNull final Cancellation parent,
                            @NotNull final AtomicInteger failedIndex,
                            final int index) {
        this.parent = Objects.requireNonNull(parent, "parent");
        this.taskGroup = null;
        this.failedIndex = Objects.requireNonNull(failedIndex, "failedIndex");
        this.index = index;
    }

    /**
     * Creates one child token that also observes an executor submission failure in its task group.
     *
     * <p>Ordinary child failures remain directed by {@code failedIndex}; a local task-group cancellation caused by
     * such a failure therefore cannot stop a lower-index child. A failed submission has no child index, so it stops
     * every child through {@code taskGroup}.
     *
     * @param parent the parent task token
     * @param taskGroup the group that reports failed executor submission
     * @param failedIndex the shared lowest-failed-index counter
     * @param index the child index
     * @throws NullPointerException if {@code parent}, {@code taskGroup} or {@code failedIndex} is {@code null}
     */
    public ForkCancellation(@NotNull final Cancellation parent,
                            @NotNull final TaskGroup taskGroup,
                            @NotNull final AtomicInteger failedIndex,
                            final int index) {
        this.parent = Objects.requireNonNull(parent, "parent");
        this.taskGroup = Objects.requireNonNull(taskGroup, "taskGroup");
        this.failedIndex = Objects.requireNonNull(failedIndex, "failedIndex");
        this.index = index;
    }

    /**
     * Reports parent cancellation, failed executor submission or sibling failure at any nested fork level.
     *
     * @return {@code true} when the child should stop
     */
    @Override
    public boolean isCancelled() {
        boolean siblingFailed = false;
        boolean submissionFailed = false;
        Cancellation cursor = this;
        while (cursor instanceof ForkCancellation fork) {
            siblingFailed |= fork.failedIndex.get() < fork.index;
            submissionFailed |= fork.taskGroup != null && fork.taskGroup.submissionFailed();
            cursor = fork.parent;
        }
        return cursor.isCancelled() || submissionFailed || siblingFailed;
    }

    /**
     * Preserves the outer parent reason before applying submission or sibling cancellation.
     *
     * @throws CancelledException if the first non-fork parent is cancelled, an executor submission failed or any
     *                            lower-index sibling failed
     */
    @Override
    public void checkCancelled() {
        boolean siblingFailed = false;
        boolean submissionFailed = false;
        Cancellation cursor = this;
        while (cursor instanceof ForkCancellation fork) {
            siblingFailed |= fork.failedIndex.get() < fork.index;
            submissionFailed |= fork.taskGroup != null && fork.taskGroup.submissionFailed();
            cursor = fork.parent;
        }
        cursor.checkCancelled();
        if (submissionFailed || siblingFailed) {
            throw CancelledException.shared();
        }
    }

    /**
     * Returns the local child index and sibling-cancellation state without traversing the parent.
     *
     * @return a bounded token summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ForkCancellation[index=" + this.index + ", siblingFailed="
                + (this.failedIndex.get() < this.index) + "]";
    }
}

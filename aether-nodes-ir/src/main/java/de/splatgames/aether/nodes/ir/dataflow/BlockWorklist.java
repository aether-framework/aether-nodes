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

package de.splatgames.aether.nodes.ir.dataflow;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Queues each dense block priority at most once and removes the smallest priority first.
 *
 * <p>A binary min-heap keeps push and pop logarithmic in the priority count. The fixed arrays are bounded by the number
 * of reachable blocks, so no operation allocates after construction. Instances are single-use and not thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BlockWorklist {

    /**
     * Binary min-heap of queued priorities.
     */
    @NotNull
    private final int[] heap;

    /**
     * Membership flags indexed by dense priority.
     */
    @NotNull
    private final boolean[] queued;

    /**
     * Number of occupied heap positions.
     */
    private int size;

    /**
     * Creates an empty worklist over a dense priority range.
     *
     * @param priorityCount the number of valid priorities
     */
    BlockWorklist(@Range(from = 0, to = Integer.MAX_VALUE) final int priorityCount) {
        this.heap = new int[priorityCount];
        this.queued = new boolean[priorityCount];
    }

    /**
     * Queues a priority unless it is already present.
     *
     * @param priority the dense priority to queue
     * @throws IndexOutOfBoundsException if {@code priority} is outside the constructed range
     */
    void push(final int priority) {
        this.requirePriority(priority);
        if (this.queued[priority]) {
            return;
        }
        this.queued[priority] = true;
        int position = this.size;
        this.size++;
        while (position > 0) {
            final int parent = (position - 1) >>> 1;
            final int parentPriority = this.heap[parent];
            if (parentPriority <= priority) {
                break;
            }
            this.heap[position] = parentPriority;
            position = parent;
        }
        this.heap[position] = priority;
    }

    /**
     * Removes and returns the smallest queued priority.
     *
     * @return the smallest priority, or {@code -1} when empty
     */
    int pop() {
        if (this.size == 0) {
            return -1;
        }
        final int result = this.heap[0];
        this.queued[result] = false;
        this.size--;
        if (this.size == 0) {
            return result;
        }
        final int replacement = this.heap[this.size];
        int position = 0;
        while (true) {
            final int left = (position << 1) + 1;
            if (left >= this.size) {
                break;
            }
            final int right = left + 1;
            final int child = right < this.size && this.heap[right] < this.heap[left] ? right : left;
            if (this.heap[child] >= replacement) {
                break;
            }
            this.heap[position] = this.heap[child];
            position = child;
        }
        this.heap[position] = replacement;
        return result;
    }

    /**
     * Reports whether no priorities are queued.
     *
     * @return {@code true} when the next {@link #pop()} returns {@code -1}
     */
    @Contract(pure = true)
    boolean isEmpty() {
        return this.size == 0;
    }

    /**
     * Validates a priority against both fixed arrays.
     *
     * @param priority the candidate priority
     * @throws IndexOutOfBoundsException if the priority is outside the dense range
     */
    private void requirePriority(final int priority) {
        if (priority < 0 || priority >= this.queued.length) {
            throw new IndexOutOfBoundsException(
                    "priority " + priority + " outside [0, " + this.queued.length + ")");
        }
    }
}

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

package de.splatgames.aether.nodes.json.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Range;

import java.util.Arrays;

/**
 * Stores JSON container kinds in one byte per open nesting level.
 *
 * <p>The stack grows geometrically and is mutable. Callers confine each instance to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ContainerStack {

    /**
     * Identifies an object frame.
     */
    public static final byte OBJECT = 1;

    /**
     * Identifies an array frame.
     */
    public static final byte ARRAY = 2;

    /**
     * Initial capacity, large enough for ordinary protocol messages without allocation.
     */
    private static final int INITIAL_CAPACITY = 16;

    /**
     * Stores active kinds from outermost to innermost.
     */
    private byte[] kinds = new byte[INITIAL_CAPACITY];

    /**
     * Number of active entries.
     */
    private int size;

    /**
     * Creates an empty container stack.
     */
    public ContainerStack() {
    }

    /**
     * Adds an object or array kind.
     *
     * @param kind {@link #OBJECT} or {@link #ARRAY}
     * @throws IllegalArgumentException if {@code kind} is not a supported container kind
     */
    public void push(final byte kind) {
        if (kind != OBJECT && kind != ARRAY) {
            throw new IllegalArgumentException("unknown container kind " + kind);
        }
        if (this.size == this.kinds.length) {
            this.kinds = Arrays.copyOf(this.kinds, this.kinds.length * 2);
        }
        this.kinds[this.size++] = kind;
    }

    /**
     * Removes and returns the innermost kind.
     *
     * @return the removed {@link #OBJECT} or {@link #ARRAY}
     * @throws IllegalStateException if the stack is empty
     */
    public byte pop() {
        if (this.size == 0) {
            throw new IllegalStateException("the container stack is empty");
        }
        return this.kinds[--this.size];
    }

    /**
     * Returns the innermost kind without removing it.
     *
     * @return {@link #OBJECT}, {@link #ARRAY}, or {@code 0} when empty
     */
    public byte peek() {
        return this.size == 0 ? 0 : this.kinds[this.size - 1];
    }

    /**
     * Returns the number of open containers.
     *
     * @return the current stack depth
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.size;
    }
}

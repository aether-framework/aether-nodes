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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies one occurrence of a control-flow edge.
 *
 * <p>The edge connects {@code from} to {@code to} through the successor at {@code successorIndex}. Parallel branch
 * arms remain distinct because the successor index is part of the value. {@link Cfg#predecessors(BlockId)} orders
 * edges by ascending source block and then ascending successor index.
 *
 * <p>Instances are immutable and safe to share between threads.
 *
 * @param from the block containing the branching terminator
 * @param successorIndex the non-negative position in that terminator's successor list
 * @param to the target block
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockCall
 */
public record Edge(@NotNull BlockId from,
        @Range(from = 0, to = Integer.MAX_VALUE) int successorIndex,
        @NotNull BlockId to) {

    /**
     * Validates the endpoints and successor position.
     *
     * @throws NullPointerException if {@code from} or {@code to} is {@code null}
     * @throws IllegalArgumentException if {@code successorIndex} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Edge {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (successorIndex < 0) {
            throw new IllegalArgumentException("successor index must not be negative: " + successorIndex);
        }
    }
}

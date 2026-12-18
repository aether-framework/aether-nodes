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

package de.splatgames.aether.nodes.ir.structure;

import de.splatgames.aether.nodes.ir.cfg.ValueId;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Copies one local value into another during structured control transfer.
 *
 * <p>The operation assigns the current value of {@code source} to {@code target}. Both identifiers name locals of the
 * eventual emitter: CFG values, block parameters or temporaries allocated through {@link LocalAllocator}. Moves in one
 * {@link StructuredNode.Moves} node are already sequentialized and execute from first to last; no later move reads a
 * value overwritten by an earlier move. Instances are immutable and thread-safe.
 *
 * @param target the local receiving the copied value
 * @param source the local read before the assignment
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ParallelMoves
 */
public record Move(@NotNull ValueId target, @NotNull ValueId source) {

    /**
     * Validates both local identifiers.
     *
     * @throws NullPointerException if {@code target} or {@code source} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Move {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(source, "source");
    }
}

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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Allocates fresh emitter-local identifiers needed while structuring a CFG.
 *
 * <h2>Contract</h2>
 * Every call returns a non-null identifier that is not a value of the CFG being structured and differs from every
 * identifier returned earlier during that operation. {@link Structurer} checks this contract and rejects a colliding
 * or repeated value. It calls {@link #newLocal()} at most once, only for an irreducible region's shared dispatch
 * selector. It calls {@link #newLocalLike(ValueId)} once per parallel-move cycle so a typed emitter can copy the hinted
 * value's local type.
 *
 * <h2>Thread safety</h2>
 * Implementations may be confined to the calling thread. One structuring operation invokes its allocator only from
 * that thread, and the allocator must not mutate the CFG being structured.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Structurer
 * @see ParallelMoves
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface LocalAllocator {

    /**
     * Allocates a fresh local identifier.
     *
     * @return an identifier outside the CFG value space and all prior allocations
     */
    @NotNull
    ValueId newLocal();

    /**
     * Allocates a fresh local suitable for copying a particular value.
     *
     * <p>The default implementation validates the hint and delegates to {@link #newLocal()}. Typed implementations may
     * use the hint to assign the temporary an equivalent representation.
     *
     * @param value the value whose local type is required
     * @return an identifier outside the CFG value space and all prior allocations
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    default ValueId newLocalLike(@NotNull final ValueId value) {
        Objects.requireNonNull(value, "value");
        return this.newLocal();
    }
}

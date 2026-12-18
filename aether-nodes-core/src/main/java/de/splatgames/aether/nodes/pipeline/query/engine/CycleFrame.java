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

package de.splatgames.aether.nodes.pipeline.query.engine;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.QueryFrame;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Describes one engine-private stack entry used in cross-task cycle chains.
 *
 * <p>Identity, definition, key and position remain stable while the entry is active. Positions strictly increase from
 * root to leaf along one task chain. Description creation may invoke the query definition's user-supplied description
 * function once and is therefore never requested by shared machinery while the wait-graph lock is held.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see YieldSignal
 */
@ApiStatus.Internal
public interface CycleFrame {

    /**
     * Returns the claimed slot represented by the entry.
     *
     * @return the engine-owned slot
     */
    @NotNull
    ClaimSlot slot();

    /**
     * Returns the query definition associated with the slot.
     *
     * @return the erased query definition
     */
    @NotNull
    QueryDef<?, ?> definition();

    /**
     * Returns the stable structural key associated with the slot.
     *
     * @return the non-array slot key
     */
    @NotNull
    Object key();

    /**
     * Returns the entry's position in its root-to-leaf task chain.
     *
     * @return a position strictly greater than that of the preceding entry in the same chain
     */
    int position();

    /**
     * Returns or creates the bounded public frame description.
     *
     * @return the immutable public frame
     */
    @NotNull
    QueryFrame description();
}

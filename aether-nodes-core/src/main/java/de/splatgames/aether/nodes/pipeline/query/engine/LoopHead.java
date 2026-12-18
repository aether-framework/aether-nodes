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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Extends a cycle frame with the loop rebinding required when a fixpoint loop is merged.
 *
 * <p>Engines implement the interface on their private frame classes. A frame that also implements the provider-facing
 * query context exposes these methods only when provider code explicitly casts to this internal type; doing so is
 * unsupported.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FixpointLoop
 */
@ApiStatus.Internal
public interface LoopHead extends CycleFrame {

    /**
     * Publishes the root that absorbed a loop owned by the frame.
     *
     * @param root the unmerged lower root
     * @throws NullPointerException if {@code root} is {@code null}
     */
    void loop(@NotNull final FixpointLoop root);
}

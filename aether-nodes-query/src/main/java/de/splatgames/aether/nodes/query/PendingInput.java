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

package de.splatgames.aether.nodes.query;

import org.jetbrains.annotations.Nullable;

/**
 * Retains the last buffered operation for one input pair.
 *
 * <p>A {@code null} value represents removal. Present values carry the ordinal of their requested durability.
 *
 * @param value the final value, or {@code null} for removal
 * @param durability the final durability ordinal, or zero for removal
 * @author Erik Pförtner
 * @since 0.1.0
 */
record PendingInput(@Nullable Object value, int durability) {

    /**
     * Shared removal or reload marker.
     */
    static final PendingInput REMOVE = new PendingInput(null, 0);
}

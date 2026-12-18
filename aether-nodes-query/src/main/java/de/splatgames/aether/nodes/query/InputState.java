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
 * Stores one immutable input cell with the revision and durability that verification consumes.
 *
 * <p>A {@code null} value represents absence. Never-set cells use revision zero and low durability; a removal records
 * its applying revision so old absent dependencies observe the change.
 *
 * @param value the stored value, or {@code null} when absent
 * @param changedAt the revision in which the cell last changed
 * @param durability the {@link Durability#ordinal()} recorded with a present or loaded state
 * @param loaded whether a loader produced the value or memoized absence
 * @param failedLoad whether a loader most recently failed after the state was published
 * @author Erik Pförtner
 * @since 0.1.0
 */
record InputState(@Nullable Object value, long changedAt, int durability, boolean loaded, boolean failedLoad) {

    /**
     * Shared state for a pair that has never been written.
     */
    static final InputState NEVER_SET = new InputState(null, 0L, 0, false, false);
}

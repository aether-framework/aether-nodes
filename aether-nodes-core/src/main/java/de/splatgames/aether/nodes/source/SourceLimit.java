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

package de.splatgames.aether.nodes.source;

/**
 * Identifies a bounded dimension of a source-map lineage.
 *
 * <p>Each constant names the corresponding component of {@link SourceLimits}. The set and declaration order are closed
 * forever: no constant is ever added or reordered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceLimitException
 */
public enum SourceLimit {

    /**
     * The number of live source units.
     */
    UNITS,

    /**
     * The number of source ids ever allocated, including ids whose units were removed.
     */
    ALLOCATED_IDS,

    /**
     * The number of UTF-16 code units in one source unit.
     */
    UNIT_LENGTH,

    /**
     * The sum of UTF-16 lengths of all live source units.
     */
    TOTAL_LENGTH,

    /**
     * The number of included origins on a unit's parent chain, including the unit itself when included.
     */
    INCLUDE_DEPTH,

    /**
     * The number of consecutive expanded origins ending at a source unit.
     */
    EXPANSION_DEPTH
}

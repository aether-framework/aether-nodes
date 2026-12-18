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
 * Selects how much expansion lineage a preprocessing operation records.
 *
 * <p>The set and declaration order are closed forever: no constant is ever added or reordered.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceOrigin.Expanded
 */
public enum ProvenanceDetail {

    /**
     * Records one source unit for every expansion, including nested expansions.
     */
    FULL,

    /**
     * Records one source unit for each top-level invocation and folds nested expansions into it.
     */
    FLATTENED,

    /**
     * Records no expansion units and locates produced tokens at the call site.
     */
    NONE
}

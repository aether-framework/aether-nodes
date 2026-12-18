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

package de.splatgames.aether.nodes.wasm.binary;

/**
 * Selects the stable module-order slot of a custom WebAssembly section.
 *
 * <p>An {@code AFTER_*} slot exists even when the corresponding standard section is absent. Custom sections registered
 * at the same placement retain registration order. The enum is open to additional placements; exhaustive switches need
 * a default branch. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum CustomPlacement {
    /**
     * Directly after the eight-byte WebAssembly module header.
     */
    FIRST,
    /**
     * After the type-section slot.
     */
    AFTER_TYPE,
    /**
     * After the import-section slot.
     */
    AFTER_IMPORT,
    /**
     * After the function-section slot.
     */
    AFTER_FUNCTION,
    /**
     * After the table-section slot.
     */
    AFTER_TABLE,
    /**
     * After the memory-section slot.
     */
    AFTER_MEMORY,
    /**
     * After the tag-section slot.
     */
    AFTER_TAG,
    /**
     * After the global-section slot.
     */
    AFTER_GLOBAL,
    /**
     * After the export-section slot.
     */
    AFTER_EXPORT,
    /**
     * After the start-section slot.
     */
    AFTER_START,
    /**
     * After the element-section slot.
     */
    AFTER_ELEMENT,
    /**
     * After the data-count-section slot.
     */
    AFTER_DATA_COUNT,
    /**
     * After the code-section slot.
     */
    AFTER_CODE,
    /**
     * After the data section and every other standard section.
     */
    LAST
}

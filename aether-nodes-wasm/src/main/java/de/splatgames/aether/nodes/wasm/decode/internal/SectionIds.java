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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import org.jetbrains.annotations.NotNull;

/**
 * Centralizes standard section identifiers, grammar order and custom-section placement slots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SectionIds {

    /**
     * Custom section id.
     */
    static final int CUSTOM = 0;
    /**
     * Type section id.
     */
    static final int TYPE = 1;
    /**
     * Import section id.
     */
    static final int IMPORT = 2;
    /**
     * Function section id.
     */
    static final int FUNCTION = 3;
    /**
     * Table section id.
     */
    static final int TABLE = 4;
    /**
     * Memory section id.
     */
    static final int MEMORY = 5;
    /**
     * Global section id.
     */
    static final int GLOBAL = 6;
    /**
     * Export section id.
     */
    static final int EXPORT = 7;
    /**
     * Start section id.
     */
    static final int START = 8;
    /**
     * Element section id.
     */
    static final int ELEMENT = 9;
    /**
     * Code section id.
     */
    static final int CODE = 10;
    /**
     * Data section id.
     */
    static final int DATA = 11;
    /**
     * Data-count section id.
     */
    static final int DATA_COUNT = 12;
    /**
     * Tag section id.
     */
    static final int TAG = 13;

    /**
     * Prevents construction of the section table.
     */
    private SectionIds() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the strict grammar rank of a standard section.
     *
     * @param id the section id from one through thirteen
     * @return a rank from one through thirteen
     * @throws IllegalArgumentException if {@code id} is not standard
     */
    static int rank(final int id) {
        return switch (id) {
            case TYPE -> 1;
            case IMPORT -> 2;
            case FUNCTION -> 3;
            case TABLE -> 4;
            case MEMORY -> 5;
            case TAG -> 6;
            case GLOBAL -> 7;
            case EXPORT -> 8;
            case START -> 9;
            case ELEMENT -> 10;
            case DATA_COUNT -> 11;
            case CODE -> 12;
            case DATA -> 13;
            default -> throw new IllegalArgumentException("not a standard section id: " + id);
        };
    }

    /**
     * Returns the diagnostic name of a standard or custom section.
     *
     * @param id the section id from zero through thirteen
     * @return the lower-case section name without the word {@code section}
     * @throws IllegalArgumentException if {@code id} is outside the known range
     */
    @NotNull
    static String name(final int id) {
        return switch (id) {
            case CUSTOM -> "custom";
            case TYPE -> "type";
            case IMPORT -> "import";
            case FUNCTION -> "function";
            case TABLE -> "table";
            case MEMORY -> "memory";
            case TAG -> "tag";
            case GLOBAL -> "global";
            case EXPORT -> "export";
            case START -> "start";
            case ELEMENT -> "element";
            case DATA_COUNT -> "data count";
            case CODE -> "code";
            case DATA -> "data";
            default -> throw new IllegalArgumentException("unknown section id: " + id);
        };
    }

    /**
     * Maps the last preceding standard section to a custom-section placement slot.
     *
     * @param id the last standard section id, or zero when none precedes the custom section
     * @return the corresponding stable placement
     * @throws IllegalArgumentException if {@code id} is outside the supported set
     */
    @NotNull
    static CustomPlacement placementAfter(final int id) {
        return switch (id) {
            case CUSTOM -> CustomPlacement.FIRST;
            case TYPE -> CustomPlacement.AFTER_TYPE;
            case IMPORT -> CustomPlacement.AFTER_IMPORT;
            case FUNCTION -> CustomPlacement.AFTER_FUNCTION;
            case TABLE -> CustomPlacement.AFTER_TABLE;
            case MEMORY -> CustomPlacement.AFTER_MEMORY;
            case TAG -> CustomPlacement.AFTER_TAG;
            case GLOBAL -> CustomPlacement.AFTER_GLOBAL;
            case EXPORT -> CustomPlacement.AFTER_EXPORT;
            case START -> CustomPlacement.AFTER_START;
            case ELEMENT -> CustomPlacement.AFTER_ELEMENT;
            case DATA_COUNT -> CustomPlacement.AFTER_DATA_COUNT;
            case CODE -> CustomPlacement.AFTER_CODE;
            case DATA -> CustomPlacement.LAST;
            default -> throw new IllegalArgumentException("unknown preceding section id: " + id);
        };
    }
}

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

package de.splatgames.aether.nodes.kit.config.schema;

/**
 * Selects whether schema validation consumes only described entries or checks the complete configuration.
 *
 * <p>{@link #EXHAUSTIVE} reports every undescribed path and returns an empty remainder. {@link #PARTIAL} reports no
 * top-level unknown-key diagnostic and moves undescribed entries and table state into the validation remainder. Unknown
 * keys nested inside one table value are still reported because one value cannot be divided between results.
 *
 * <p>The constant set is frozen; callers may use an exhaustive switch without a {@code default} branch. Enum constants
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ValidationOptions
 */
public enum ValidationMode {
    /**
     * Checks the complete configuration and reports undescribed paths.
     */
    EXHAUSTIVE,
    /**
     * Checks described paths and preserves undescribed paths for another schema.
     */
    PARTIAL
}

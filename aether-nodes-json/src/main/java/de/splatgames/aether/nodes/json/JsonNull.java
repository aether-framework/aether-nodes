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

package de.splatgames.aether.nodes.json;

import org.jetbrains.annotations.NotNull;

/**
 * Represents the single JSON null value.
 *
 * <p>The singleton is immutable and thread-safe. Its inherited enum hash is identity-based; JSON containers substitute
 * a fixed deterministic constant when combining child hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonValue
 */
public enum JsonNull implements JsonValue {

    /**
     * The only JSON null value.
     */
    INSTANCE;

    /**
     * Returns the JSON null literal.
     *
     * @return {@code "null"}
     */
    @NotNull
    @Override
    public String toString() {
        return "null";
    }
}

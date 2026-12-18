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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Represents one immutable JSON value in a closed six-kind hierarchy.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=buildJson :
 * final JsonValue document = JsonObject.builder()
 *         .put("name", "Aether")
 *         .put("versions", JsonArray.ofInts(new int[] {1, 2}))
 *         .put("active", true)
 *         .build();
 * return document.toJson();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Kinds</h2>
 * An exhaustive switch handles {@link JsonObject}, {@link JsonArray}, {@link JsonString}, {@link JsonNumber},
 * {@link JsonBoolean}, and {@link JsonNull}; the permitted set is frozen.
 *
 * <h2>Equality</h2>
 * Strings compare their exact UTF-16 content. Numbers compare exact decimal value, so {@code 1}, {@code 1.0}, and
 * {@code 10e-1} are equal and negative zero equals zero. Arrays compare elements in order. Objects compare member names
 * and values independently of insertion order. Container and string/number hashes are deterministic across JVM runs;
 * the enum identity hashes of bare booleans and null are not, so container hashing substitutes fixed constants.
 *
 * <h2>Text form</h2>
 * {@link #toJson()} returns complete compact JSON in time linear in the model size, using an iterative walk.
 * Implementations' {@code toString()} returns the same text when it fits in 256 UTF-16 units and otherwise appends
 * three
 * ASCII dots to a surrogate-safe prefix. The bounded form visits at most the produced prefix.
 *
 * <h2>Thread safety</h2>
 * Every implementation is immutable and thread-safe and retains no mutable caller state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Json
 */
public sealed interface JsonValue permits JsonObject, JsonArray, JsonString, JsonNumber, JsonBoolean, JsonNull {

    /**
     * Serializes the complete value as compact JSON.
     *
     * @return the complete deterministic JSON text
     */
    @NotNull
    @Contract(pure = true)
    default String toJson() {
        return Json.write(this);
    }
}

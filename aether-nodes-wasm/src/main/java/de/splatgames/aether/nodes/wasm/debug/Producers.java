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

package de.splatgames.aether.nodes.wasm.debug;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Stores the ordered fields of a WebAssembly {@code producers} custom section.
 *
 * <p>Field names are retained exactly as decoded. The standard names are {@code language}, {@code processed-by} and
 * {@code sdk}, but unknown fields remain available because they do not invalidate the section. A field may have no
 * entries. Field iteration and entry iteration preserve their binary or construction order.
 *
 * <p>The map and every entry list are copied on construction and exposed as unmodifiable values. Instances and nested
 * entries are immutable and thread-safe. Equality follows {@link Map#equals(Object)} and therefore ignores field
 * iteration order while retaining list order within each field.
 *
 * @param fields fields in retained iteration order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.wasm.binary.DebugOptions#producers()
 */
public record Producers(@NotNull @Unmodifiable SequencedMap<String, @Unmodifiable List<Entry>> fields) {

    /**
     * Copies the complete ordered structure and rejects null keys, lists and entries.
     *
     * @throws NullPointerException if {@code fields}, a key, a list or an entry is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Producers {
        Objects.requireNonNull(fields, "fields");
        final LinkedHashMap<String, List<Entry>> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, List<Entry>> field : fields.entrySet()) {
            final String name = Objects.requireNonNull(field.getKey(), "field key");
            final List<Entry> entries = List.copyOf(Objects.requireNonNull(field.getValue(), "field entries"));
            copy.put(name, entries);
        }
        fields = Collections.unmodifiableSequencedMap(copy);
    }

    /**
     * Returns the entries of one field without exposing mutable state.
     *
     * @param field exact field name
     * @return the field entries in retained order, or an empty list when the field is absent
     * @throws NullPointerException if {@code field} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Entry> entries(@NotNull final String field) {
        Objects.requireNonNull(field, "field");
        return this.fields.getOrDefault(field, List.of());
    }

    /**
     * Returns a bounded structural summary without producer-controlled text.
     *
     * @return the field and entry counts
     */
    @NotNull
    @Override
    public String toString() {
        long entries = 0;
        for (final List<Entry> fieldEntries : this.fields.values()) {
            entries += fieldEntries.size();
        }
        return "Producers[fields=" + this.fields.size() + ", entries=" + entries + "]";
    }

    /**
     * Stores one producer name and version pair.
     *
     * @param name producer or tool name
     * @param version producer-defined version text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull String name, @NotNull String version) {

        /**
         * Requires both producer strings.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(version, "version");
        }
    }
}

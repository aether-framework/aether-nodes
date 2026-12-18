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

import de.splatgames.aether.nodes.kit.config.KeyNormalizer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Maps schema-normalized names to declarations while retaining deterministic first-declaration behavior.
 *
 * <p>Strict construction rejects normalized duplicates for tables statically reachable from a configuration schema.
 * Lenient construction supports tables reached only through user value types, where the first declaration wins for the
 * current validation run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaIndex {

    /**
     * Schema normalizer applied once to each configuration segment lookup.
     */
    @NotNull
    private final KeyNormalizer normalizer;

    /**
     * Declarations by normalized spelling.
     */
    @NotNull
    private final Map<String, TableSchema.Entry> declarations;

    /**
     * Stores one immutable declaration index.
     *
     * @param normalizer schema key normalizer
     * @param declarations normalized declaration map
     */
    private SchemaIndex(@NotNull final KeyNormalizer normalizer,
            @NotNull final Map<String, TableSchema.Entry> declarations
    ) {
        this.normalizer = normalizer;
        this.declarations = Map.copyOf(declarations);
    }

    /**
     * Builds an index and rejects normalized duplicates with a table-specific error.
     *
     * @param schema table schema
     * @param normalizer schema key normalizer
     * @param tablePath diagnostic table path text
     * @return a new immutable index
     * @throws IllegalArgumentException if two declared names normalize alike
     * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
     */
    @NotNull
    static SchemaIndex strict(@NotNull final TableSchema schema,
            @NotNull final KeyNormalizer normalizer,
            @NotNull final String tablePath
    ) {
        return build(schema, normalizer, tablePath, true);
    }

    /**
     * Builds an index where the first normalized declaration wins.
     *
     * @param schema table schema reached through user code
     * @param normalizer schema key normalizer
     * @return a new immutable index
     * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
     */
    @NotNull
    static SchemaIndex lenient(@NotNull final TableSchema schema,
            @NotNull final KeyNormalizer normalizer
    ) {
        return build(schema, normalizer, "the top level", false);
    }

    /**
     * Finds a declaration after applying the schema normalizer exactly once to a configuration segment.
     *
     * @param segment non-empty segment already normalized by the configuration
     * @return the matching declaration, or {@code null}
     * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
     */
    @Nullable
    TableSchema.Entry find(@NotNull final String segment) {
        return this.declarations.get(normalize(this.normalizer, segment));
    }

    /**
     * Constructs one strict or first-wins map in declaration order.
     *
     * @param schema source table schema
     * @param normalizer schema normalizer
     * @param tablePath diagnostic table path text
     * @param strict whether duplicates are rejected
     * @return a new immutable index
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if strict construction finds a normalized duplicate
     * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
     */
    @NotNull
    private static SchemaIndex build(@NotNull final TableSchema schema,
            @NotNull final KeyNormalizer normalizer,
            @NotNull final String tablePath,
            final boolean strict
    ) {
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(normalizer, "normalizer");
        Objects.requireNonNull(tablePath, "tablePath");
        final Map<String, TableSchema.Entry> declarations = new LinkedHashMap<>();
        for (final TableSchema.Entry entry : schema.entries()) {
            final String normalized = normalize(normalizer, entry.name());
            final TableSchema.Entry previous = declarations.putIfAbsent(normalized, entry);
            if (strict && previous != null) {
                throw new IllegalArgumentException(
                        "keys " + previous.name() + " and " + entry.name() + " of table " + tablePath
                                + " normalize to the same key");
            }
        }
        return new SchemaIndex(normalizer, declarations);
    }

    /**
     * Applies one normalizer call and enforces its non-null, non-empty result contract.
     *
     * @param normalizer schema normalizer
     * @param segment non-empty segment
     * @return the normalized segment
     * @throws IllegalStateException if the implementation violates its result contract
     */
    @NotNull
    private static String normalize(@NotNull final KeyNormalizer normalizer, @NotNull final String segment) {
        final String normalized = normalizer.normalize(segment);
        if (normalized == null) {
            throw new IllegalStateException("key normalizer returned null for segment \"" + segment + "\"");
        }
        if (normalized.isEmpty()) {
            throw new IllegalStateException("key normalizer returned an empty string for segment \"" + segment + "\"");
        }
        return normalized;
    }
}

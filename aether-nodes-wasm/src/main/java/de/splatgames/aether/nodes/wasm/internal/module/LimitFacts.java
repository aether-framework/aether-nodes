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

package de.splatgames.aether.nodes.wasm.internal.module;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Captures module-wide and per-item quantities checked against WebAssembly JavaScript API limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LimitFacts {

    /**
     * Encoded module size.
     */
    private final long moduleBytes;
    /**
     * Number of canonical types.
     */
    private final int types;
    /**
     * Number of canonical recursion groups.
     */
    private final int recGroups;
    /**
     * Type counts of individual recursion groups.
     */
    @NotNull
    private final List<Item> recGroupSizes;
    /**
     * Number of defined functions.
     */
    private final int definedFunctions;
    /**
     * Number of imports across kinds.
     */
    private final int imports;
    /**
     * Number of exports across kinds.
     */
    private final int exports;
    /**
     * Number of defined globals.
     */
    private final int definedGlobals;
    /**
     * Number of defined tags.
     */
    private final int definedTags;
    /**
     * Number of data segments.
     */
    private final int dataSegments;
    /**
     * Number of tables including imports.
     */
    private final int tables;
    /**
     * Unsigned minimum sizes of individual tables.
     */
    @NotNull
    private final List<Item> tableSizes;
    /**
     * Entry counts of individual table initializations.
     */
    @NotNull
    private final List<Item> tableInitEntries;
    /**
     * Number of memories including imports.
     */
    private final int memories;
    /**
     * Page limits of individual 32-bit memories.
     */
    @NotNull
    private final List<Item> memoryPages32;
    /**
     * Page limits of individual 64-bit memories.
     */
    @NotNull
    private final List<Item> memoryPages64;
    /**
     * Parameter counts of individual function types.
     */
    @NotNull
    private final List<Item> functionParams;
    /**
     * Result counts of individual function types.
     */
    @NotNull
    private final List<Item> functionResults;
    /**
     * Encoded sizes of individual function bodies.
     */
    @NotNull
    private final List<Item> bodySizes;
    /**
     * Parameter and local counts of individual functions.
     */
    @NotNull
    private final List<Item> functionLocals;
    /**
     * Field counts of individual structure types.
     */
    @NotNull
    private final List<Item> structFields;
    /**
     * Largest fixed-array operand counts of individual bodies or initializers.
     */
    @NotNull
    private final List<Item> arrayNewFixedOperands;

    /**
     * Copies one complete snapshot of limit facts.
     *
     * @param moduleBytes encoded module size
     * @param types canonical type count
     * @param recGroups canonical recursion-group count
     * @param recGroupSizes per-group type counts
     * @param definedFunctions defined-function count
     * @param imports import count
     * @param exports export count
     * @param definedGlobals defined-global count
     * @param definedTags defined-tag count
     * @param dataSegments data-segment count
     * @param tables table count including imports
     * @param tableSizes per-table unsigned minimum sizes
     * @param tableInitEntries per-segment table initialization entry counts
     * @param memories memory count including imports
     * @param memoryPages32 per-limit 32-bit memory page counts
     * @param memoryPages64 per-limit 64-bit memory page counts
     * @param functionParams per-type parameter counts
     * @param functionResults per-type result counts
     * @param bodySizes per-function encoded body sizes
     * @param functionLocals per-function parameter and local counts
     * @param structFields per-structure field counts
     * @param arrayNewFixedOperands per-owner largest fixed-array operand counts
     * @throws NullPointerException if a list or element is {@code null}
     */
    LimitFacts(final long moduleBytes,
            final int types,
            final int recGroups,
            @NotNull final List<Item> recGroupSizes,
            final int definedFunctions,
            final int imports,
            final int exports,
            final int definedGlobals,
            final int definedTags,
            final int dataSegments,
            final int tables,
            @NotNull final List<Item> tableSizes,
            @NotNull final List<Item> tableInitEntries,
            final int memories,
            @NotNull final List<Item> memoryPages32,
            @NotNull final List<Item> memoryPages64,
            @NotNull final List<Item> functionParams,
            @NotNull final List<Item> functionResults,
            @NotNull final List<Item> bodySizes,
            @NotNull final List<Item> functionLocals,
            @NotNull final List<Item> structFields,
            @NotNull final List<Item> arrayNewFixedOperands) {
        this.moduleBytes = moduleBytes;
        this.types = types;
        this.recGroups = recGroups;
        this.recGroupSizes = List.copyOf(recGroupSizes);
        this.definedFunctions = definedFunctions;
        this.imports = imports;
        this.exports = exports;
        this.definedGlobals = definedGlobals;
        this.definedTags = definedTags;
        this.dataSegments = dataSegments;
        this.tables = tables;
        this.tableSizes = List.copyOf(tableSizes);
        this.tableInitEntries = List.copyOf(tableInitEntries);
        this.memories = memories;
        this.memoryPages32 = List.copyOf(memoryPages32);
        this.memoryPages64 = List.copyOf(memoryPages64);
        this.functionParams = List.copyOf(functionParams);
        this.functionResults = List.copyOf(functionResults);
        this.bodySizes = List.copyOf(bodySizes);
        this.functionLocals = List.copyOf(functionLocals);
        this.structFields = List.copyOf(structFields);
        this.arrayNewFixedOperands = List.copyOf(arrayNewFixedOperands);
    }

    /**
     * Returns encoded module bytes.
     *
     * @return encoded module bytes
     */
    long moduleBytes() {
        return this.moduleBytes;
    }

    /**
     * Returns canonical type count.
     *
     * @return canonical type count
     */
    int types() {
        return this.types;
    }

    /**
     * Returns canonical recursion-group count.
     *
     * @return canonical recursion-group count
     */
    int recGroups() {
        return this.recGroups;
    }

    /**
     * Returns immutable per-group type counts.
     *
     * @return immutable per-group type counts
     */
    @NotNull
    @Unmodifiable
    List<Item> recGroupSizes() {
        return this.recGroupSizes;
    }

    /**
     * Returns defined-function count.
     *
     * @return defined-function count
     */
    int definedFunctions() {
        return this.definedFunctions;
    }

    /**
     * Returns import count.
     *
     * @return import count
     */
    int imports() {
        return this.imports;
    }

    /**
     * Returns export count.
     *
     * @return export count
     */
    int exports() {
        return this.exports;
    }

    /**
     * Returns defined-global count.
     *
     * @return defined-global count
     */
    int definedGlobals() {
        return this.definedGlobals;
    }

    /**
     * Returns defined-tag count.
     *
     * @return defined-tag count
     */
    int definedTags() {
        return this.definedTags;
    }

    /**
     * Returns data-segment count.
     *
     * @return data-segment count
     */
    int dataSegments() {
        return this.dataSegments;
    }

    /**
     * Returns table count including imports.
     *
     * @return table count including imports
     */
    int tables() {
        return this.tables;
    }

    /**
     * Returns immutable per-table minimum sizes.
     *
     * @return immutable per-table minimum sizes
     */
    @NotNull
    @Unmodifiable
    List<Item> tableSizes() {
        return this.tableSizes;
    }

    /**
     * Returns immutable per-segment table initialization counts.
     *
     * @return immutable per-segment table initialization counts
     */
    @NotNull
    @Unmodifiable
    List<Item> tableInitEntries() {
        return this.tableInitEntries;
    }

    /**
     * Returns memory count including imports.
     *
     * @return memory count including imports
     */
    int memories() {
        return this.memories;
    }

    /**
     * Returns immutable 32-bit memory page limits.
     *
     * @return immutable 32-bit memory page limits
     */
    @NotNull
    @Unmodifiable
    List<Item> memoryPages32() {
        return this.memoryPages32;
    }

    /**
     * Returns immutable 64-bit memory page limits.
     *
     * @return immutable 64-bit memory page limits
     */
    @NotNull
    @Unmodifiable
    List<Item> memoryPages64() {
        return this.memoryPages64;
    }

    /**
     * Returns immutable per-type parameter counts.
     *
     * @return immutable per-type parameter counts
     */
    @NotNull
    @Unmodifiable
    List<Item> functionParams() {
        return this.functionParams;
    }

    /**
     * Returns immutable per-type result counts.
     *
     * @return immutable per-type result counts
     */
    @NotNull
    @Unmodifiable
    List<Item> functionResults() {
        return this.functionResults;
    }

    /**
     * Returns immutable per-function body sizes.
     *
     * @return immutable per-function body sizes
     */
    @NotNull
    @Unmodifiable
    List<Item> bodySizes() {
        return this.bodySizes;
    }

    /**
     * Returns immutable per-function local counts.
     *
     * @return immutable per-function local counts
     */
    @NotNull
    @Unmodifiable
    List<Item> functionLocals() {
        return this.functionLocals;
    }

    /**
     * Returns immutable per-structure field counts.
     *
     * @return immutable per-structure field counts
     */
    @NotNull
    @Unmodifiable
    List<Item> structFields() {
        return this.structFields;
    }

    /**
     * Returns immutable per-owner fixed-array operand maxima.
     *
     * @return immutable per-owner fixed-array operand maxima
     */
    @NotNull
    @Unmodifiable
    List<Item> arrayNewFixedOperands() {
        return this.arrayNewFixedOperands;
    }

    /**
     * Associates one value with its diagnostic subject.
     *
     * @param subject subject appended to a limit diagnostic note
     * @param value signed value or raw unsigned bit pattern
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Item(@NotNull String subject, long value) {

        /**
         * Rejects an absent subject.
         *
         * @throws NullPointerException if {@code subject} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Item {
            Objects.requireNonNull(subject, "subject");
        }
    }
}

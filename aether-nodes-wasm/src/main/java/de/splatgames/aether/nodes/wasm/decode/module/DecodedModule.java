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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.decode.internal.ModuleEncoder;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import java.util.function.ToLongFunction;

/**
 * Represents a structurally decoded WebAssembly 3.0 module with module-absolute binary offsets.
 *
 * <p>The model preserves declarations that may later fail semantic validation, including out-of-range indices and
 * semantically invalid limits. Defined function, table, memory, tag and global lists exclude imports. Type groups are
 * available both in encoded group order and as a flattened type-index sequence. All returned collections are
 * unmodifiable and all returned byte arrays are fresh copies.
 *
 * <h2>Canonical encoding</h2>
 * {@link #encode()} writes standard sections in grammar order with minimal LEB128 integers and retains custom
 * sections in
 * their decoded standard-section slots. The operation walks the in-memory model in linear time, does not poll
 * cancellation and returns a fresh deterministic byte array.
 *
 * <h2>Equality and thread safety</h2>
 * Equality compares the explicit feature set and original input bytes. Instances are immutable and thread-safe,
 * including concurrent lazy expression iteration and encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmReader
 * @see de.splatgames.aether.nodes.wasm.validate.WasmValidator
 */
public final class DecodedModule {

    /**
     * Feature profile used while decoding.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Immutable decoder-owned original bytes.
     */
    private final byte @NotNull [] bytes;

    /**
     * Symbolic type-index ownership table.
     */
    @NotNull
    private final ToLongFunction<TypeHandle> typeIndex;

    /**
     * Sizes of the lookup caches behind the type ownership table.
     */
    @NotNull
    private final Supplier<int[]> typeCacheSizes;

    /**
     * Recursion groups in encoded order.
     */
    @NotNull
    private final List<DecodedRecGroup> recGroups;

    /**
     * Flattened types in index order.
     */
    @NotNull
    private final List<DecodedType> types;

    /**
     * Imports in binary order.
     */
    @NotNull
    private final List<DecodedImport> imports;

    /**
     * Import counts indexed by external-kind ordinal.
     */
    private final int @NotNull [] importCounts;

    /**
     * Defined functions.
     */
    @NotNull
    private final List<DecodedFunction> functions;

    /**
     * Defined tables.
     */
    @NotNull
    private final List<DecodedTable> tables;

    /**
     * Defined memories.
     */
    @NotNull
    private final List<DecodedMemory> memories;

    /**
     * Defined exception tags.
     */
    @NotNull
    private final List<DecodedTag> tags;

    /**
     * Defined globals.
     */
    @NotNull
    private final List<DecodedGlobal> globals;

    /**
     * Exports in binary order.
     */
    @NotNull
    private final List<DecodedExport> exports;

    /**
     * Optional raw start-function index.
     */
    private final long startFunction;

    /**
     * Element segments in binary order.
     */
    @NotNull
    private final List<DecodedElement> elements;

    /**
     * Data segments in binary order.
     */
    @NotNull
    private final List<DecodedData> data;

    /**
     * Optional raw data-count value.
     */
    private final long dataCount;

    /**
     * Standard section id-byte offsets indexed from one through thirteen.
     */
    private final int @NotNull [] sectionOffsets;

    /**
     * Custom sections in module order.
     */
    @NotNull
    private final List<DecodedCustomSection> customSections;

    /**
     * Optional interpreted first name section.
     */
    @Nullable
    private final NameSection names;

    /**
     * Optional interpreted first producers section.
     */
    @Nullable
    private final Producers producers;

    /**
     * Optional interpreted first source-mapping URL section.
     */
    @Nullable
    private final String sourceMappingUrl;

    /**
     * Optional interpreted first build-id bytes.
     */
    private final byte @Nullable [] buildId;

    /**
     * Cached equality hash over features and original bytes.
     */
    private final int hashCode;

    /**
     * Freezes all successful decoder state into one immutable module.
     *
     * @param features the selected feature profile
     * @param bytes the immutable copied original bytes
     * @param typeIndex the lookup of the module index of a symbolic type
     * @param typeCacheSizes the sizes of the caches behind that lookup
     * @param recGroups recursion groups in order
     * @param types flattened types in index order
     * @param imports imports in order
     * @param importCounts counts by external kind
     * @param functions defined functions
     * @param tables defined tables
     * @param memories defined memories
     * @param tags defined tags
     * @param globals defined globals
     * @param exports exports in order
     * @param startFunction the raw start index or {@code -1}
     * @param elements element segments
     * @param data data segments
     * @param dataCount the raw data count or {@code -1}
     * @param sectionOffsets standard section offsets
     * @param customSections custom sections in module order
     * @param names optional interpreted name section
     * @param producers optional interpreted producers section
     * @param sourceMappingUrl optional interpreted source-mapping URL
     * @param buildId optional interpreted build-id bytes
     * @throws NullPointerException if a required reference is {@code null}
     */
    @ApiStatus.Internal
    public DecodedModule(@NotNull final WasmFeatures features,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final ToLongFunction<TypeHandle> typeIndex,
            @NotNull final Supplier<int[]> typeCacheSizes,
            @NotNull final List<DecodedRecGroup> recGroups,
            @NotNull final List<DecodedType> types,
            @NotNull final List<DecodedImport> imports,
            @NotNull final int @NotNull [] importCounts,
            @NotNull final List<DecodedFunction> functions,
            @NotNull final List<DecodedTable> tables,
            @NotNull final List<DecodedMemory> memories,
            @NotNull final List<DecodedTag> tags,
            @NotNull final List<DecodedGlobal> globals,
            @NotNull final List<DecodedExport> exports,
            final long startFunction,
            @NotNull final List<DecodedElement> elements,
            @NotNull final List<DecodedData> data,
            final long dataCount,
            @NotNull final int @NotNull [] sectionOffsets,
            @NotNull final List<DecodedCustomSection> customSections,
            @Nullable final NameSection names,
            @Nullable final Producers producers,
            @Nullable final String sourceMappingUrl,
            @Nullable final byte @Nullable [] buildId) {
        this.features = Objects.requireNonNull(features, "features");
        this.bytes = Objects.requireNonNull(bytes, "bytes");
        this.typeIndex = Objects.requireNonNull(typeIndex, "typeIndex");
        this.typeCacheSizes = Objects.requireNonNull(typeCacheSizes, "typeCacheSizes");
        this.recGroups = List.copyOf(recGroups);
        this.types = List.copyOf(types);
        this.imports = List.copyOf(imports);
        this.importCounts = Objects.requireNonNull(importCounts, "importCounts").clone();
        this.functions = List.copyOf(functions);
        this.tables = List.copyOf(tables);
        this.memories = List.copyOf(memories);
        this.tags = List.copyOf(tags);
        this.globals = List.copyOf(globals);
        this.exports = List.copyOf(exports);
        this.startFunction = startFunction;
        this.elements = List.copyOf(elements);
        this.data = List.copyOf(data);
        this.dataCount = dataCount;
        this.sectionOffsets = Objects.requireNonNull(sectionOffsets, "sectionOffsets").clone();
        this.customSections = List.copyOf(customSections);
        this.names = names;
        this.producers = producers;
        this.sourceMappingUrl = sourceMappingUrl;
        this.buildId = buildId == null ? null : buildId.clone();
        this.hashCode = 31 * features.hashCode() + Arrays.hashCode(bytes);
    }

    /**
     * Returns the immutable feature profile used while decoding.
     *
     * @return the immutable feature profile used while decoding
     */
    @NotNull
    @Contract(pure = true)
    public WasmFeatures features() {
        return this.features;
    }

    /**
     * Returns the original input length in bytes.
     *
     * @return the original input length in bytes
     */
    @Range(from = 0, to = Integer.MAX_VALUE)
    @Contract(pure = true)
    public int size() {
        return this.bytes.length;
    }

    /**
     * Returns a fresh copy of the original decoded input.
     *
     * @return a fresh copy of the original decoded input
     */
    @Contract(value = "-> new", pure = true)
    public byte @NotNull [] bytes() {
        return this.bytes.clone();
    }

    /**
     * Returns unmodifiable recursion groups in encoded order.
     *
     * @return unmodifiable recursion groups in encoded order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedRecGroup> recGroups() {
        return this.recGroups;
    }

    /**
     * Returns unmodifiable flattened types in type-index order.
     *
     * @return unmodifiable flattened types in type-index order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedType> types() {
        return this.types;
    }

    /**
     * Maps a decoder-owned symbolic handle back to its unsigned type index.
     *
     * @param handle the candidate type handle
     * @return its raw unsigned index, including an undefined referenced index, or {@code -1} for a foreign handle
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    @Contract(pure = true)
    public long typeIndex(@NotNull final TypeHandle handle) {
        return this.typeIndex.applyAsLong(Objects.requireNonNull(handle, "handle"));
    }

    /**
     * Returns a snapshot of the decoder-owned type caches for package-local invariant checks.
     *
     * @return a fresh cache-size snapshot
     */
    int @NotNull [] typeTableCacheSizes() {
        return this.typeCacheSizes.get();
    }

    /**
     * Returns unmodifiable imports in binary order.
     *
     * @return unmodifiable imports in binary order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedImport> imports() {
        return this.imports;
    }

    /**
     * Returns the number of imports in one external index space.
     *
     * @param kind the external kind
     * @return the import count
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @Contract(pure = true)
    public int importCount(@NotNull final ExternKind kind) {
        return this.importCounts[Objects.requireNonNull(kind, "kind").ordinal()];
    }

    /**
     * Returns unmodifiable defined functions, excluding imports.
     *
     * @return unmodifiable defined functions, excluding imports
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedFunction> functions() {
        return this.functions;
    }

    /**
     * Returns unmodifiable defined tables, excluding imports.
     *
     * @return unmodifiable defined tables, excluding imports
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedTable> tables() {
        return this.tables;
    }

    /**
     * Returns unmodifiable defined memories, excluding imports.
     *
     * @return unmodifiable defined memories, excluding imports
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedMemory> memories() {
        return this.memories;
    }

    /**
     * Returns unmodifiable defined exception tags, excluding imports.
     *
     * @return unmodifiable defined exception tags, excluding imports
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedTag> tags() {
        return this.tags;
    }

    /**
     * Returns unmodifiable defined globals, excluding imports.
     *
     * @return unmodifiable defined globals, excluding imports
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedGlobal> globals() {
        return this.globals;
    }

    /**
     * Returns unmodifiable exports in binary order.
     *
     * @return unmodifiable exports in binary order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedExport> exports() {
        return this.exports;
    }

    /**
     * Returns the raw unsigned start-function index, or {@code -1} when the section is absent.
     *
     * @return the raw unsigned start-function index, or {@code -1} when the section is absent
     */
    @Contract(pure = true)
    public long startFunction() {
        return this.startFunction;
    }

    /**
     * Returns unmodifiable element segments in binary order.
     *
     * @return unmodifiable element segments in binary order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedElement> elements() {
        return this.elements;
    }

    /**
     * Returns unmodifiable data segments in binary order.
     *
     * @return unmodifiable data segments in binary order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedData> data() {
        return this.data;
    }

    /**
     * Returns the raw unsigned data-count value, or {@code -1} when the section is absent.
     *
     * @return the raw unsigned data-count value, or {@code -1} when the section is absent
     */
    @Contract(pure = true)
    public long dataCount() {
        return this.dataCount;
    }

    /**
     * Returns the id-byte offset of one standard section.
     *
     * @param sectionId the standard id from one through thirteen
     * @return the module-absolute offset, or {@code -1} when the section is absent
     * @throws IllegalArgumentException if {@code sectionId} is outside one through thirteen
     */
    @Contract(pure = true)
    public int sectionOffset(@Range(from = 1, to = 13) final int sectionId) {
        if (sectionId < 1 || sectionId > 13) {
            throw new IllegalArgumentException("section id must be between 1 and 13: " + sectionId);
        }
        return this.sectionOffsets[sectionId];
    }

    /**
     * Returns unmodifiable custom sections in original module order.
     *
     * @return unmodifiable custom sections in original module order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<DecodedCustomSection> customSections() {
        return this.customSections;
    }

    /**
     * Returns the interpreted first bounded valid {@code name} custom section.
     *
     * @return the immutable name model, or {@code null} when absent, oversized or malformed
     */
    @Nullable
    @Contract(pure = true)
    public NameSection names() {
        return this.names;
    }

    /**
     * Returns the interpreted first bounded valid {@code producers} custom section.
     *
     * @return immutable producer fields, or {@code null} when the first occurrence is absent, oversized or malformed
     */
    @Nullable
    @Contract(pure = true)
    public Producers producers() {
        return this.producers;
    }

    /**
     * Returns the interpreted first bounded valid {@code sourceMappingURL} custom section.
     *
     * @return exact URL text, including an empty string, or {@code null} when absent or undecodable
     */
    @Nullable
    @Contract(pure = true)
    public String sourceMappingUrl() {
        return this.sourceMappingUrl;
    }

    /**
     * Returns the interpreted first bounded valid {@code build_id} custom section.
     *
     * @return fresh identifier bytes, including an empty array, or {@code null} when absent or undecodable
     */
    @Contract(pure = true)
    public byte @Nullable [] buildId() {
        return this.buildId == null ? null : this.buildId.clone();
    }

    /**
     * Canonically re-encodes this decoded model.
     *
     * @return a fresh deterministic binary no longer than the original input
     */
    public byte @NotNull [] encode() {
        return new ModuleEncoder(this).encode();
    }

    /**
     * Compares the selected features and original input bytes.
     *
     * @param other the candidate value
     * @return {@code true} for another module decoded from equal bytes under equal features
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof DecodedModule module
                && this.features.equals(module.features)
                && Arrays.equals(this.bytes, module.bytes);
    }

    /**
     * Returns the cached deterministic feature-and-byte hash.
     *
     * @return the cached deterministic feature-and-byte hash
     */
    @Override
    public int hashCode() {
        return this.hashCode;
    }

    /**
     * Returns a bounded summary of declaration and segment counts.
     *
     * @return a bounded summary of declaration and segment counts
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedModule[size=" + this.bytes.length
                + ", types=" + this.types.size()
                + ", imports=" + this.imports.size()
                + ", functions=" + this.functions.size()
                + ", tables=" + this.tables.size()
                + ", memories=" + this.memories.size()
                + ", globals=" + this.globals.size()
                + ", elements=" + this.elements.size()
                + ", data=" + this.data.size() + ']';
    }

    /**
     * Returns the internally owned original bytes to the package-private encoder.
     *
     * @return immutable decoder-owned bytes
     */
    byte @NotNull [] sourceBytes() {
        return this.bytes;
    }
}

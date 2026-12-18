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

import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.internal.NameEncoder;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Describes optional debugging and provenance sections requested for a WebAssembly module.
 *
 * <h2>Name sections</h2>
 * {@link #withNames(boolean)} requests the standard module, function, local, type and tag name subsections. The builder
 * writes only names present in its model: a module name supplied through {@link #withModuleName(String)}, entity debug
 * names, named locals and names explicitly reserved for recursive types. It has no field names and therefore never
 * writes the field subsection. {@link #withExtendedNames(boolean)} independently requests table, memory and global
 * names. Empty entity names are omitted.
 *
 * <h2>Provenance</h2>
 * A source-mapping URL supplies the complete contents of the {@code sourceMappingURL} section. Producer entries are
 * grouped in the fixed field order {@code language}, {@code processed-by}, {@code sdk}; entries retain insertion order
 * within a field. A build id is explicit or content-derived. A content id is the first sixteen SHA-256 bytes of the
 * final module while its id bytes are zero. {@link #withAlwaysDataCount(boolean)} requires the
 * {@link WasmFeature#BULK_MEMORY} feature. Branch hints requested by instructions are independent of these options and
 * are written whenever {@link WasmFeature#BRANCH_HINTING} is enabled.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmDebugOptions :
 * final WasmModuleBuilder builder = WasmModuleBuilder.create();
 * builder.function("run", FuncType.empty(), code -> { });
 * builder.debug(DebugOptions.none()
 *         .withNames(true)
 *         .withModuleName("demo")
 *         .withProducer("language", "Tiny", "1.0")
 *         .withSourceMappingUrl("demo.wasm.map")
 *         .withBuildId(new BuildId.Content()));
 * final DecodedModule module = WasmReader.read(
 *         builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
 * final NameSection names = Objects.requireNonNull(module.names(), "names");
 * final Producers producers = Objects.requireNonNull(module.producers(), "producers");
 * final byte[] buildId = Objects.requireNonNull(module.buildId(), "buildId");
 * return names.moduleName() + " "
 *         + names.functionNames().find(0) + " "
 *         + module.sourceMappingUrl() + " "
 *         + producers.entries("language") + " "
 *         + buildId.length;
 * }
 * <!-- @formatter:on -->
 *
 * <p>Withers always return new values. Strings are strict Unicode scalar sequences and are encoded as UTF-8. Instances
 * are immutable and thread-safe. Equality and hashing include every option.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuildId
 * @see WasmModuleBuilder#debug(DebugOptions)
 */
public final class DebugOptions {

    /**
     * Shared all-disabled value.
     */
    @NotNull
    private static final DebugOptions NONE = new DebugOptions(
            false, false, null, null, List.of(), null, false);

    /**
     * Whether standard name subsections are requested.
     */
    private final boolean names;

    /**
     * Whether extended name subsections are requested.
     */
    private final boolean extendedNames;

    /**
     * Optional module name.
     */
    @Nullable
    private final String moduleName;

    /**
     * Optional source-map URL text.
     */
    @Nullable
    private final String sourceMappingUrl;

    /**
     * Producer entries in stable insertion order.
     */
    @NotNull
    private final List<ProducerEntry> producerEntries;

    /**
     * Optional explicit or content-derived build id.
     */
    @Nullable
    private final BuildId buildId;

    /**
     * Whether a data-count section is requested without code data-index uses.
     */
    private final boolean alwaysDataCount;

    /**
     * Creates an immutable option value from validated parts.
     *
     * @param names whether standard names are requested
     * @param extendedNames whether extended names are requested
     * @param moduleName optional module name
     * @param sourceMappingUrl optional source-map URL
     * @param producerEntries producer entries in stable order
     * @param buildId optional build-id policy
     * @param alwaysDataCount whether data count is always requested
     * @throws NullPointerException if {@code producerEntries} or an element is {@code null}
     */
    private DebugOptions(final boolean names,
            final boolean extendedNames,
            @Nullable final String moduleName,
            @Nullable final String sourceMappingUrl,
            @NotNull final List<ProducerEntry> producerEntries,
            @Nullable final BuildId buildId,
            final boolean alwaysDataCount) {
        this.names = names;
        this.extendedNames = extendedNames;
        this.moduleName = moduleName;
        this.sourceMappingUrl = sourceMappingUrl;
        this.producerEntries = List.copyOf(producerEntries);
        this.buildId = buildId;
        this.alwaysDataCount = alwaysDataCount;
    }

    /**
     * Returns the value with every optional output disabled or absent.
     *
     * @return the immutable all-disabled value
     */
    @NotNull
    @Contract(pure = true)
    public static DebugOptions none() {
        return NONE;
    }

    /**
     * Returns a value that requests or omits standard name subsections.
     *
     * @param spec whether module, function, local, type and tag names are requested
     * @return a new option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DebugOptions withNames(final boolean spec) {
        return new DebugOptions(spec, this.extendedNames, this.moduleName, this.sourceMappingUrl,
                this.producerEntries, this.buildId, this.alwaysDataCount);
    }

    /**
     * Returns a value that requests or omits extended standardized name subsections.
     *
     * @param extended whether table, memory and global names are requested
     * @return a new option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DebugOptions withExtendedNames(final boolean extended) {
        return new DebugOptions(this.names, extended, this.moduleName, this.sourceMappingUrl,
                this.producerEntries, this.buildId, this.alwaysDataCount);
    }

    /**
     * Returns a value carrying an optional module name.
     *
     * <p>An empty name is retained and written. It does not become a WAT identifier. The name is emitted only when
     * {@link #names()} is {@code true}.
     *
     * @param name module name, or {@code null} to remove it
     * @return a new option value
     * @throws IllegalArgumentException if {@code name} contains an unpaired surrogate
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DebugOptions withModuleName(@Nullable final String name) {
        if (name != null) {
            NameEncoder.encodedLength(name);
        }
        return new DebugOptions(this.names, this.extendedNames, name, this.sourceMappingUrl,
                this.producerEntries, this.buildId, this.alwaysDataCount);
    }

    /**
     * Returns a value carrying the supplied source-mapping URL.
     *
     * @param url URL text, or {@code null} to remove it
     * @return a new option value
     * @throws IllegalArgumentException if {@code url} contains an unpaired surrogate
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DebugOptions withSourceMappingUrl(@Nullable final String url) {
        if (url != null) {
            NameEncoder.encodedLength(url);
        }
        return new DebugOptions(this.names, this.extendedNames, this.moduleName, url,
                this.producerEntries, this.buildId, this.alwaysDataCount);
    }

    /**
     * Returns a value carrying one producer field/name/version entry.
     *
     * <p>Supplying an existing field/name pair replaces its version in place. Otherwise the entry appends within its
     * field's insertion order.
     *
     * @param field one of {@code language}, {@code processed-by} or {@code sdk}
     * @param name producer name
     * @param version producer version
     * @return a new option value
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code field} is unsupported or a string has an unpaired surrogate
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public DebugOptions withProducer(@NotNull final String field,
            @NotNull final String name,
            @NotNull final String version) {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(version, "version");
        if (!field.equals("language") && !field.equals("processed-by") && !field.equals("sdk")) {
            throw new IllegalArgumentException("unknown producer field: " + field);
        }
        NameEncoder.encodedLength(field);
        NameEncoder.encodedLength(name);
        NameEncoder.encodedLength(version);

        final List<ProducerEntry> entries = new ArrayList<>(this.producerEntries);
        boolean replaced = false;
        for (int index = 0; index < entries.size(); index++) {
            final ProducerEntry entry = entries.get(index);
            if (entry.field().equals(field) && entry.name().equals(name)) {
                entries.set(index, new ProducerEntry(field, name, version));
                replaced = true;
                break;
            }
        }
        if (!replaced) {
            entries.add(new ProducerEntry(field, name, version));
        }
        return new DebugOptions(this.names, this.extendedNames, this.moduleName, this.sourceMappingUrl,
                entries, this.buildId, this.alwaysDataCount);
    }

    /**
     * Returns a value carrying the supplied build-id policy.
     *
     * @param id build-id policy, or {@code null} to remove it
     * @return a new option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DebugOptions withBuildId(@Nullable final BuildId id) {
        return new DebugOptions(this.names, this.extendedNames, this.moduleName, this.sourceMappingUrl,
                this.producerEntries, id, this.alwaysDataCount);
    }

    /**
     * Returns a value that requests a data-count section even without code data-index uses.
     *
     * <p>The module builder accepts this value only when {@link WasmFeature#BULK_MEMORY} is enabled.
     *
     * @param always whether the data-count section is always requested
     * @return a new option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public DebugOptions withAlwaysDataCount(final boolean always) {
        return new DebugOptions(this.names, this.extendedNames, this.moduleName, this.sourceMappingUrl,
                this.producerEntries, this.buildId, always);
    }

    /**
     * Reports whether standard name subsections are requested.
     *
     * @return {@code true} for module, function, local, type and tag names
     */
    @Contract(pure = true)
    public boolean names() {
        return this.names;
    }

    /**
     * Reports whether extended standardized name subsections are requested.
     *
     * @return {@code true} for table, memory and global names
     */
    @Contract(pure = true)
    public boolean extendedNames() {
        return this.extendedNames;
    }

    /**
     * Returns the optional module name.
     *
     * @return configured module name, including an empty name, or {@code null} when none is configured
     */
    @Nullable
    @Contract(pure = true)
    public String moduleName() {
        return this.moduleName;
    }

    /**
     * Returns the optional source-mapping URL text.
     *
     * @return URL, including an empty URL, or {@code null} when no section is requested
     */
    @Nullable
    @Contract(pure = true)
    public String sourceMappingUrl() {
        return this.sourceMappingUrl;
    }

    /**
     * Returns producer entries grouped in standard field order.
     *
     * @return immutable producer fields and entries
     */
    @NotNull
    @Contract(pure = true)
    public Producers producers() {
        final SequencedMap<String, List<Producers.Entry>> fields = new LinkedHashMap<>();
        addProducerField(fields, "language");
        addProducerField(fields, "processed-by");
        addProducerField(fields, "sdk");
        return new Producers(Collections.unmodifiableSequencedMap(fields));
    }

    /**
     * Returns the optional build-id policy.
     *
     * @return policy, or {@code null} when no build-id section is requested
     */
    @Nullable
    @Contract(pure = true)
    public BuildId buildId() {
        return this.buildId;
    }

    /**
     * Reports whether a data-count section is requested unconditionally.
     *
     * @return {@code true} when the section is requested even without code data-index uses
     */
    @Contract(pure = true)
    public boolean alwaysDataCount() {
        return this.alwaysDataCount;
    }

    /**
     * Returns producer entries in their update order for binary encoding.
     *
     * @return unmodifiable producer-entry snapshot
     */
    @ApiStatus.Internal
    @NotNull
    @Contract(pure = true)
    @Unmodifiable
    public List<ProducerEntry> producerEntries() {
        return this.producerEntries;
    }

    /**
     * Adds one non-empty standard field to a grouped producer map.
     *
     * @param fields destination in fixed field order
     * @param field field to collect
     */
    private void addProducerField(@NotNull final SequencedMap<String, List<Producers.Entry>> fields,
            @NotNull final String field) {
        final List<Producers.Entry> entries = new ArrayList<>();
        for (final ProducerEntry entry : this.producerEntries) {
            if (entry.field().equals(field)) {
                entries.add(new Producers.Entry(entry.name(), entry.version()));
            }
        }
        if (!entries.isEmpty()) {
            fields.put(field, List.copyOf(entries));
        }
    }

    /**
     * Compares every requested section and behavior.
     *
     * @param other candidate value
     * @return {@code true} when every option is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final DebugOptions that)) {
            return false;
        }
        return this.names == that.names
                && this.extendedNames == that.extendedNames
                && this.alwaysDataCount == that.alwaysDataCount
                && Objects.equals(this.moduleName, that.moduleName)
                && Objects.equals(this.sourceMappingUrl, that.sourceMappingUrl)
                && this.producerEntries.equals(that.producerEntries)
                && Objects.equals(this.buildId, that.buildId);
    }

    /**
     * Hashes every option deterministically.
     *
     * @return value hash
     */
    @Override
    public int hashCode() {
        int result = Boolean.hashCode(this.names);
        result = 31 * result + Boolean.hashCode(this.extendedNames);
        result = 31 * result + Objects.hashCode(this.moduleName);
        result = 31 * result + Objects.hashCode(this.sourceMappingUrl);
        result = 31 * result + this.producerEntries.hashCode();
        result = 31 * result + (this.buildId == null ? 0 : 31 + this.buildId.hashCode());
        result = 31 * result + Boolean.hashCode(this.alwaysDataCount);
        return result;
    }

    /**
     * Returns a bounded summary without producer text or build-id bytes.
     *
     * @return all flags, bounded strings, producer count and build-id kind
     */
    @NotNull
    @Override
    public String toString() {
        final String buildKind;
        if (this.buildId == null) {
            buildKind = "null";
        } else if (this.buildId instanceof BuildId.Content) {
            buildKind = "content";
        } else {
            buildKind = "explicit";
        }
        return "DebugOptions[names=" + this.names
                + ", extendedNames=" + this.extendedNames
                + ", moduleName=" + bounded(this.moduleName)
                + ", sourceMappingUrl=" + bounded(this.sourceMappingUrl)
                + ", producers=" + this.producerEntries.size()
                + ", buildId=" + buildKind
                + ", alwaysDataCount=" + this.alwaysDataCount + "]";
    }

    /**
     * Truncates optional text to 64 UTF-16 units without splitting a surrogate pair.
     *
     * @param text optional text
     * @return {@code null}, whole text or bounded prefix and ellipsis
     */
    @NotNull
    private static String bounded(@Nullable final String text) {
        if (text == null) {
            return "null";
        }
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Stores one validated producers-section entry.
     *
     * @param field standard producers field
     * @param name producer name
     * @param version producer version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ProducerEntry(@NotNull String field, @NotNull String name, @NotNull String version) {

        /**
         * Requires every producer-entry string.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        ProducerEntry {
            Objects.requireNonNull(field, "field");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(version, "version");
        }
    }
}

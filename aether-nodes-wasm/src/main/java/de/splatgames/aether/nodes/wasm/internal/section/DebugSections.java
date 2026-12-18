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

package de.splatgames.aether.nodes.wasm.internal.section;

import de.splatgames.aether.nodes.wasm.binary.BuildId;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.NameEncoder;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import de.splatgames.aether.nodes.wasm.internal.module.HandleTable;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleEntries;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleSnapshot;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import org.jetbrains.annotations.NotNull;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.List;

/**
 * Builds deterministic custom-section models and payloads from finished module state.
 *
 * <p>The builder state stays responsible for lifecycle and ordering; this namespace contains only the binary layouts so
 * the assembly path remains readable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DebugSections {

    /**
     * Number of bytes in a content-derived build id.
     */
    private static final int CONTENT_ID_BYTES = 16;

    /**
     * Prevents construction of the static namespace.
     */
    private DebugSections() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds the name subsections selected by the supplied options.
     *
     * <p>Diagnostic declaration names are arbitrary Java strings. A name with malformed UTF-16 cannot become a
     * WebAssembly name, so the generated model omits it just as it omits an empty name while preserving the executable
     * module.
     *
     * @param options selected debug sections
     * @param snapshot final module declarations
     * @param types canonical type registry
     * @param handles final index resolver
     * @param bodies finished defined function bodies
     * @return immutable name-section model
     */
    @NotNull
    public static NameSection nameModel(@NotNull final DebugOptions options,
            @NotNull final ModuleSnapshot snapshot,
            @NotNull final TypeRegistry types,
            @NotNull final HandleTable handles,
            @NotNull final List<EncodedBody> bodies) {
        final NameSection.Builder result = NameSection.builder();
        if (options.names()) {
            final String moduleName = options.moduleName();
            if (moduleName != null) {
                result.moduleName(moduleName);
            }
            result.functionNames(functionNames(snapshot, handles));
            result.localNames(localNames(bodies));
            result.typeNames(validNames(types.typeNames()));
            result.tagNames(tagNames(snapshot, handles));
        }
        if (options.extendedNames()) {
            result.tableNames(tableNames(snapshot, handles));
            result.memoryNames(memoryNames(snapshot, handles));
            result.globalNames(globalNames(snapshot, handles));
        }
        return result.build();
    }

    /**
     * Encodes producer fields in standard field order.
     *
     * @param options selected producer entries
     * @return producers-section payload without the custom-section name
     */
    public static byte @NotNull [] producersPayload(@NotNull final DebugOptions options) {
        final Producers producers = options.producers();
        final ByteSink out = new ByteSink();
        out.u32(producers.fields().size());
        for (final var field : producers.fields().entrySet()) {
            out.name(field.getKey()).u32(field.getValue().size());
            for (final Producers.Entry entry : field.getValue()) {
                out.name(entry.name()).name(entry.version());
            }
        }
        return out.toByteArray();
    }

    /**
     * Encodes one source-mapping URL as a WebAssembly name.
     *
     * @param url strict Unicode URL text
     * @return source-mapping URL payload
     */
    public static byte @NotNull [] sourceMappingUrlPayload(@NotNull final String url) {
        return new ByteSink().name(url).toByteArray();
    }

    /**
     * Encodes an explicit id or the zero placeholder for a content-derived id.
     *
     * @param buildId selected build-id policy
     * @return build-id payload
     */
    public static byte @NotNull [] buildIdPayload(@NotNull final BuildId buildId) {
        final byte[] bytes;
        if (buildId instanceof final BuildId.Explicit explicit) {
            bytes = explicit.bytes();
        } else {
            bytes = new byte[CONTENT_ID_BYTES];
        }
        return new ByteSink().sizedBytes(bytes).toByteArray();
    }

    /**
     * Computes the first sixteen SHA-256 bytes of a complete module.
     *
     * @param module complete bytes containing a zeroed content-id field
     * @return fresh sixteen-byte identifier
     * @throws IllegalStateException if the Java runtime does not provide SHA-256
     */
    public static byte @NotNull [] contentId(@NotNull final byte @NotNull [] module) {
        try {
            return Arrays.copyOf(MessageDigest.getInstance("SHA-256").digest(module), CONTENT_ID_BYTES);
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    /**
     * Builds names for imported then defined functions.
     *
     * @param snapshot declarations
     * @param handles final indices
     * @return sorted function names
     */
    @NotNull
    private static NameMap functionNames(@NotNull final ModuleSnapshot snapshot,
            @NotNull final HandleTable handles) {
        final NameMap.Builder names = NameMap.builder();
        for (final ModuleEntries.Importable imported : snapshot.imports()) {
            if (imported instanceof final ModuleEntries.Function function) {
                add(names, handles.functionIndex(function.handle()), function.handle().debugName());
            }
        }
        for (final ModuleEntries.Function function : snapshot.functions()) {
            add(names, handles.functionIndex(function.handle()), function.handle().debugName());
        }
        return names.build();
    }

    /**
     * Builds named-local maps for defined functions.
     *
     * @param bodies bodies in increasing function-index order
     * @return sorted indirect local names
     */
    @NotNull
    private static IndirectNameMap localNames(@NotNull final List<EncodedBody> bodies) {
        final IndirectNameMap.Builder names = IndirectNameMap.builder();
        for (final EncodedBody body : bodies) {
            final NameMap localNames = validNames(body.localNames());
            if (!localNames.isEmpty()) {
                names.add(body.functionIndex(), localNames);
            }
        }
        return names.build();
    }

    /**
     * Builds names for imported then defined tables.
     *
     * @param snapshot declarations
     * @param handles final indices
     * @return sorted table names
     */
    @NotNull
    private static NameMap tableNames(@NotNull final ModuleSnapshot snapshot,
            @NotNull final HandleTable handles) {
        final NameMap.Builder names = NameMap.builder();
        for (final ModuleEntries.Importable imported : snapshot.imports()) {
            if (imported instanceof final ModuleEntries.Table table) {
                add(names, handles.tableIndex(table.handle()), table.handle().debugName());
            }
        }
        for (final ModuleEntries.Table table : snapshot.tables()) {
            add(names, handles.tableIndex(table.handle()), table.handle().debugName());
        }
        return names.build();
    }

    /**
     * Builds names for imported then defined memories.
     *
     * @param snapshot declarations
     * @param handles final indices
     * @return sorted memory names
     */
    @NotNull
    private static NameMap memoryNames(@NotNull final ModuleSnapshot snapshot,
            @NotNull final HandleTable handles) {
        final NameMap.Builder names = NameMap.builder();
        for (final ModuleEntries.Importable imported : snapshot.imports()) {
            if (imported instanceof final ModuleEntries.Memory memory) {
                add(names, handles.memoryIndex(memory.handle()), memory.handle().debugName());
            }
        }
        for (final ModuleEntries.Memory memory : snapshot.memories()) {
            add(names, handles.memoryIndex(memory.handle()), memory.handle().debugName());
        }
        return names.build();
    }

    /**
     * Builds names for imported then defined globals.
     *
     * @param snapshot declarations
     * @param handles final indices
     * @return sorted global names
     */
    @NotNull
    private static NameMap globalNames(@NotNull final ModuleSnapshot snapshot,
            @NotNull final HandleTable handles) {
        final NameMap.Builder names = NameMap.builder();
        for (final ModuleEntries.Importable imported : snapshot.imports()) {
            if (imported instanceof final ModuleEntries.Global global) {
                add(names, handles.globalIndex(global.handle()), global.handle().debugName());
            }
        }
        for (final ModuleEntries.Global global : snapshot.globals()) {
            add(names, handles.globalIndex(global.handle()), global.handle().debugName());
        }
        return names.build();
    }

    /**
     * Builds names for imported then defined tags.
     *
     * @param snapshot declarations
     * @param handles final indices
     * @return sorted tag names
     */
    @NotNull
    private static NameMap tagNames(@NotNull final ModuleSnapshot snapshot,
            @NotNull final HandleTable handles) {
        final NameMap.Builder names = NameMap.builder();
        for (final ModuleEntries.Importable imported : snapshot.imports()) {
            if (imported instanceof final ModuleEntries.Tag tag) {
                add(names, handles.tagIndex(tag.handle()), tag.handle().debugName());
            }
        }
        for (final ModuleEntries.Tag tag : snapshot.tags()) {
            add(names, handles.tagIndex(tag.handle()), tag.handle().debugName());
        }
        return names.build();
    }

    /**
     * Retains only names with scalar-value UTF-16 spelling.
     *
     * @param names ordered candidate names
     * @return a sorted map without malformed names
     */
    @NotNull
    private static NameMap validNames(@NotNull final NameMap names) {
        final NameMap.Builder result = NameMap.builder();
        for (int index = 0; index < names.size(); index++) {
            final String name = names.name(index);
            if (isWebAssemblyName(name)) {
                result.add(names.index(index), name);
            }
        }
        return result.build();
    }

    /**
     * Appends a non-empty scalar-value name to one sorted map.
     *
     * @param names destination builder
     * @param index unsigned entity index
     * @param name supplied debug name
     */
    private static void add(@NotNull final NameMap.Builder names, final int index, @NotNull final String name) {
        if (isWebAssemblyName(name)) {
            names.add(index, name);
        }
    }

    /**
     * Reports whether one non-empty debug name can be represented by a WebAssembly name.
     *
     * @param name candidate diagnostic name
     * @return {@code true} when the name is non-empty and contains only Unicode scalar values
     */
    private static boolean isWebAssemblyName(@NotNull final String name) {
        return !name.isEmpty() && NameEncoder.firstUnpairedSurrogate(name) < 0;
    }
}

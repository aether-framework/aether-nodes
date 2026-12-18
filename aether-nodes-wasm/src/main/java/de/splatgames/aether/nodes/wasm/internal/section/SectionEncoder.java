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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.body.ConstExpr;
import de.splatgames.aether.nodes.wasm.internal.module.IndexResolver;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleEntries;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleSnapshot;
import de.splatgames.aether.nodes.wasm.internal.module.TypeRegistry;
import de.splatgames.aether.nodes.wasm.type.AddressType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Encodes all non-code standard sections from one immutable declaration snapshot.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SectionEncoder {

    /**
     * Prevents construction of the stateless encoder.
     */
    private SectionEncoder() {
    }

    /**
     * Encodes non-empty standard sections in WebAssembly section order.
     *
     * @param snapshot immutable ordered declarations
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     * @return immutable encoded sections excluding code
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if a symbolic handle cannot be resolved
     */
    @NotNull
    @Unmodifiable
    public static List<EncodedSection> encode(@NotNull final ModuleSnapshot snapshot,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(types, "types");
        Objects.requireNonNull(resolver, "resolver");
        final List<EncodedSection> sections = new ArrayList<>();
        if (types.groupCount() != 0) {
            final ByteSink payload = new ByteSink();
            types.writeTypeSection(payload);
            sections.add(section(1, payload));
        }
        addImports(sections, snapshot.imports(), types, resolver);
        addFunctions(sections, snapshot.functions(), resolver);
        addTables(sections, snapshot.tables(), types, resolver);
        addMemories(sections, snapshot.memories());
        addTags(sections, snapshot.tags(), resolver);
        addGlobals(sections, snapshot.globals(), types, resolver);
        addExports(sections, snapshot.exports(), resolver);
        addStart(sections, snapshot.start(), resolver);
        addElements(sections, snapshot.elements(), types, resolver);
        if (snapshot.dataCount()) {
            final ByteSink payload = new ByteSink();
            payload.u32(snapshot.data().size());
            sections.add(section(12, payload));
        }
        addData(sections, snapshot.data(), resolver, types);
        return List.copyOf(sections);
    }

    /**
     * Encodes the import section when non-empty.
     *
     * @param sections encoded section destination
     * @param imports ordered imports
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void addImports(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Importable> imports,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        if (imports.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(imports.size());
        for (final ModuleEntries.Importable entry : imports) {
            final ModuleEntries.ImportName name = Objects.requireNonNull(entry.importName(), "importName");
            payload.name(name.module()).name(name.name()).u8(entry.kind().code());
            switch (entry) {
                case final ModuleEntries.Function function -> payload.u32(resolver.typeIndex(function.type()));
                case final ModuleEntries.Table table -> encodeTableType(payload, table.handle().type(), types);
                case final ModuleEntries.Memory memory -> encodeLimits(payload, memory.handle().type().limits());
                case final ModuleEntries.Global global -> encodeGlobalType(payload, global.handle().type(), types);
                case final ModuleEntries.Tag tag -> payload.u8(0).u32(resolver.typeIndex(tag.type()));
            }
        }
        sections.add(section(2, payload));
    }

    /**
     * Encodes the defined-function section when non-empty.
     *
     * @param sections encoded section destination
     * @param functions defined functions
     * @param resolver final symbolic index resolver
     */
    private static void addFunctions(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Function> functions,
            @NotNull final IndexResolver resolver) {
        if (functions.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(functions.size());
        for (final ModuleEntries.Function function : functions) {
            payload.u32(resolver.typeIndex(function.type()));
        }
        sections.add(section(3, payload));
    }

    /**
     * Encodes the defined-table section when non-empty.
     *
     * @param sections encoded section destination
     * @param tables defined tables
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void addTables(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Table> tables,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        if (tables.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(tables.size());
        for (final ModuleEntries.Table table : tables) {
            if (table.init() != null) {
                payload.u8(0x40).u8(0x00);
            }
            encodeTableType(payload, table.handle().type(), types);
            if (table.init() != null) {
                table.init().encode(payload, resolver, types);
            }
        }
        sections.add(section(4, payload));
    }

    /**
     * Encodes the defined-memory section when non-empty.
     *
     * @param sections encoded section destination
     * @param memories defined memories
     */
    private static void addMemories(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Memory> memories) {
        if (memories.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(memories.size());
        for (final ModuleEntries.Memory memory : memories) {
            encodeLimits(payload, memory.handle().type().limits());
        }
        sections.add(section(5, payload));
    }

    /**
     * Encodes the defined-tag section when non-empty.
     *
     * @param sections encoded section destination
     * @param tags defined tags
     * @param resolver final symbolic index resolver
     */
    private static void addTags(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Tag> tags,
            @NotNull final IndexResolver resolver) {
        if (tags.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(tags.size());
        for (final ModuleEntries.Tag tag : tags) {
            payload.u8(0).u32(resolver.typeIndex(tag.type()));
        }
        sections.add(section(13, payload));
    }

    /**
     * Encodes the defined-global section when non-empty.
     *
     * @param sections encoded section destination
     * @param globals defined globals
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void addGlobals(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Global> globals,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        if (globals.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(globals.size());
        for (final ModuleEntries.Global global : globals) {
            encodeGlobalType(payload, global.handle().type(), types);
            Objects.requireNonNull(global.init(), "global.init").encode(payload, resolver, types);
        }
        sections.add(section(6, payload));
    }

    /**
     * Encodes the export section when non-empty.
     *
     * @param sections encoded section destination
     * @param exports ordered exports
     * @param resolver final symbolic index resolver
     */
    private static void addExports(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Export> exports,
            @NotNull final IndexResolver resolver) {
        if (exports.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(exports.size());
        for (final ModuleEntries.Export export : exports) {
            payload.name(export.name()).u8(export.kind().code()).u32(exportIndex(export, resolver));
        }
        sections.add(section(7, payload));
    }

    /**
     * Encodes the optional start section.
     *
     * @param sections encoded section destination
     * @param start start function, or null
     * @param resolver final symbolic index resolver
     */
    private static void addStart(@NotNull final List<EncodedSection> sections,
            @Nullable final FuncHandle start,
            @NotNull final IndexResolver resolver) {
        if (start == null) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(resolver.functionIndex(start));
        sections.add(section(8, payload));
    }

    /**
     * Encodes the element section when non-empty.
     *
     * @param sections encoded section destination
     * @param elements ordered element segments
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void addElements(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Elem> elements,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        if (elements.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(elements.size());
        for (final ModuleEntries.Elem element : elements) {
            encodeElement(payload, element, types, resolver);
        }
        sections.add(section(9, payload));
    }

    /**
     * Encodes the data section when non-empty.
     *
     * @param sections encoded section destination
     * @param data ordered data segments
     * @param resolver final symbolic index resolver
     * @param types canonical type registry
     */
    private static void addData(@NotNull final List<EncodedSection> sections,
            @NotNull final List<ModuleEntries.Data> data,
            @NotNull final IndexResolver resolver,
            @NotNull final TypeRegistry types) {
        if (data.isEmpty()) {
            return;
        }
        final ByteSink payload = new ByteSink();
        payload.u32(data.size());
        for (final ModuleEntries.Data segment : data) {
            if (segment.memory() == null) {
                payload.u32(1);
            } else {
                final int memoryIndex = resolver.memoryIndex(segment.memory());
                if (memoryIndex == 0) {
                    payload.u32(0);
                } else {
                    payload.u32(2).u32(memoryIndex);
                }
                Objects.requireNonNull(segment.offset(), "data.offset").encode(payload, resolver, types);
            }
            payload.sizedBytes(segment.bytes());
        }
        sections.add(section(11, payload));
    }

    /**
     * Encodes one element segment in its selected representation.
     *
     * @param payload element-section payload
     * @param element element segment
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void encodeElement(@NotNull final ByteSink payload,
            @NotNull final ModuleEntries.Elem element,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        switch (element.mode()) {
            case ACTIVE -> encodeActiveElement(payload, element, types, resolver);
            case PASSIVE -> {
                payload.u32(5);
                types.encodeRefType(payload, element.type());
                encodeElementItems(payload, element, types, resolver);
            }
            case DECLARATIVE -> {
                if (element.functionForm()) {
                    payload.u32(3).u8(0);
                    encodeFunctionVector(payload, element.functions(), resolver);
                } else {
                    payload.u32(7);
                    types.encodeRefType(payload, element.type());
                    encodeExpressionVector(payload, element.items(), types, resolver);
                }
            }
        }
    }

    /**
     * Encodes one active function-form or expression-form element segment.
     *
     * @param payload element-section payload
     * @param element active element segment
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void encodeActiveElement(@NotNull final ByteSink payload,
            @NotNull final ModuleEntries.Elem element,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        final TableHandle table = Objects.requireNonNull(element.table(), "element.table");
        final ConstExpr offset = Objects.requireNonNull(element.offset(), "element.offset");
        final int tableIndex = resolver.tableIndex(table);
        if (element.functionForm()) {
            if (tableIndex == 0) {
                payload.u32(0);
                offset.encode(payload, resolver, types);
            } else {
                payload.u32(2).u32(tableIndex);
                offset.encode(payload, resolver, types);
                payload.u8(0);
            }
            encodeFunctionVector(payload, element.functions(), resolver);
            return;
        }
        payload.u32(6).u32(tableIndex);
        offset.encode(payload, resolver, types);
        types.encodeRefType(payload, element.type());
        encodeExpressionVector(payload, element.items(), types, resolver);
    }

    /**
     * Encodes either explicit expressions or synthetic function-reference expressions.
     *
     * @param payload element-section payload
     * @param element element segment
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void encodeElementItems(@NotNull final ByteSink payload,
            @NotNull final ModuleEntries.Elem element,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        if (element.functionForm()) {
            payload.u32(element.functions().size());
            for (final FuncHandle function : element.functions()) {
                payload.u8(0xD2).u32(resolver.functionIndex(function)).u8(0x0B);
            }
        } else {
            encodeExpressionVector(payload, element.items(), types, resolver);
        }
    }

    /**
     * Encodes a vector of function indices.
     *
     * @param payload section payload
     * @param functions ordered function handles
     * @param resolver final symbolic index resolver
     */
    private static void encodeFunctionVector(@NotNull final ByteSink payload,
            @NotNull final List<FuncHandle> functions,
            @NotNull final IndexResolver resolver) {
        payload.u32(functions.size());
        for (final FuncHandle function : functions) {
            payload.u32(resolver.functionIndex(function));
        }
    }

    /**
     * Encodes a vector of constant expressions.
     *
     * @param payload section payload
     * @param items ordered constant expressions
     * @param types canonical type registry
     * @param resolver final symbolic index resolver
     */
    private static void encodeExpressionVector(@NotNull final ByteSink payload,
            @NotNull final List<ConstExpr> items,
            @NotNull final TypeRegistry types,
            @NotNull final IndexResolver resolver) {
        payload.u32(items.size());
        for (final ConstExpr item : items) {
            item.encode(payload, resolver, types);
        }
    }

    /**
     * Encodes a table type.
     *
     * @param payload section payload
     * @param table table type
     * @param types canonical type registry
     */
    private static void encodeTableType(@NotNull final ByteSink payload,
            @NotNull final TableType table,
            @NotNull final TypeRegistry types) {
        types.encodeRefType(payload, table.element());
        encodeLimits(payload, table.limits());
    }

    /**
     * Encodes a global type.
     *
     * @param payload section payload
     * @param global global type
     * @param types canonical type registry
     */
    private static void encodeGlobalType(@NotNull final ByteSink payload,
            @NotNull final GlobalType global,
            @NotNull final TypeRegistry types) {
        types.encodeValType(payload, global.type());
        payload.u8(global.mutability() == Mutability.CONST ? 0 : 1);
    }

    /**
     * Encodes 32-bit or 64-bit limits with an optional maximum.
     *
     * @param payload section payload
     * @param limits validated limits
     */
    private static void encodeLimits(@NotNull final ByteSink payload, @NotNull final Limits limits) {
        int flags = limits.address() == AddressType.I64 ? 0x04 : 0x00;
        if (limits.max() != null) {
            flags |= 0x01;
        }
        payload.u8(flags).u64(limits.min());
        if (limits.max() != null) {
            payload.u64(limits.max());
        }
    }

    /**
     * Resolves an export according to its declared external kind.
     *
     * @param export export entry
     * @param resolver final symbolic index resolver
     * @return resolved external index
     */
    private static int exportIndex(@NotNull final ModuleEntries.Export export,
            @NotNull final IndexResolver resolver) {
        return switch (export.kind()) {
            case FUNCTION -> resolver.functionIndex((FuncHandle) export.handle());
            case TABLE -> resolver.tableIndex((TableHandle) export.handle());
            case MEMORY -> resolver.memoryIndex((MemoryHandle) export.handle());
            case GLOBAL -> resolver.globalIndex((GlobalHandle) export.handle());
            case TAG -> resolver.tagIndex((TagHandle) export.handle());
        };
    }

    /**
     * Takes ownership of one sink's exact payload bytes.
     *
     * @param id standard section identifier
     * @param payload finished payload sink
     * @return encoded section owning the payload bytes
     */
    @NotNull
    private static EncodedSection section(final int id, @NotNull final ByteSink payload) {
        return new EncodedSection(id, payload.toByteArray());
    }
}

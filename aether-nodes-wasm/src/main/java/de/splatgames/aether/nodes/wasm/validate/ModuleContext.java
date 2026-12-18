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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.wasm.decode.module.DecodedElement;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedFunction;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedGlobal;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedImport;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedMemory;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTable;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedTag;
import de.splatgames.aether.nodes.wasm.decode.module.ExternKind;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.BitSet;
import java.util.Objects;

/**
 * Holds the flat index spaces used while validating one decoded module.
 *
 * <p>Arrays include imports before definitions and are built once, so instruction validation never rescans sections.
 * Function and tag type indices are changed to {@code -1} when their declarations are invalid. The declared-function
 * bit set represents the WebAssembly {@code REFS} set and is populated before function bodies are checked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleContext {

    /**
     * Type index per function, imports first; {@code -1} denotes an invalid declaration.
     */
    private final long @NotNull [] functionTypes;

    /**
     * Imported and defined tables.
     */
    private final TableType @NotNull [] tables;

    /**
     * Imported and defined memories.
     */
    private final MemoryType @NotNull [] memories;

    /**
     * Imported and defined globals.
     */
    private final GlobalType @NotNull [] globals;

    /**
     * Number of leading globals that are imports.
     */
    private final int importedGlobals;

    /**
     * Type index per imported or defined tag; {@code -1} denotes an invalid declaration.
     */
    private final long @NotNull [] tagTypes;

    /**
     * Declared type of each element segment.
     */
    private final RefType @NotNull [] elementTypes;

    /**
     * Number of decoded data segments available to code.
     */
    private final int dataCount;

    /**
     * Function indices declared by non-body module constructs.
     */
    @NotNull
    private final BitSet declaredFunctions = new BitSet();

    /**
     * Builds all index spaces from immutable decoded declarations.
     *
     * @param module decoded module
     * @throws NullPointerException if {@code module} is {@code null}
     */
    ModuleContext(@NotNull final DecodedModule module) {
        Objects.requireNonNull(module, "module");
        this.functionTypes = new long[module.importCount(ExternKind.FUNC) + module.functions().size()];
        this.tables = new TableType[module.importCount(ExternKind.TABLE) + module.tables().size()];
        this.memories = new MemoryType[module.importCount(ExternKind.MEMORY) + module.memories().size()];
        this.globals = new GlobalType[module.importCount(ExternKind.GLOBAL) + module.globals().size()];
        this.importedGlobals = module.importCount(ExternKind.GLOBAL);
        this.tagTypes = new long[module.importCount(ExternKind.TAG) + module.tags().size()];
        this.elementTypes = new RefType[module.elements().size()];
        this.dataCount = module.data().size();
        Arrays.fill(this.functionTypes, -1);
        Arrays.fill(this.tagTypes, -1);
        int function = 0;
        int table = 0;
        int memory = 0;
        int global = 0;
        int tag = 0;
        for (final DecodedImport imported : module.imports()) {
            switch (imported.kind()) {
                case FUNC -> this.functionTypes[function++] = imported.typeIndex();
                case TABLE -> this.tables[table++] = Objects.requireNonNull(imported.table(), "imported table");
                case MEMORY -> this.memories[memory++] = Objects.requireNonNull(imported.memory(), "imported memory");
                case GLOBAL -> this.globals[global++] = Objects.requireNonNull(imported.global(), "imported global");
                case TAG -> this.tagTypes[tag++] = imported.typeIndex();
            }
        }
        for (final DecodedFunction defined : module.functions()) {
            this.functionTypes[function++] = defined.typeIndex();
        }
        for (final DecodedTable defined : module.tables()) {
            this.tables[table++] = defined.type();
        }
        for (final DecodedMemory defined : module.memories()) {
            this.memories[memory++] = defined.type();
        }
        for (final DecodedGlobal defined : module.globals()) {
            this.globals[global++] = defined.type();
        }
        for (final DecodedTag defined : module.tags()) {
            this.tagTypes[tag++] = defined.typeIndex();
        }
        int element = 0;
        for (final DecodedElement segment : module.elements()) {
            this.elementTypes[element++] = segment.type();
        }
    }

    /**
     * Returns the number of imported and defined functions.
     *
     * @return function index-space size
     */
    int functionCount() {
        return this.functionTypes.length;
    }

    /**
     * Returns a function's raw type index or {@code -1} for an invalid or unknown function.
     *
     * @param index raw unsigned function index
     * @return type index or {@code -1}
     */
    long functionType(final long index) {
        return index >= 0 && index < this.functionTypes.length ? this.functionTypes[(int) index] : -1;
    }

    /**
     * Marks one function declaration invalid after its descriptor check fails.
     *
     * @param index valid function index
     */
    void invalidateFunction(final int index) {
        this.functionTypes[index] = -1;
    }

    /**
     * Returns the number of imported and defined tables.
     *
     * @return table index-space size
     */
    int tableCount() {
        return this.tables.length;
    }

    /**
     * Returns one table type or {@code null} for an unknown index.
     *
     * @param index raw unsigned table index
     * @return table type or {@code null}
     */
    @Nullable
    TableType table(final long index) {
        return index >= 0 && index < this.tables.length ? this.tables[(int) index] : null;
    }

    /**
     * Returns the number of imported and defined memories.
     *
     * @return memory index-space size
     */
    int memoryCount() {
        return this.memories.length;
    }

    /**
     * Returns one memory type or {@code null} for an unknown index.
     *
     * @param index raw unsigned memory index
     * @return memory type or {@code null}
     */
    @Nullable
    MemoryType memory(final long index) {
        return index >= 0 && index < this.memories.length ? this.memories[(int) index] : null;
    }

    /**
     * Returns the number of imported and defined globals.
     *
     * @return global index-space size
     */
    int globalCount() {
        return this.globals.length;
    }

    /**
     * Returns one global type or {@code null} for an unknown index.
     *
     * @param index raw unsigned global index
     * @return global type or {@code null}
     */
    @Nullable
    GlobalType global(final long index) {
        return index >= 0 && index < this.globals.length ? this.globals[(int) index] : null;
    }

    /**
     * Returns the number of leading imported globals visible to early constant expressions.
     *
     * @return imported-global count
     */
    int importedGlobals() {
        return this.importedGlobals;
    }

    /**
     * Returns the number of imported and defined exception tags.
     *
     * @return tag index-space size
     */
    int tagCount() {
        return this.tagTypes.length;
    }

    /**
     * Returns a tag's raw type index or {@code -1} for an invalid or unknown tag.
     *
     * @param index raw unsigned tag index
     * @return type index or {@code -1}
     */
    long tagType(final long index) {
        return index >= 0 && index < this.tagTypes.length ? this.tagTypes[(int) index] : -1;
    }

    /**
     * Marks one tag declaration invalid after its descriptor check fails.
     *
     * @param index valid tag index
     */
    void invalidateTag(final int index) {
        this.tagTypes[index] = -1;
    }

    /**
     * Returns the number of element segments.
     *
     * @return element-segment count
     */
    int elementCount() {
        return this.elementTypes.length;
    }

    /**
     * Returns one element-segment type or {@code null} for an unknown index.
     *
     * @param index raw unsigned element index
     * @return element type or {@code null}
     */
    @Nullable
    RefType elementType(final long index) {
        return index >= 0 && index < this.elementTypes.length ? this.elementTypes[(int) index] : null;
    }

    /**
     * Returns the decoded data-segment count available to data-index instructions.
     *
     * @return data-segment count
     */
    int dataCount() {
        return this.dataCount;
    }

    /**
     * Adds one in-range function index to the module's declared-reference set.
     *
     * @param index valid function index
     */
    void declareFunction(final long index) {
        if (index >= 0 && index < this.functionTypes.length) {
            this.declaredFunctions.set((int) index);
        }
    }

    /**
     * Tests whether a function index belongs to the module's declared-reference set.
     *
     * @param index raw unsigned function index
     * @return whether a module-level construct declared the function
     */
    boolean isFunctionDeclared(final long index) {
        return index >= 0 && index < this.functionTypes.length && this.declaredFunctions.get((int) index);
    }
}

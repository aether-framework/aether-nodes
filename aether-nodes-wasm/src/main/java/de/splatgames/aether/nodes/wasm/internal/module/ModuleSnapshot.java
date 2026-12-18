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

import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides an immutable ordered declaration snapshot for section encoding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleSnapshot {

    /**
     * Imports in cross-kind declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Importable> imports;
    /**
     * Defined functions in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Function> functions;
    /**
     * Defined tables in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Table> tables;
    /**
     * Defined memories in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Memory> memories;
    /**
     * Defined tags in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Tag> tags;
    /**
     * Defined globals in definition order.
     */
    @NotNull
    private final List<ModuleEntries.Global> globals;
    /**
     * Exports in declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Export> exports;
    /**
     * Optional start function.
     */
    @Nullable
    private final FuncHandle start;
    /**
     * User elements followed by any automatic declarative segment.
     */
    @NotNull
    private final List<ModuleEntries.Elem> elements;
    /**
     * Whether to emit a data-count section.
     */
    private final boolean dataCount;
    /**
     * Data segments in declaration order.
     */
    @NotNull
    private final List<ModuleEntries.Data> data;
    /**
     * Custom sections in registration order.
     */
    @NotNull
    private final List<ModuleEntries.Custom> customs;

    /**
     * Copies all declaration lists into one stable snapshot.
     *
     * @param imports imports in declaration order
     * @param functions defined functions
     * @param tables defined tables
     * @param memories defined memories
     * @param tags defined tags
     * @param globals defined globals
     * @param exports exports in declaration order
     * @param start optional start function
     * @param elements ordered element segments
     * @param dataCount whether to emit a data count
     * @param data ordered data segments
     * @param customs custom sections in registration order
     * @throws NullPointerException if a list or list element is {@code null}
     */
    public ModuleSnapshot(@NotNull final List<ModuleEntries.Importable> imports,
            @NotNull final List<ModuleEntries.Function> functions,
            @NotNull final List<ModuleEntries.Table> tables,
            @NotNull final List<ModuleEntries.Memory> memories,
            @NotNull final List<ModuleEntries.Tag> tags,
            @NotNull final List<ModuleEntries.Global> globals,
            @NotNull final List<ModuleEntries.Export> exports,
            @Nullable final FuncHandle start,
            @NotNull final List<ModuleEntries.Elem> elements,
            final boolean dataCount,
            @NotNull final List<ModuleEntries.Data> data,
            @NotNull final List<ModuleEntries.Custom> customs) {
        this.imports = List.copyOf(imports);
        this.functions = List.copyOf(functions);
        this.tables = List.copyOf(tables);
        this.memories = List.copyOf(memories);
        this.tags = List.copyOf(tags);
        this.globals = List.copyOf(globals);
        this.exports = List.copyOf(exports);
        this.start = start;
        this.elements = List.copyOf(elements);
        this.dataCount = dataCount;
        this.data = List.copyOf(data);
        this.customs = List.copyOf(customs);
    }

    /**
     * Returns immutable imports in declaration order.
     *
     * @return immutable imports in declaration order
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Importable> imports() {
        return this.imports;
    }

    /**
     * Returns immutable defined functions.
     *
     * @return immutable defined functions
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Function> functions() {
        return this.functions;
    }

    /**
     * Returns immutable defined tables.
     *
     * @return immutable defined tables
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Table> tables() {
        return this.tables;
    }

    /**
     * Returns immutable defined memories.
     *
     * @return immutable defined memories
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Memory> memories() {
        return this.memories;
    }

    /**
     * Returns immutable defined tags.
     *
     * @return immutable defined tags
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Tag> tags() {
        return this.tags;
    }

    /**
     * Returns immutable defined globals.
     *
     * @return immutable defined globals
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Global> globals() {
        return this.globals;
    }

    /**
     * Returns immutable exports.
     *
     * @return immutable exports
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Export> exports() {
        return this.exports;
    }

    /**
     * Returns start function, or {@code null}.
     *
     * @return start function, or {@code null}
     */
    @Nullable
    public FuncHandle start() {
        return this.start;
    }

    /**
     * Returns immutable element segments.
     *
     * @return immutable element segments
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Elem> elements() {
        return this.elements;
    }

    /**
     * Returns whether a data-count section is required.
     *
     * @return whether a data-count section is required
     */
    public boolean dataCount() {
        return this.dataCount;
    }

    /**
     * Returns immutable data segments.
     *
     * @return immutable data segments
     */
    @NotNull
    @Unmodifiable
    public List<ModuleEntries.Data> data() {
        return this.data;
    }

    /**
     * Returns immutable custom sections.
     *
     * @return immutable custom sections
     */
    @NotNull
    @Unmodifiable
    List<ModuleEntries.Custom> customs() {
        return this.customs;
    }
}

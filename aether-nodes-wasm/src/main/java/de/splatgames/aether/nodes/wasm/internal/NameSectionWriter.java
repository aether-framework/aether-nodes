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

package de.splatgames.aether.nodes.wasm.internal;

import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Encodes the payload of a WebAssembly {@code name} custom section.
 *
 * <p>The custom-section id and the UTF-8 section name are not included. Present subsections are emitted once in numeric
 * order. Name maps retain their already-sorted index order. Encoding takes linear time in the number of names and their
 * UTF-8 bytes and does not poll cancellation because the complete immutable model is held by the caller. The facade is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see NameSection
 */
@ApiStatus.Internal
public final class NameSectionWriter {

    /**
     * Prevents construction of the static facade.
     */
    private NameSectionWriter() {
        throw new AssertionError("no instances");
    }

    /**
     * Encodes the payload without the custom-section header and section name.
     *
     * <p>An empty model yields an empty array. Empty module names remain present. Invalid Unicode is rejected before it
     * can be encoded.
     *
     * @param names immutable name-section model
     * @return a fresh payload array
     * @throws NullPointerException if {@code names} is {@code null}
     * @throws IllegalArgumentException if a retained name contains an unpaired surrogate
     * @throws IllegalStateException if the payload would exceed {@link ByteSink#MAX_SIZE}
     */
    public static byte @NotNull [] payload(@NotNull final NameSection names) {
        Objects.requireNonNull(names, "names");
        final ByteSink out = new ByteSink();
        final String moduleName = names.moduleName();
        if (moduleName != null) {
            final ByteSink content = new ByteSink();
            content.name(moduleName);
            appendSubsection(out, 0, content);
        }
        appendMap(out, 1, names.functionNames());
        appendIndirectMap(out, 2, names.localNames());
        appendIndirectMap(out, 3, names.labelNames());
        appendMap(out, 4, names.typeNames());
        appendMap(out, 5, names.tableNames());
        appendMap(out, 6, names.memoryNames());
        appendMap(out, 7, names.globalNames());
        appendMap(out, 8, names.elementNames());
        appendMap(out, 9, names.dataNames());
        appendIndirectMap(out, 10, names.fieldNames());
        appendMap(out, 11, names.tagNames());
        return out.toByteArray();
    }

    // The reader of this layout is NameSectionReader; a layout change is made in both.

    /**
     * Appends a non-empty direct name-map subsection.
     *
     * @param out complete name payload
     * @param id subsection id
     * @param names names in sorted index order
     */
    private static void appendMap(@NotNull final ByteSink out, final int id, @NotNull final NameMap names) {
        if (names.isEmpty()) {
            return;
        }
        final ByteSink content = new ByteSink();
        writeMap(content, names);
        appendSubsection(out, id, content);
    }

    /**
     * Appends a non-empty indirect name-map subsection.
     *
     * @param out complete name payload
     * @param id subsection id
     * @param names outer names in sorted index order
     */
    private static void appendIndirectMap(@NotNull final ByteSink out,
            final int id,
            @NotNull final IndirectNameMap names) {
        if (names.isEmpty()) {
            return;
        }
        final ByteSink content = new ByteSink();
        content.u32(names.size());
        for (int index = 0; index < names.size(); index++) {
            content.u32(names.index(index));
            writeMap(content, names.names(index));
        }
        appendSubsection(out, id, content);
    }

    /**
     * Writes one direct map without subsection framing.
     *
     * @param out subsection content sink
     * @param names names in sorted index order
     */
    private static void writeMap(@NotNull final ByteSink out, @NotNull final NameMap names) {
        out.u32(names.size());
        for (int index = 0; index < names.size(); index++) {
            out.u32(names.index(index));
            out.name(names.name(index));
        }
    }

    /**
     * Frames one fully encoded subsection.
     *
     * @param out complete name payload
     * @param id subsection id
     * @param content encoded subsection content
     */
    private static void appendSubsection(@NotNull final ByteSink out, final int id, @NotNull final ByteSink content) {
        out.u8(id).u32(content.size()).append(content);
    }
}

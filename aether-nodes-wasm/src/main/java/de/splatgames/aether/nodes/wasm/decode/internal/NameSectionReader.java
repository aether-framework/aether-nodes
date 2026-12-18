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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Parses the guarded first {@code name} custom-section payload into compact ordered maps.
 *
 * <p>All malformed content is converted to one {@code AN0758} warning through the owning module decoder. Cancellation
 * propagates unchanged. Unknown and parameter-name subsections participate in ordering and are skipped by size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NameSectionReader {

    // The writer of this layout is NameSectionWriter; a layout change is made in both.

    /**
     * Shared cancellation countdown and warning owner.
     */
    @NotNull
    private final ModuleDecoder decoder;

    /**
     * Creates a guarded parser sharing the module's cancellation state.
     *
     * @param decoder the owning module decoder
     * @throws NullPointerException if {@code decoder} is {@code null}
     */
    NameSectionReader(@NotNull final ModuleDecoder decoder) {
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    /**
     * Parses one already-bounded custom payload.
     *
     * @param bytes the immutable decoder-owned module bytes
     * @param start the inclusive first payload byte after the custom name
     * @param end the exclusive custom-section end
     * @param sectionOffset the custom section-id byte offset
     * @return the immutable name model, or {@code null} after an {@code AN0758} warning
     */
    @Nullable
    NameSection read(@NotNull final byte @NotNull [] bytes, final int start, final int end, final int sectionOffset) {
        try {
            return parse(bytes, start, end, sectionOffset);
        } catch (final DecodeFailure failure) {
            final WasmProblem problem = failure.problem();
            this.decoder.nameWarning(problem.offset(), detail(problem));
            return null;
        }
    }

    /**
     * Parses all strictly increasing subsections.
     *
     * @param bytes the immutable module bytes
     * @param start the inclusive payload start
     * @param end the exclusive payload end
     * @param sectionOffset the custom section-id byte offset
     * @return a new immutable name model
     * @throws DecodeFailure if subsection grammar, ordering or UTF-8 is malformed
     */
    @NotNull
    private NameSection parse(@NotNull final byte @NotNull [] bytes,
            final int start,
            final int end,
            final int sectionOffset) {
        final ByteReader reader = new ByteReader(bytes, start, end, "name section", sectionOffset, false, true);
        final NameSection.Builder section = NameSection.builder();
        int previous = -1;
        while (!reader.atEnd()) {
            final int subsectionOffset = reader.position();
            final int id = reader.u8();
            if (id <= previous) {
                throw malformed(
                        subsectionOffset,
                        "name subsections out of order: " + id + " after " + previous);
            }
            previous = id;
            final long encodedSize = reader.u32();
            if (encodedSize > reader.remaining()) {
                throw malformed(
                        subsectionOffset,
                        "name subsection " + id + " declares " + encodedSize
                                + " bytes but only " + reader.remaining() + " remain");
            }
            final int subsectionEnd = reader.position() + (int) encodedSize;
            final ByteReader subsection = new ByteReader(
                    bytes,
                    reader.position(),
                    subsectionEnd,
                    "name subsection " + id,
                    subsectionOffset,
                    false,
                    true);
            parseSubsection(section, id, subsection);
            if (!subsection.atEnd()) {
                throw malformed(subsection.position(), "trailing data at the end of name subsection " + id);
            }
            reader.skip((int) encodedSize);
        }
        return section.build();
    }

    /**
     * Parses or intentionally skips one bounded subsection.
     *
     * @param section the destination section builder
     * @param id the unsigned subsection id
     * @param reader the subsection-bounded reader
     * @throws DecodeFailure if known subsection contents are malformed
     */
    private void parseSubsection(@NotNull final NameSection.Builder section, final int id,
                                 @NotNull final ByteReader reader) {
        switch (id) {
            case 0 -> section.moduleName(reader.name());
            case 1 -> section.functionNames(nameMap(reader));
            case 2 -> section.localNames(indirectMap(reader));
            case 3 -> section.labelNames(indirectMap(reader));
            case 4 -> section.typeNames(nameMap(reader));
            case 5 -> section.tableNames(nameMap(reader));
            case 6 -> section.memoryNames(nameMap(reader));
            case 7 -> section.globalNames(nameMap(reader));
            case 8 -> section.elementNames(nameMap(reader));
            case 9 -> section.dataNames(nameMap(reader));
            case 10 -> section.fieldNames(indirectMap(reader));
            case 11 -> section.tagNames(nameMap(reader));
            default -> reader.skip(reader.remaining());
        }
    }

    /**
     * Parses one strictly increasing direct name map.
     *
     * @param reader the map-bounded reader
     * @return a new immutable map
     * @throws DecodeFailure if an index, name or ordering rule is malformed
     */
    @NotNull
    private NameMap nameMap(@NotNull final ByteReader reader) {
        final int count = reader.count();
        final NameMap.Builder result = NameMap.builder();
        long previous = -1;
        for (int position = 0; position < count; position++) {
            final int offset = reader.position();
            final long index = reader.u32();
            if (index <= previous) {
                throw malformed(offset, "names out of order: index " + index + " after " + previous);
            }
            result.add(index, reader.name());
            previous = index;
            this.decoder.tick();
        }
        return result.build();
    }

    /**
     * Parses one strictly increasing indirect name map.
     *
     * @param reader the map-bounded reader
     * @return a new immutable indirect map
     * @throws DecodeFailure if an outer index, nested map or ordering rule is malformed
     */
    @NotNull
    private IndirectNameMap indirectMap(@NotNull final ByteReader reader) {
        final int count = reader.count();
        final IndirectNameMap.Builder result = IndirectNameMap.builder();
        long previous = -1;
        for (int position = 0; position < count; position++) {
            final int offset = reader.position();
            final long index = reader.u32();
            if (index <= previous) {
                throw malformed(offset, "names out of order: index " + index + " after " + previous);
            }
            result.add(index, nameMap(reader));
            previous = index;
            this.decoder.tick();
        }
        return result.build();
    }

    /**
     * Extracts the low-level detail argument without repeating an enclosing diagnostic template.
     *
     * @param problem the captured low-level problem
     * @return the detail value when present, otherwise the complete rendered message
     */
    @NotNull
    private static String detail(@NotNull final WasmProblem problem) {
        for (final Arg argument : problem.arguments()) {
            if (argument.name().equals("detail")) {
                return argument.value();
            }
        }
        return problem.message();
    }

    /**
     * Creates one input-derived failure for conversion to an ignored-name warning.
     *
     * @param offset the failing byte offset
     * @param detail the bounded detail
     * @return the stackless failure to throw
     */
    @NotNull
    private static DecodeFailure malformed(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                offset,
                List.of(Arg.text("detail", detail))));
    }
}

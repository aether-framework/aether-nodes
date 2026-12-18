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
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.Leb128;
import de.splatgames.aether.nodes.wasm.internal.NameEncoder;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleEntries;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Stitches standard sections, custom placements and encoded bodies into one exact-size module array.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ModuleWriter {

    /**
     * WebAssembly version-one binary header.
     */
    private static final byte @NotNull [] HEADER = {0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00};

    /**
     * Prevents construction of the stateless writer.
     */
    private ModuleWriter() {
    }

    /**
     * Writes one module and computes function-body layout metadata.
     *
     * @param sections non-code standard sections
     * @param bodies encoded function bodies in definition order
     * @param customs custom sections in registration order
     * @return owned module bytes and layout metadata
     * @throws NullPointerException if a list or element is {@code null}
     * @throws WasmBuildException if the complete module exceeds the supported array size
     */
    @NotNull
    public static Layout write(@NotNull final List<EncodedSection> sections,
            @NotNull final List<EncodedBody> bodies,
            @NotNull final List<ModuleEntries.Custom> customs) {
        final List<EncodedSection> sectionCopy = List.copyOf(sections);
        final List<EncodedBody> bodyCopy = List.copyOf(bodies);
        final List<ModuleEntries.Custom> customCopy = List.copyOf(customs);
        final List<Part> parts = plan(sectionCopy, bodyCopy, customCopy);
        final List<Long> sizes = parts.stream().map(Part::encodedSize).toList();
        final int moduleSize = checkedModuleSize(sizes);
        final byte[] module = new byte[moduleSize];
        final Cursor cursor = new Cursor(module);
        cursor.bytes(HEADER);
        int codeSectionPayloadStart = 0;
        final List<FunctionLayout> functions = new ArrayList<>(bodyCopy.size());
        for (final Part part : parts) {
            switch (part) {
                case final StandardPart standard -> writeStandard(cursor, standard.section());
                case final CustomPart custom -> writeCustom(cursor, custom);
                case final CodePart code -> {
                    cursor.u8(10).u32(code.payloadSize());
                    codeSectionPayloadStart = cursor.position();
                    cursor.u32(code.bodies().size());
                    for (final EncodedBody body : code.bodies()) {
                        cursor.u32(body.size());
                        final int bodyStart = cursor.position();
                        cursor.bytes(body.bytes());
                        functions.add(new FunctionLayout(
                                body.functionIndex(), body.debugName(), bodyStart, cursor.position(), body.marks()));
                    }
                }
            }
        }
        return new Layout(module, codeSectionPayloadStart, functions);
    }

    /**
     * Checks a synthetic list of complete encoded part sizes without allocating a module.
     *
     * @param encodedPartSizes section sizes including ids and size prefixes
     * @return header plus all part sizes as an exact array length
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if a size is negative
     * @throws WasmBuildException if the total exceeds {@link ByteSink#MAX_SIZE}
     */
    static int checkedModuleSize(@NotNull final List<Long> encodedPartSizes) {
        Objects.requireNonNull(encodedPartSizes, "encodedPartSizes");
        long size = HEADER.length;
        for (final Long boxedPartSize : encodedPartSizes) {
            final long partSize = Objects.requireNonNull(boxedPartSize, "encodedPartSizes element");
            if (partSize < 0) {
                throw new IllegalArgumentException("encoded part size must be non-negative, but was " + partSize);
            }
            size += partSize;
            if (size > ByteSink.MAX_SIZE) {
                throw WasmBuildException.of(
                        "the module would be " + size + " bytes; at most " + ByteSink.MAX_SIZE
                                + " bytes can be encoded");
            }
        }
        return (int) size;
    }

    /**
     * Builds the exact standard, custom and code section order.
     *
     * @param sections non-code standard sections
     * @param bodies encoded function bodies in definition order
     * @param customs custom sections in registration order
     * @return immutable ordered module parts
     * @throws IllegalArgumentException if the code section is supplied directly, a section id is duplicated or an id
     *         is outside the supported range
     */
    @NotNull
    private static List<Part> plan(@NotNull final List<EncodedSection> sections,
            @NotNull final List<EncodedBody> bodies,
            @NotNull final List<ModuleEntries.Custom> customs) {
        final EncodedSection[] byId = new EncodedSection[14];
        for (final EncodedSection section : sections) {
            if (section.id() == 10) {
                throw new IllegalArgumentException("the code section is supplied through encoded bodies");
            }
            if (byId[section.id()] != null) {
                throw new IllegalArgumentException("duplicate standard section id " + section.id());
            }
            byId[section.id()] = section;
        }
        final List<Part> parts = new ArrayList<>();
        addCustoms(parts, customs, CustomPlacement.FIRST);
        addStandard(parts, byId, 1);
        addCustoms(parts, customs, CustomPlacement.AFTER_TYPE);
        addStandard(parts, byId, 2);
        addCustoms(parts, customs, CustomPlacement.AFTER_IMPORT);
        addStandard(parts, byId, 3);
        addCustoms(parts, customs, CustomPlacement.AFTER_FUNCTION);
        addStandard(parts, byId, 4);
        addCustoms(parts, customs, CustomPlacement.AFTER_TABLE);
        addStandard(parts, byId, 5);
        addCustoms(parts, customs, CustomPlacement.AFTER_MEMORY);
        addStandard(parts, byId, 13);
        addCustoms(parts, customs, CustomPlacement.AFTER_TAG);
        addStandard(parts, byId, 6);
        addCustoms(parts, customs, CustomPlacement.AFTER_GLOBAL);
        addStandard(parts, byId, 7);
        addCustoms(parts, customs, CustomPlacement.AFTER_EXPORT);
        addStandard(parts, byId, 8);
        addCustoms(parts, customs, CustomPlacement.AFTER_START);
        addStandard(parts, byId, 9);
        addCustoms(parts, customs, CustomPlacement.AFTER_ELEMENT);
        addStandard(parts, byId, 12);
        addCustoms(parts, customs, CustomPlacement.AFTER_DATA_COUNT);
        if (!bodies.isEmpty()) {
            parts.add(new CodePart(bodies));
        }
        addCustoms(parts, customs, CustomPlacement.AFTER_CODE);
        addStandard(parts, byId, 11);
        addCustoms(parts, customs, CustomPlacement.LAST);
        return List.copyOf(parts);
    }

    /**
     * Adds one standard section when present.
     *
     * @param parts destination module parts
     * @param sections standard sections indexed by section id
     * @param id section id to add
     */
    private static void addStandard(@NotNull final List<Part> parts,
            @NotNull final EncodedSection @NotNull [] sections,
            final int id) {
        if (sections[id] != null) {
            parts.add(new StandardPart(sections[id]));
        }
    }

    /**
     * Adds matching custom sections in registration order.
     *
     * @param parts destination module parts
     * @param customs custom sections in registration order
     * @param placement placement to select
     */
    private static void addCustoms(@NotNull final List<Part> parts,
            @NotNull final List<ModuleEntries.Custom> customs,
            @NotNull final CustomPlacement placement) {
        for (final ModuleEntries.Custom custom : customs) {
            if (custom.placement() == placement) {
                parts.add(new CustomPart(custom));
            }
        }
    }

    /**
     * Writes one standard section.
     *
     * @param cursor exact-array cursor
     * @param section encoded standard section
     */
    private static void writeStandard(@NotNull final Cursor cursor, @NotNull final EncodedSection section) {
        cursor.u8(section.id()).u32(section.payload().length).bytes(section.payload());
    }

    /**
     * Writes one custom section.
     *
     * @param cursor exact-array cursor
     * @param part prepared custom section
     */
    private static void writeCustom(@NotNull final Cursor cursor, @NotNull final CustomPart part) {
        cursor.u8(0).u32(part.contentSize()).u32(part.nameBytes().length)
                .bytes(part.nameBytes()).bytes(part.custom().payload());
    }

    /**
     * Represents one planned encoded module part.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Part permits StandardPart, CustomPart, CodePart {

        /**
         * Returns complete bytes including id and payload-size prefix.
         *
         * @return encoded part size
         */
        long encodedSize();
    }

    /**
     * Plans one already encoded standard section.
     *
     * @param section standard section
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record StandardPart(@NotNull EncodedSection section) implements Part {

        /**
         * Requires the encoded standard section.
         *
         * @throws NullPointerException if {@code section} is {@code null}
         */
        private StandardPart {
            Objects.requireNonNull(section, "section");
        }

        /**
         * Returns the complete encoded section size.
         *
         * @return complete encoded section size
         */
        @Override
        public long encodedSize() {
            return 1L + Leb128.unsignedLength(this.section.payload().length) + this.section.payload().length;
        }
    }

    /**
     * Plans one custom section with its encoded strict UTF-8 name.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CustomPart implements Part {

        /**
         * Custom declaration.
         */
        @NotNull
        private final ModuleEntries.Custom custom;
        /**
         * Encoded strict UTF-8 name bytes.
         */
        private final byte @NotNull [] nameBytes;
        /**
         * Payload size including the encoded name.
         */
        private final long contentSize;

        /**
         * Prepares one custom section.
         *
         * @param custom custom declaration
         * @throws NullPointerException if {@code custom} is {@code null}
         */
        private CustomPart(@NotNull final ModuleEntries.Custom custom) {
            this.custom = Objects.requireNonNull(custom, "custom");
            this.nameBytes = NameEncoder.encode(custom.name());
            this.contentSize = (long) Leb128.unsignedLength(this.nameBytes.length)
                    + this.nameBytes.length + custom.payload().length;
        }

        /**
         * Returns the custom declaration.
         *
         * @return custom declaration
         */
        @NotNull
        ModuleEntries.Custom custom() {
            return this.custom;
        }

        /**
         * Returns the encoded custom-section name bytes.
         *
         * @return encoded name bytes
         */
        byte @NotNull [] nameBytes() {
            return this.nameBytes;
        }

        /**
         * Returns the payload size including the encoded name.
         *
         * @return payload size including encoded name
         */
        long contentSize() {
            return this.contentSize;
        }

        /**
         * Returns the complete encoded custom-section size.
         *
         * @return complete encoded custom section size
         */
        @Override
        public long encodedSize() {
            return 1L + Leb128.unsignedLength(this.contentSize) + this.contentSize;
        }
    }

    /**
     * Plans one code section and its body vector.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CodePart implements Part {

        /**
         * Bodies in definition order.
         */
        @NotNull
        private final List<EncodedBody> bodies;
        /**
         * Code payload size.
         */
        private final long payloadSize;

        /**
         * Computes one code-section payload size.
         *
         * @param bodies encoded bodies
         */
        private CodePart(@NotNull final List<EncodedBody> bodies) {
            this.bodies = List.copyOf(bodies);
            long size = Leb128.unsignedLength(bodies.size());
            for (final EncodedBody body : bodies) {
                size += Leb128.unsignedLength(body.size()) + (long) body.size();
            }
            this.payloadSize = size;
        }

        /**
         * Returns the encoded bodies in definition order.
         *
         * @return immutable bodies
         */
        @NotNull
        @Unmodifiable
        List<EncodedBody> bodies() {
            return this.bodies;
        }

        /**
         * Returns the complete code-section payload size.
         *
         * @return code payload size
         */
        long payloadSize() {
            return this.payloadSize;
        }

        /**
         * Returns the complete encoded code-section size.
         *
         * @return complete encoded code section size
         */
        @Override
        public long encodedSize() {
            return 1L + Leb128.unsignedLength(this.payloadSize) + this.payloadSize;
        }
    }

    /**
     * Writes directly into the one exact module array.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Cursor {

        /**
         * Exact module target.
         */
        private final byte @NotNull [] target;
        /**
         * Next target offset.
         */
        private int position;

        /**
         * Creates a cursor over an exact-size target.
         *
         * @param target target module array
         * @throws NullPointerException if {@code target} is {@code null}
         */
        private Cursor(@NotNull final byte @NotNull [] target) {
            this.target = Objects.requireNonNull(target, "target");
        }

        /**
         * Returns the next target offset.
         *
         * @return next target offset
         */
        int position() {
            return this.position;
        }

        /**
         * Writes one unsigned byte.
         *
         * @param value unsigned byte
         * @return cursor for chained writes
         */
        @NotNull
        Cursor u8(final int value) {
            this.target[this.position++] = (byte) value;
            return this;
        }

        /**
         * Writes one unsigned 32-bit LEB128 value.
         *
         * @param value unsigned 32-bit value
         * @return cursor for chained writes
         */
        @NotNull
        Cursor u32(final long value) {
            this.position += Leb128.writeUnsigned(value, this.target, this.position);
            return this;
        }

        /**
         * Writes source bytes verbatim.
         *
         * @param bytes source bytes
         * @return cursor for chained writes
         */
        @NotNull
        public Cursor bytes(@NotNull final byte @NotNull [] bytes) {
            System.arraycopy(bytes, 0, this.target, this.position, bytes.length);
            this.position += bytes.length;
            return this;
        }
    }

    /**
     * Holds completed module bytes and body layout metadata.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Layout {

        /**
         * Implementation-owned complete module bytes.
         */
        private final byte @NotNull [] bytes;
        /**
         * Module-relative start of the code payload, or zero.
         */
        private final int codeSectionPayloadStart;
        /**
         * Immutable function body layouts.
         */
        @NotNull
        private final List<FunctionLayout> functions;

        /**
         * Takes ownership of one completed layout.
         *
         * @param bytes complete module bytes
         * @param codeSectionPayloadStart code payload start, or zero
         * @param functions function layouts
         * @throws NullPointerException if {@code bytes} or {@code functions} is {@code null}
         */
        private Layout(@NotNull final byte @NotNull [] bytes,
                final int codeSectionPayloadStart,
                @NotNull final List<FunctionLayout> functions) {
            this.bytes = Objects.requireNonNull(bytes, "bytes");
            this.codeSectionPayloadStart = codeSectionPayloadStart;
            this.functions = List.copyOf(functions);
        }

        /**
         * Returns implementation-owned module bytes.
         *
         * @return bytes that package callers must not modify
         */
        public byte @NotNull [] bytes() {
            return this.bytes;
        }

        /**
         * Replaces the final bytes after a content hash has been computed over their zero placeholder.
         *
         * @param suffix replacement bytes, whose length must fit the module
         * @throws NullPointerException if {@code suffix} is {@code null}
         * @throws IllegalArgumentException if {@code suffix} is longer than the module
         */
        public void replaceSuffix(@NotNull final byte @NotNull [] suffix) {
            Objects.requireNonNull(suffix, "suffix");
            if (suffix.length > this.bytes.length) {
                throw new IllegalArgumentException("suffix is longer than the module");
            }
            System.arraycopy(suffix, 0, this.bytes, this.bytes.length - suffix.length, suffix.length);
        }

        /**
         * Returns the code-section payload start.
         *
         * @return code payload start, or zero when absent
         */
        public int codeSectionPayloadStart() {
            return this.codeSectionPayloadStart;
        }

        /**
         * Returns the function body layouts in definition order.
         *
         * @return immutable function layouts
         */
        @NotNull
        @Unmodifiable
        public List<FunctionLayout> functions() {
            return this.functions;
        }
    }
}

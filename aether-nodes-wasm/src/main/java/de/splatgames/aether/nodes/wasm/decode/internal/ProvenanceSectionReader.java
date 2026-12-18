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
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Parses guarded provenance custom sections and converts malformed contents to {@code AN0759} warnings.
 *
 * <p>Every loop shares the owning decoder's cancellation countdown. Declared counts are checked against remaining bytes
 * before a collection is allocated. Unknown producer fields are retained; duplicate field and value names are rejected.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProvenanceSectionReader {

    /**
     * Largest initial collection capacity used for an untrusted count.
     */
    private static final int MAX_INITIAL_CAPACITY = 1_024;

    /**
     * Shared cancellation countdown and warning owner.
     */
    @NotNull
    private final ModuleDecoder decoder;

    /**
     * Creates a guarded reader sharing module cancellation and warnings.
     *
     * @param decoder owning module decoder
     * @throws NullPointerException if {@code decoder} is {@code null}
     */
    ProvenanceSectionReader(@NotNull final ModuleDecoder decoder) {
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    /**
     * Parses a bounded {@code producers} payload.
     *
     * @param bytes immutable module bytes
     * @param start first payload byte
     * @param end exclusive payload end
     * @param sectionOffset section-id byte offset
     * @return immutable producers model, or {@code null} after a warning
     */
    @Nullable
    Producers readProducers(@NotNull final byte @NotNull [] bytes,
            final int start,
            final int end,
            final int sectionOffset) {
        try {
            return parseProducers(bytes, start, end, sectionOffset);
        } catch (final DecodeFailure failure) {
            warn("producers", failure);
            return null;
        }
    }

    /**
     * Parses a bounded {@code sourceMappingURL} payload.
     *
     * @param bytes immutable module bytes
     * @param start first payload byte
     * @param end exclusive payload end
     * @param sectionOffset section-id byte offset
     * @return URL text, including the empty string, or {@code null} after a warning
     */
    @Nullable
    String readSourceMappingUrl(@NotNull final byte @NotNull [] bytes,
            final int start,
            final int end,
            final int sectionOffset) {
        try {
            final ByteReader reader = reader(bytes, start, end, "sourceMappingURL", sectionOffset);
            final String url = reader.name();
            requireEnd(reader);
            return url;
        } catch (final DecodeFailure failure) {
            warn("sourceMappingURL", failure);
            return null;
        }
    }

    /**
     * Parses a bounded {@code build_id} payload.
     *
     * @param bytes immutable module bytes
     * @param start first payload byte
     * @param end exclusive payload end
     * @param sectionOffset section-id byte offset
     * @return fresh identifier bytes, including an empty array, or {@code null} after a warning
     */
    byte @Nullable [] readBuildId(@NotNull final byte @NotNull [] bytes,
            final int start,
            final int end,
            final int sectionOffset) {
        try {
            final ByteReader reader = reader(bytes, start, end, "build_id", sectionOffset);
            final int lengthOffset = reader.position();
            final long length = reader.u32();
            if (length > reader.remaining()) {
                throw malformed(
                        lengthOffset,
                        "the identifier declares " + length + " bytes but only " + reader.remaining() + " remain");
            }
            final byte[] result = reader.bytes((int) length);
            requireEnd(reader);
            return result;
        } catch (final DecodeFailure failure) {
            warn("build_id", failure);
            return null;
        }
    }

    /**
     * Parses ordered producer fields and entries.
     *
     * @param bytes immutable module bytes
     * @param start first payload byte
     * @param end exclusive payload end
     * @param sectionOffset section-id byte offset
     * @return immutable producers model
     * @throws DecodeFailure if the payload is malformed
     */
    @NotNull
    private Producers parseProducers(@NotNull final byte @NotNull [] bytes,
            final int start,
            final int end,
            final int sectionOffset) {
        final ByteReader reader = reader(bytes, start, end, "producers", sectionOffset);
        final int fieldCount = count(reader);
        final LinkedHashMap<String, List<Producers.Entry>> fields = new LinkedHashMap<>(
                Math.min(fieldCount, MAX_INITIAL_CAPACITY));
        for (int fieldIndex = 0; fieldIndex < fieldCount; fieldIndex++) {
            final int fieldOffset = reader.position();
            final String fieldName = reader.name();
            if (fields.containsKey(fieldName)) {
                throw malformed(
                        fieldOffset,
                        "field " + fieldIndex + " repeats the name of field "
                                + previousFieldIndex(fields, fieldName));
            }
            final int valueCount = count(reader);
            final List<Producers.Entry> entries = new ArrayList<>(Math.min(valueCount, MAX_INITIAL_CAPACITY));
            final Map<String, Integer> valuePositions = valueCount < 2
                    ? null
                    : new HashMap<>(Math.min(valueCount, MAX_INITIAL_CAPACITY));
            for (int valueIndex = 0; valueIndex < valueCount; valueIndex++) {
                final int valueOffset = reader.position();
                final String name = reader.name();
                if (valuePositions != null) {
                    final Integer previousValue = valuePositions.putIfAbsent(name, valueIndex);
                    if (previousValue != null) {
                        throw malformed(
                                valueOffset,
                                "value " + valueIndex + " of field " + fieldIndex
                                        + " repeats the name of value " + previousValue);
                    }
                }
                entries.add(new Producers.Entry(name, reader.name()));
                this.decoder.tick();
            }
            fields.put(fieldName, entries);
            this.decoder.tick();
        }
        requireEnd(reader);
        return new Producers(fields);
    }

    /**
     * Finds the insertion ordinal of a duplicate field after the constant-time duplicate lookup has found one.
     *
     * <p>This scan occurs only on the malformed duplicate path, which aborts decoding immediately. Avoiding a second
     * index map keeps a section containing many distinct one-value fields within the decoder allocation bound.
     *
     * @param fields completed fields in insertion order
     * @param name duplicate field name
     * @return zero-based ordinal of the earlier field
     * @throws AssertionError if the map no longer contains the supplied name
     */
    private static int previousFieldIndex(@NotNull final Map<String, List<Producers.Entry>> fields,
            @NotNull final String name) {
        int index = 0;
        for (final String existing : fields.keySet()) {
            if (existing.equals(name)) {
                return index;
            }
            index++;
        }
        throw new AssertionError("missing duplicate producer field");
    }

    /**
     * Reads a count after proving at least one byte remains for every entry.
     *
     * @param reader bounded payload reader
     * @return safe loop count
     * @throws DecodeFailure if the count exceeds remaining bytes
     */
    private static int count(@NotNull final ByteReader reader) {
        final int offset = reader.position();
        final long count = reader.u32();
        if (count > reader.remaining()) {
            throw malformed(
                    offset,
                    count + " entries declared but only " + reader.remaining() + " bytes remain");
        }
        return (int) count;
    }

    /**
     * Creates one payload-bounded reader.
     *
     * @param bytes immutable module bytes
     * @param start first payload byte
     * @param end exclusive payload end
     * @param name custom-section name
     * @param sectionOffset section-id byte offset
     * @return bounded reader
     */
    @NotNull
    private static ByteReader reader(@NotNull final byte @NotNull [] bytes,
            final int start,
            final int end,
            @NotNull final String name,
            final int sectionOffset) {
        return new ByteReader(bytes, start, end, name + " custom section", sectionOffset, false, true);
    }

    /**
     * Rejects surplus bytes after a complete provenance value.
     *
     * @param reader bounded reader after parsing
     * @throws DecodeFailure when bytes remain
     */
    private static void requireEnd(@NotNull final ByteReader reader) {
        if (!reader.atEnd()) {
            throw malformed(reader.position(), "trailing data after the section contents");
        }
    }

    /**
     * Converts a low-level failure to the section-specific warning.
     *
     * @param name custom-section name
     * @param failure captured malformed-input carrier
     */
    private void warn(@NotNull final String name, @NotNull final DecodeFailure failure) {
        final WasmProblem problem = failure.problem();
        this.decoder.customWarning(name, problem.offset(), detail(problem));
    }

    /**
     * Extracts low-level detail without nesting the malformed-module template.
     *
     * @param problem captured low-level problem
     * @return detail argument or complete message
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
     * Creates one stackless malformed-input failure.
     *
     * @param offset failing module byte
     * @param detail generated detail text
     * @return failure carrier
     */
    @NotNull
    private static DecodeFailure malformed(final int offset, @NotNull final String detail) {
        return new DecodeFailure(new WasmProblem(
                WasmCodes.MALFORMED_MODULE,
                offset,
                List.of(Arg.text("detail", detail))));
    }

    // The writer of builder-produced provenance payloads is DebugSections; a layout change is made in both.
}

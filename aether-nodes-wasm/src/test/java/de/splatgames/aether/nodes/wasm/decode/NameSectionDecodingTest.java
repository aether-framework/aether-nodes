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

package de.splatgames.aether.nodes.wasm.decode;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.name;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.vector;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies guarded parsing of standard and extended name custom-section subsections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSectionDecodingTest {

    @Test
    @DisplayName("standard and extended name subsections retain sorted direct and indirect maps")
    void decodesKnownSubsections() {
        final byte[] payload = concat(
                subsection(0, name("sample")),
                subsection(1, vector(
                        concat(u32(0), name("imported")),
                        concat(u32(1), name("defined")))),
                subsection(2, vector(concat(u32(1), vector(concat(u32(0), name("local")))))),
                subsection(3, vector(concat(u32(1), vector(concat(u32(2), name("label")))))),
                subsection(4, vector(concat(u32(0), name("type")))),
                subsection(5, vector(concat(u32(0), name("table")))),
                subsection(6, vector(concat(u32(0), name("memory")))),
                subsection(7, vector(concat(u32(0), name("global")))),
                subsection(8, vector(concat(u32(0), name("element")))),
                subsection(9, vector(concat(u32(0), name("data")))),
                subsection(10, vector(concat(u32(0), vector(concat(u32(3), name("field")))))),
                subsection(11, vector(concat(u32(0), name("tag")))));
        final byte[] custom = section(0, concat(name("name"), payload));
        final DecodeResult result = WasmReader.read(module(custom), WasmFeatures.wasm3());
        final DecodedModule decoded = result.moduleOrThrow();
        final NameSection names = decoded.names();

        assertAll(
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(decoded.customSections()).hasSize(1),
                () -> assertThat(names).isNotNull(),
                () -> assertThat(names.moduleName()).isEqualTo("sample"),
                () -> assertThat(names.functionNames().find(0)).isEqualTo("imported"),
                () -> assertThat(names.functionNames().find(1)).isEqualTo("defined"),
                () -> assertThat(names.localNames().find(1).find(0)).isEqualTo("local"),
                () -> assertThat(names.labelNames().find(1).find(2)).isEqualTo("label"),
                () -> assertThat(names.typeNames().find(0)).isEqualTo("type"),
                () -> assertThat(names.tableNames().find(0)).isEqualTo("table"),
                () -> assertThat(names.memoryNames().find(0)).isEqualTo("memory"),
                () -> assertThat(names.globalNames().find(0)).isEqualTo("global"),
                () -> assertThat(names.elementNames().find(0)).isEqualTo("element"),
                () -> assertThat(names.dataNames().find(0)).isEqualTo("data"),
                () -> assertThat(names.fieldNames().find(0).find(3)).isEqualTo("field"),
                () -> assertThat(names.tagNames().find(0)).isEqualTo("tag"));
    }

    @Test
    @DisplayName("unknown and parameter-name subsections are skipped while preserving ordering")
    void skipsUnknownSubsections() {
        final byte[] payload = concat(
                subsection(0, name("kept")),
                subsection(12, bytes(0xFF, 0x00)),
                subsection(13, bytes(0x01)),
                subsection(42, bytes(0x80, 0x80)));
        final DecodeResult result = WasmReader.read(
                module(section(0, concat(name("name"), payload))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(result.module().names().moduleName()).isEqualTo("kept"));
    }

    @Test
    @DisplayName("malformed payloads warn once, keep raw custom bytes and do not invalidate the module")
    void warnsForMalformedNamePayloads() {
        final DecodeResult garbage = decodeName(bytes(1));
        final DecodeResult subsectionOrder = decodeName(concat(
                subsection(1, bytes(0)), subsection(0, name("late"))));
        final DecodeResult mapOrder = decodeName(subsection(1, bytes(
                2, 3, 1, 'a', 1, 1, 'b')));
        final DecodeResult duplicate = decodeName(subsection(1, bytes(
                2, 3, 1, 'a', 3, 1, 'b')));
        final DecodeResult subsectionSize = decodeName(bytes(1, 5, 0));
        final DecodeResult moduleTrailing = decodeName(subsection(0, concat(name("m"), bytes(0))));
        final DecodeResult invalidUtf8 = decodeName(subsection(1, bytes(1, 0, 2, 0xC3, 0x28)));

        assertAll(
                () -> assertIgnored(garbage, "u32"),
                () -> assertIgnored(subsectionOrder, "name subsections out of order"),
                () -> assertIgnored(mapOrder, "names out of order"),
                () -> assertIgnored(duplicate, "names out of order"),
                () -> assertIgnored(subsectionSize, "declares 5 bytes"),
                () -> assertIgnored(moduleTrailing, "trailing data"),
                () -> assertIgnored(invalidUtf8, "malformed UTF-8 encoding"));
    }

    @Test
    @DisplayName("the first name section wins and every later one produces a warning")
    void ignoresRepeatedNameSection() {
        final byte[] first = section(0, concat(name("name"), subsection(0, name("first"))));
        final byte[] second = section(0, concat(name("name"), subsection(0, name("second"))));
        final DecodeResult result = WasmReader.read(module(first, second), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.problems()).extracting(WasmProblem::code)
                        .containsExactly(WasmCodes.NAME_SECTION_IGNORED),
                () -> assertThat(result.problems().getFirst().message()).contains("a second name section"),
                () -> assertThat(result.module().names().moduleName()).isEqualTo("first"),
                () -> assertThat(result.module().customSections()).hasSize(2));
    }

    @Test
    @DisplayName("the name payload limit accepts exactly the limit and skips one byte over")
    void enforcesNamePayloadLimit() {
        final byte[] exactPayload = subsection(0, name("x"));
        final byte[] exactModule = module(section(0, concat(name("name"), exactPayload)));
        final DecodeLimits exactLimits = DecodeLimits.defaults().withMaxNameSectionBytes(exactPayload.length);
        final DecodeResult exact = WasmReader.read(
                exactModule, WasmFeatures.wasm3(), exactLimits, Cancellation.NONE);
        final DecodeResult over = WasmReader.read(
                exactModule,
                WasmFeatures.wasm3(),
                exactLimits.withMaxNameSectionBytes(exactPayload.length - 1),
                Cancellation.NONE);
        final DecodeResult empty = WasmReader.read(
                module(section(0, name("name"))),
                WasmFeatures.wasm3(),
                DecodeLimits.defaults().withMaxNameSectionBytes(0),
                Cancellation.NONE);

        assertAll(
                () -> assertThat(exact.isSuccess()).isTrue(),
                () -> assertThat(exact.module().names().moduleName()).isEqualTo("x"),
                () -> assertThat(over.isSuccess()).isTrue(),
                () -> assertThat(over.module().names()).isNull(),
                () -> assertThat(over.problems().getFirst().message())
                        .contains("payload of " + exactPayload.length + " bytes", "limit " + (exactPayload.length - 1)),
                () -> assertThat(empty.module().names()).isNotNull(),
                () -> assertThat(empty.problems()).isEmpty());
    }

    @Test
    @DisplayName("a truncated name subsection describes its own boundary instead of the module boundary")
    void namesSubsectionBoundaryInTruncationWarning() {
        final DecodeResult result = decodeName(subsection(11, bytes()));

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.problems()).extracting(WasmProblem::message).containsExactly(
                        "name section at byte 17 was ignored: the name subsection 11 ends inside a u32 encoding"));
    }

    @Test
    @DisplayName("an oversized default-limit name payload retains its complete warning detail")
    void retainsOversizedDefaultLimitWarningDetail() {
        final byte[] payload = new byte[16_777_217];
        final DecodeResult result = WasmReader.read(
                module(section(0, concat(name("name"), payload))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().names()).isNull(),
                () -> assertThat(result.problems()).extracting(WasmProblem::message).containsExactly(
                        "name section at byte 8 was ignored: the payload of 16777217 bytes exceeds "
                                + "the configured limit 16777216"));
    }

    @Test
    @DisplayName("a name section before every standard section is interpreted without warning")
    void acceptsNameSectionFirst() {
        final byte[] custom = section(0, concat(name("name"), subsection(0, name("first"))));
        final DecodeResult result = WasmReader.read(
                module(custom, section(1, bytes(0))), WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(result.module().names().moduleName()).isEqualTo("first"));
    }

    /**
     * Encodes one name subsection with a minimal size.
     *
     * @param id the raw subsection id
     * @param contents exact subsection contents
     * @return the complete subsection
     */
    private static byte @NotNull [] subsection(final int id, @NotNull final byte @NotNull [] contents) {
        return concat(bytes(id), u32(contents.length), contents);
    }

    /**
     * Decodes one first name custom-section payload.
     *
     * @param payload bytes after the custom-section name
     * @return the successful module result with a possible warning
     */
    @NotNull
    private static DecodeResult decodeName(@NotNull final byte @NotNull [] payload) {
        return WasmReader.read(module(section(0, concat(name("name"), payload))), WasmFeatures.wasm3());
    }

    /**
     * Asserts the non-fatal ignored-name contract.
     *
     * @param result the decoder result
     * @param detail literal detail fragment
     */
    private static void assertIgnored(@NotNull final DecodeResult result, @NotNull final String detail) {
        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().names()).isNull(),
                () -> assertThat(result.module().customSections()).hasSize(1),
                () -> assertThat(result.problems()).hasSize(1),
                () -> assertThat(result.problems().getFirst().code()).isEqualTo(WasmCodes.NAME_SECTION_IGNORED),
                () -> assertThat(result.problems().getFirst().message()).contains(detail));
    }
}

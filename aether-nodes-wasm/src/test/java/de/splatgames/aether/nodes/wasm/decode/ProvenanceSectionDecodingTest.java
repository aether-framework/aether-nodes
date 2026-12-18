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
import de.splatgames.aether.nodes.wasm.debug.Producers;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.lang.classfile.Attributes;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassModel;
import java.lang.classfile.MethodModel;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies guarded decoding of provenance custom sections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProvenanceSectionDecodingTest {

    @Test
    @DisplayName("decodes ordered producers, an empty URL and an empty build id")
    void decodesProvenanceSections() {
        final byte[] producers = UncheckedModuleWriter.fragment()
                .u32(2)
                .name("language").u32(1).name("Tiny").name("1.0")
                .name("future").u32(0)
                .toBytes();
        final byte[] bytes = module(
                custom("producers", producers),
                custom("sourceMappingURL", UncheckedModuleWriter.fragment().name("").toBytes()),
                custom("build_id", UncheckedModuleWriter.fragment().u32(0).toBytes()));
        final DecodeResult result = WasmReader.read(bytes, WasmFeatures.wasm3());
        final DecodedModule module = result.moduleOrThrow();

        assertAll(
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(module.producers().fields().keySet())
                        .containsExactly("language", "future"),
                () -> assertThat(module.producers().entries("language"))
                        .containsExactly(new Producers.Entry("Tiny", "1.0")),
                () -> assertThat(module.producers().entries("future")).isEmpty(),
                () -> assertThat(module.sourceMappingUrl()).isEmpty(),
                () -> assertThat(module.buildId()).isEmpty(),
                () -> assertThat(module.customSections()).hasSize(3),
                () -> assertThat(module.encode()).containsExactly(bytes));
    }

    @Test
    @DisplayName("the nullable build identifier has no non-null allocation contract")
    void omitsNonNullBuildIdContract() throws IOException {
        final ClassModel model = ClassFile.of().parse(decodedModuleClassBytes());
        final MethodModel method = model.methods().stream()
                .filter(candidate -> candidate.methodName().stringValue().equals("buildId"))
                .findFirst()
                .orElseThrow();
        final String value = method.findAttribute(Attributes.runtimeInvisibleAnnotations())
                .orElseThrow()
                .annotations().stream()
                .filter(annotation -> annotation.className().stringValue()
                        .equals("Lorg/jetbrains/annotations/Contract;"))
                .findFirst()
                .map(annotation -> annotation.elements().stream()
                        .filter(element -> element.name().stringValue().equals("value"))
                        .findFirst()
                        .map(element -> ((java.lang.classfile.AnnotationValue.OfString) element.value()).stringValue())
                        .orElse(""))
                .orElse("");

        assertThat(value).isEmpty();
    }

    @Test
    @DisplayName("a duplicate producer field reports the pinned AN0759 message")
    void rejectsDuplicateProducerField() {
        final DecodeResult result = WasmReader.read(
                module(custom("producers", new byte[]{2, 1, 'a', 0, 1, 'a', 0})),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().producers()).isNull(),
                () -> assertThat(result.module().customSections()).hasSize(1),
                () -> assertThat(result.problems()).extracting(WasmProblem::code)
                        .containsExactly(WasmCodes.CUSTOM_SECTION_UNDECODABLE),
                () -> assertThat(result.problems()).extracting(WasmProblem::message).containsExactly(
                        "custom section producers at byte 24 could not be decoded: "
                                + "field 1 repeats the name of field 0"));
    }

    @Test
    @DisplayName("a repeated section warns at the second section and preserves the first value")
    void rejectsRepeatedSection() {
        final DecodeResult result = WasmReader.read(
                module(custom("build_id", new byte[]{1, 7}), custom("build_id", new byte[]{1, 8})),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().buildId()).containsExactly(7),
                () -> assertThat(result.problems()).extracting(WasmProblem::message).containsExactly(
                        "custom section build_id at byte 21 could not be decoded: the section is repeated"));
    }

    @Test
    @DisplayName("malformed counts, UTF-8, truncation and trailing bytes each warn without failing the module")
    void warnsForMalformedPayloads() {
        final DecodeResult count = decode("producers", new byte[]{
                (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 0x0F, 1, 2, 3});
        final DecodeResult utf8 = decode("producers", new byte[]{
                1, 1, 'x', 1, 1, 'n', 2, (byte) 0xC3, 0x28});
        final DecodeResult trailing = decode("sourceMappingURL", new byte[]{0, 1});
        final DecodeResult truncatedUrl = decode("sourceMappingURL", new byte[]{5, 'a'});
        final DecodeResult truncatedId = decode("build_id", new byte[]{5, 1, 2});

        assertAll(
                () -> assertWarning(count, "4294967295 entries declared but only 3 bytes remain"),
                () -> assertWarning(utf8, "malformed UTF-8 encoding"),
                () -> assertWarning(trailing, "trailing data after the section contents"),
                () -> assertWarning(truncatedUrl, "declares 5 bytes"),
                () -> assertWarning(truncatedId, "identifier declares 5 bytes but only 2 remain"));
    }

    @Test
    @DisplayName("pins literal malformed-section messages and exact failing offsets")
    void pinsMalformedMessagesAndOffsets() {
        final DecodeResult truncated = decode("sourceMappingURL", new byte[]{5, 'a'});
        final DecodeResult trailing = decode("sourceMappingURL", new byte[]{0, 1});
        final DecodeResult excessiveCount = decode("producers", new byte[]{(byte) 0xFF, 0x7F});

        assertAll(
                () -> assertThat(truncated.problems().getFirst().offset()).isEqualTo(27),
                () -> assertThat(truncated.problems().getFirst().message()).isEqualTo(
                        "custom section sourceMappingURL at byte 27 could not be decoded: "
                                + "the name declares 5 bytes but only 1 remain"),
                () -> assertThat(trailing.problems().getFirst().offset()).isEqualTo(28),
                () -> assertThat(trailing.problems().getFirst().message()).isEqualTo(
                        "custom section sourceMappingURL at byte 28 could not be decoded: "
                                + "trailing data after the section contents"),
                () -> assertThat(excessiveCount.problems().getFirst().offset()).isEqualTo(20),
                () -> assertThat(excessiveCount.problems().getFirst().message()).isEqualTo(
                        "custom section producers at byte 20 could not be decoded: "
                                + "16383 entries declared but only 0 bytes remain"));
    }

    @Test
    @DisplayName("a malformed first occurrence wins over a later valid provenance section")
    void preservesMalformedFirstOccurrence() {
        final DecodeResult result = WasmReader.read(
                module(custom("build_id", new byte[]{5, 1}), custom("build_id", new byte[]{1, 7})),
                WasmFeatures.wasm3());

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().buildId()).isNull(),
                () -> assertThat(result.problems()).extracting(WasmProblem::message).containsExactly(
                        "custom section build_id at byte 19 could not be decoded: "
                                + "the identifier declares 5 bytes but only 1 remain",
                        "custom section build_id at byte 21 could not be decoded: the section is repeated"));
    }

    @Test
    @DisplayName("duplicate producer values name both positions")
    void rejectsDuplicateProducerValue() {
        final byte[] payload = UncheckedModuleWriter.fragment()
                .u32(1).name("language").u32(2)
                .name("Tiny").name("1")
                .name("Tiny").name("2")
                .toBytes();
        final DecodeResult result = decode("producers", payload);

        assertWarning(result, "value 1 of field 0 repeats the name of value 0");
    }

    @Test
    @DisplayName("the shared name-section byte limit bounds all provenance payloads")
    void enforcesSharedPayloadLimit() {
        final byte[] bytes = module(
                custom("producers", new byte[]{0}),
                custom("sourceMappingURL", new byte[]{0}),
                custom("build_id", new byte[]{0}));
        final DecodeResult result = WasmReader.read(
                bytes,
                WasmFeatures.wasm3(),
                DecodeLimits.defaults().withMaxNameSectionBytes(0),
                Cancellation.NONE);

        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().producers()).isNull(),
                () -> assertThat(result.module().sourceMappingUrl()).isNull(),
                () -> assertThat(result.module().buildId()).isNull(),
                () -> assertThat(result.problems()).extracting(WasmProblem::message).containsExactly(
                        "custom section producers at byte 8 could not be decoded: "
                                + "the payload has 1 bytes; the configured limit is 0",
                        "custom section sourceMappingURL at byte 21 could not be decoded: "
                                + "the payload has 1 bytes; the configured limit is 0",
                        "custom section build_id at byte 41 could not be decoded: "
                                + "the payload has 1 bytes; the configured limit is 0"));
    }

    /**
     * Reads the compiled class so the CLASS-retained JetBrains contract can be checked without reflection.
     *
     * @return complete compiled {@link DecodedModule} bytes
     * @throws IOException if the compiled class resource is unavailable
     */
    private static byte @NotNull [] decodedModuleClassBytes() throws IOException {
        try (InputStream input = DecodedModule.class.getResourceAsStream("DecodedModule.class")) {
            if (input == null) {
                throw new IOException("missing DecodedModule class resource");
            }
            return input.readAllBytes();
        }
    }

    /**
     * Decodes one recognized custom section.
     *
     * @param name exact custom-section name
     * @param payload bytes following that name
     * @return decoder result
     */
    @NotNull
    private static DecodeResult decode(@NotNull final String name, @NotNull final byte[] payload) {
        return WasmReader.read(module(custom(name, payload)), WasmFeatures.wasm3());
    }

    /**
     * Frames one custom section.
     *
     * @param name custom-section name
     * @param payload bytes following the name
     * @return section bytes including id and size
     */
    private static byte @NotNull [] custom(@NotNull final String name, @NotNull final byte[] payload) {
        final byte[] contents = UncheckedModuleWriter.fragment().name(name).raw(payload).toBytes();
        return UncheckedModuleWriter.fragment().section(0, contents).toBytes();
    }

    /**
     * Frames complete module bytes around sections.
     *
     * @param sections section byte arrays
     * @return complete module
     */
    private static byte @NotNull [] module(@NotNull final byte[] @NotNull ... sections) {
        final UncheckedModuleWriter writer = UncheckedModuleWriter.create();
        for (final byte[] section : sections) {
            writer.raw(section);
        }
        return writer.toBytes();
    }

    /**
     * Asserts the non-fatal warning contract and raw retention.
     *
     * @param result decoder result
     * @param detail expected detail fragment
     */
    private static void assertWarning(@NotNull final DecodeResult result, @NotNull final String detail) {
        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.module().customSections()).hasSize(1),
                () -> assertThat(result.problems()).hasSize(1),
                () -> assertThat(result.problems().getFirst().code())
                        .isEqualTo(WasmCodes.CUSTOM_SECTION_UNDECODABLE),
                () -> assertThat(result.problems().getFirst().message()).contains(detail));
    }
}

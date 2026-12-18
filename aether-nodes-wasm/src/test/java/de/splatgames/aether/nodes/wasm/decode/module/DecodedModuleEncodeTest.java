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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.FunctionLayout;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.decode.DecodeResult;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.NumType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.bytes;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.concat;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.functionModule;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.module;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.name;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.section;
import static de.splatgames.aether.nodes.wasm.decode.WastBinaryModules.u32;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical module re-encoding, idempotence, placement and value equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodedModuleEncodeTest {

    @Test
    @DisplayName("module-builder output decodes and re-encodes byte-identically with matching body offsets")
    void roundTripsBuilderOutputByteIdentically() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        final FuncHandle answer = builder.function(
                "answer",
                FuncType.of(List.of(), List.of(NumType.I32)),
                code -> code.i32Const(42));
        builder.exportFunction("answer", answer);
        final WasmBinary binary = builder.build();
        final DecodeResult result = WasmReader.read(binary.bytes(), WasmFeatures.wasm3());
        final DecodedModule decoded = result.moduleOrThrow();
        final FunctionLayout layout = binary.functions().getFirst();
        final DecodedFunction function = decoded.functions().getFirst();

        assertAll(
                () -> assertThat(result.problems()).isEmpty(),
                () -> assertThat(decoded.encode()).containsExactly(binary.bytes()),
                () -> assertThat(function.bodyOffset()).isEqualTo(layout.bodyStart()),
                () -> assertThat(function.bodyEnd()).isEqualTo(layout.bodyEnd()),
                () -> assertThat(decoded.exports().getFirst().name()).isEqualTo("answer"),
                () -> assertThat(decoded.encode()).isNotSameAs(decoded.encode()));
    }

    @Test
    @DisplayName("canonical modules spanning GC, exceptions, SIMD, data and custom sections remain byte-identical")
    void roundTripsCanonicalFamilies() {
        final byte[] empty = module();
        final byte[] gc = module(section(1, bytes(1, 0x5F, 1, 0x78, 0)));
        final byte[] exceptions = functionModule(bytes(0x1F, 0x40, 0, 0x0B, 0x0B));
        final byte[] simd = functionModule(concat(bytes(0xFD, 12), new byte[16], bytes(0x0B)));
        final byte[] data = module(section(12, bytes(1)), section(11, bytes(1, 1, 1, 0x61)));
        final byte[] custom = module(
                custom("first", bytes(1)),
                section(1, bytes(1, 0x60, 0, 0)),
                custom("middle", bytes(2, 3)),
                section(11, bytes(1, 1, 0)),
                custom("last", bytes(4)));

        for (final byte[] binary : List.of(empty, gc, exceptions, simd, data, custom)) {
            final DecodedModule decoded = WasmReader.read(binary, WasmFeatures.wasm3()).moduleOrThrow();
            final byte[] encoded = decoded.encode();
            final DecodedModule second = WasmReader.read(encoded, WasmFeatures.wasm3()).moduleOrThrow();

            assertThat(encoded).as("first canonical encoding").containsExactly(binary);
            assertThat(second.encode()).as("idempotent canonical encoding").containsExactly(encoded);
            assertThat(encoded.length).isLessThanOrEqualTo(decoded.size());
        }
    }

    @Test
    @DisplayName("padded and redundant encodings normalize to one literal shorter binary")
    void canonicalizesRedundantForms() {
        final byte[] nonCanonicalType = concat(
                bytes(0x81, 0),
                bytes(0x4E, 1, 0x4F, 0, 0x60, 1, 0x63, 0x70, 0));
        final byte[] nonCanonicalBody = bytes(
                0x80, 0,
                0x28, 0x40, 0, 0,
                0x11, 0, 0x80, 0,
                0x0B);
        final byte[] input = module(
                section(1, nonCanonicalType),
                section(2, bytes(0)),
                section(3, bytes(0x81, 0, 0)),
                section(4, bytes(0)),
                section(5, bytes(0)),
                section(10, concat(bytes(1), u32(nonCanonicalBody.length), nonCanonicalBody)));
        final byte[] canonicalBody = bytes(0, 0x28, 0, 0, 0x11, 0, 0, 0x0B);
        final byte[] expected = module(
                section(1, bytes(1, 0x60, 1, 0x70, 0)),
                section(3, bytes(1, 0)),
                section(10, concat(bytes(1), u32(canonicalBody.length), canonicalBody)));
        final DecodedModule decoded = WasmReader.read(input, WasmFeatures.wasm3()).moduleOrThrow();
        final byte[] encoded = decoded.encode();

        assertAll(
                () -> assertThat(encoded).containsExactly(expected),
                () -> assertThat(encoded.length).isLessThan(input.length),
                () -> assertThat(WasmReader.read(encoded, WasmFeatures.wasm3()).moduleOrThrow().encode())
                        .containsExactly(expected));
    }

    @Test
    @DisplayName("custom sections preserve module order and standard-section placement slots")
    void preservesCustomSectionPlacements() {
        final byte[] input = module(
                custom("first-a", bytes(1)),
                custom("first-b", bytes(2)),
                section(1, bytes(1, 0x60, 0, 0)),
                custom("after-type", bytes(3)),
                section(11, bytes(1, 1, 0)),
                custom("last", bytes(4)));
        final DecodedModule decoded = WasmReader.read(input, WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(decoded.customSections()).extracting(DecodedCustomSection::name)
                        .containsExactly("first-a", "first-b", "after-type", "last"),
                () -> assertThat(decoded.customSections()).extracting(DecodedCustomSection::placement)
                        .containsExactly(
                                CustomPlacement.FIRST,
                                CustomPlacement.FIRST,
                                CustomPlacement.AFTER_TYPE,
                                CustomPlacement.LAST),
                () -> assertThat(decoded.encode()).containsExactly(input));
    }

    @Test
    @DisplayName("module equality and hashing use features and original bytes rather than decoded object identity")
    void equalityAndHashingUseFeaturesAndBytes() {
        final byte[] firstBytes = module(custom("x", bytes(1)));
        final byte[] secondBytes = module(custom("x", bytes(2)));
        final DecodedModule first = WasmReader.read(firstBytes, WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedModule equal = WasmReader.read(firstBytes.clone(), WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedModule changed = WasmReader.read(secondBytes, WasmFeatures.wasm3()).moduleOrThrow();
        final DecodedModule differentFeatures = WasmReader.read(module(), WasmFeatures.lime1()).moduleOrThrow();
        final DecodedModule wasm3Empty = WasmReader.read(module(), WasmFeatures.wasm3()).moduleOrThrow();

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotSameAs(equal),
                () -> assertThat(first).isNotEqualTo(changed),
                () -> assertThat(first.hashCode()).isNotEqualTo(changed.hashCode()),
                () -> assertThat(wasm3Empty).isNotEqualTo(differentFeatures),
                () -> assertThat(first).isNotEqualTo("module"),
                () -> assertThat(first.toString()).contains("size=", "types=", "functions="));
    }

    /**
     * Encodes one complete custom section.
     *
     * @param sectionName strict UTF-8 custom name
     * @param payload raw payload after the name
     * @return complete section bytes
     */
    private static byte @NotNull [] custom(@NotNull final String sectionName,
                                            @NotNull final byte @NotNull [] payload) {
        return section(0, concat(name(sectionName), payload));
    }
}

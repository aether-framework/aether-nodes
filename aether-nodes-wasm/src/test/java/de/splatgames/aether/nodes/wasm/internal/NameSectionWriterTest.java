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

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.debug.IndirectNameMap;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic name-section payload encoding and decoder round trips.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameSectionWriterTest {

    @Test
    @DisplayName("an empty model produces an empty payload")
    void writesEmptyModel() {
        assertAll(
                () -> assertThat(NameSectionWriter.payload(NameSection.builder().build())).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> NameSectionWriter.payload(null)));
    }

    @Test
    @DisplayName("writes all subsection ids once in increasing order")
    void writesAllSubsectionsInOrder() {
        final NameMap direct = NameMap.builder().add(0, "x").build();
        final IndirectNameMap indirect = IndirectNameMap.builder().add(0, direct).build();
        final NameSection names = NameSection.builder()
                .moduleName("x")
                .functionNames(direct)
                .localNames(indirect)
                .labelNames(indirect)
                .typeNames(direct)
                .tableNames(direct)
                .memoryNames(direct)
                .globalNames(direct)
                .elementNames(direct)
                .dataNames(direct)
                .fieldNames(indirect)
                .tagNames(direct)
                .build();

        assertThat(HexFormat.of().formatHex(NameSectionWriter.payload(names))).isEqualTo(
                "00020178"
                        + "010401000178"
                        + "0206010001000178"
                        + "0306010001000178"
                        + "040401000178"
                        + "050401000178"
                        + "060401000178"
                        + "070401000178"
                        + "080401000178"
                        + "090401000178"
                        + "0a06010001000178"
                        + "0b0401000178");
    }

    @Test
    @DisplayName("matches the 72-byte standard and extended name-section golden")
    void writesProbeGolden() {
        final NameSection names = probeNames();
        final byte[] payload = NameSectionWriter.payload(names);

        assertAll(
                () -> assertThat(payload).hasSize(72),
                () -> assertThat(HexFormat.of().formatHex(payload)).isEqualTo(
                        "0002016d"
                                + "0110020007656e762e6c6f6701046d61696e"
                                + "0209010102010178030179"
                                + "0506010003746162"
                                + "06060100036d656d"
                                + "070e020005656e762e670104676c6f62"
                                + "0b050100026578"),
                () -> assertThat(decode(payload).names()).isEqualTo(names));
    }

    @Test
    @DisplayName("writes two-byte lengths, non-ASCII text and astral code points")
    void writesUtf8AndLongLengths() {
        final NameSection longName = NameSection.builder()
                .functionNames(NameMap.builder().add(0, "x".repeat(200)).build())
                .build();
        final NameSection unicode = NameSection.builder()
                .moduleName("é\uD83D\uDE00")
                .functionNames(NameMap.builder().add(4_294_967_295L, "名\uD83D\uDE80").build())
                .build();
        final byte[] longPayload = NameSectionWriter.payload(longName);
        final byte[] unicodePayload = NameSectionWriter.payload(unicode);

        assertAll(
                () -> assertThat(longPayload).hasSize(207),
                () -> assertThat(HexFormat.of().formatHex(longPayload).substring(0, 12))
                        .isEqualTo("01cc010100c8"),
                () -> assertThat(decode(unicodePayload).names()).isEqualTo(unicode));
    }

    @Test
    @DisplayName("rejects an unpaired surrogate retained by the model")
    void rejectsUnpairedSurrogate() {
        final NameSection names = NameSection.builder()
                .functionNames(NameMap.builder().add(0, "a\uD800").build())
                .build();

        assertThatIllegalArgumentException().isThrownBy(() -> NameSectionWriter.payload(names));
    }

    /**
     * Builds the probed standard and extended name model.
     *
     * @return immutable 72-byte golden model
     */
    @NotNull
    private static NameSection probeNames() {
        final NameMap localNames = NameMap.builder().add(1, "x").add(3, "y").build();
        return NameSection.builder()
                .moduleName("m")
                .functionNames(NameMap.builder().add(0, "env.log").add(1, "main").build())
                .localNames(IndirectNameMap.builder().add(1, localNames).build())
                .tableNames(NameMap.builder().add(0, "tab").build())
                .memoryNames(NameMap.builder().add(0, "mem").build())
                .globalNames(NameMap.builder().add(0, "env.g").add(1, "glob").build())
                .tagNames(NameMap.builder().add(0, "ex").build())
                .build();
    }

    /**
     * Frames one payload as the first custom section of a module and decodes it.
     *
     * @param payload name-section payload without its name
     * @return successfully decoded module
     */
    @NotNull
    private static DecodedModule decode(@NotNull final byte[] payload) {
        final byte[] custom = UncheckedModuleWriter.fragment().name("name").raw(payload).toBytes();
        final byte[] module = UncheckedModuleWriter.create().section(0, custom).toBytes();
        return WasmReader.read(module, WasmFeatures.wasm3()).moduleOrThrow();
    }
}

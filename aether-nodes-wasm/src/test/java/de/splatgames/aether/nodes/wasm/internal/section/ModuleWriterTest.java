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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.binary.CustomPlacement;
import de.splatgames.aether.nodes.wasm.binary.OffsetMark;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.body.EncodedBody;
import de.splatgames.aether.nodes.wasm.internal.module.ModuleEntries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact module stitching, custom slots, code offsets and pre-allocation bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleWriterTest {

    @Test
    @DisplayName("writes the version-one header when every section is absent")
    void writesEmptyModule() {
        final ModuleWriter.Layout layout = ModuleWriter.write(List.of(), List.of(), List.of());

        assertAll(
                () -> assertThat(hex(layout.bytes())).isEqualTo("0061736d01000000"),
                () -> assertThat(layout.codeSectionPayloadStart()).isZero(),
                () -> assertThat(layout.functions()).isEmpty(),
                () -> assertThat(ChicoryOracle.validationError(layout.bytes())).isNull());
    }

    @Test
    @DisplayName("writes the 33-byte end-only golden module and literal body offsets")
    void writesEndOnlyGoldenModule() {
        final List<EncodedSection> sections = goldenFunctionSections();
        final EncodedBody body = new EncodedBody(0, "run", new byte[]{0x00, 0x0B}, List.of(), 0);

        final ModuleWriter.Layout layout = ModuleWriter.write(sections, List.of(body), List.of());

        assertAll(
                () -> assertThat(hex(layout.bytes())).isEqualTo(
                        "0061736d01000000010401600000030201000707010372756e00000a040102000b"),
                () -> assertThat(layout.codeSectionPayloadStart()).isEqualTo(29),
                () -> assertThat(layout.functions()).singleElement().satisfies(function -> {
                    assertThat(function.functionIndex()).isZero();
                    assertThat(function.bodyStart()).isEqualTo(31);
                    assertThat(function.bodyEnd()).isEqualTo(33);
                }),
                () -> assertThat(ChicoryOracle.validationError(layout.bytes())).isNull());
    }

    @Test
    @DisplayName("writes the 35-byte one-local golden module and carries rebased marks")
    void writesOneLocalGoldenModule() {
        final Span span = Span.of(0, 2, 3);
        final EncodedBody body = new EncodedBody(
                0, "run", new byte[]{0x01, 0x01, 0x7F, 0x0B}, List.of(new OffsetMark(3, span)), 1);

        final ModuleWriter.Layout layout = ModuleWriter.write(
                goldenFunctionSections(), List.of(body), List.of());

        assertAll(
                () -> assertThat(hex(layout.bytes())).isEqualTo(
                        "0061736d01000000010401600000030201000707010372756e00000a06010401017f0b"),
                () -> assertThat(layout.codeSectionPayloadStart()).isEqualTo(29),
                () -> assertThat(layout.functions().getFirst().bodyStart()).isEqualTo(31),
                () -> assertThat(layout.functions().getFirst().bodyEnd()).isEqualTo(35),
                () -> assertThat(layout.functions().getFirst().marks())
                        .containsExactly(new OffsetMark(3, span)),
                () -> assertThat(ChicoryOracle.validationError(layout.bytes())).isNull());
    }

    @Test
    @DisplayName("places custom sections in slots even when the named standard section is absent")
    void placesCustomsInAbsentSlots() {
        final EncodedSection memory = new EncodedSection(5, new byte[]{0x00});
        final EncodedSection global = new EncodedSection(6, new byte[]{0x00});
        final ModuleEntries.Custom custom = new ModuleEntries.Custom(
                "x", CustomPlacement.AFTER_TAG, new byte[]{(byte) 0xAA});

        final byte[] module = ModuleWriter.write(
                List.of(memory, global), List.of(), List.of(custom)).bytes();

        assertThat(hex(module)).isEqualTo("0061736d0100000005010000030178aa060100");
    }

    @Test
    @DisplayName("keeps custom registration order within first and last slots")
    void keepsCustomRegistrationOrder() {
        final List<ModuleEntries.Custom> customs = List.of(
                new ModuleEntries.Custom("a", CustomPlacement.LAST, new byte[]{1}),
                new ModuleEntries.Custom("b", CustomPlacement.FIRST, new byte[]{2}),
                new ModuleEntries.Custom("c", CustomPlacement.LAST, new byte[]{3}),
                new ModuleEntries.Custom("d", CustomPlacement.FIRST, new byte[]{4}));

        final byte[] module = ModuleWriter.write(List.of(), List.of(), customs).bytes();

        assertThat(hex(module)).isEqualTo(
                "0061736d010000000003016202000301640400030161010003016303");
    }

    @Test
    @DisplayName("accounts for the 127-to-128 payload-size LEB transition in all code offsets")
    void accountsForSectionSizeLebTransition() {
        final EncodedBody body = new EncodedBody(0, "f", new byte[]{0, 0x0B}, List.of(), 0);
        final byte[] shortPayload = new byte[126];
        final byte[] longPayload = new byte[127];
        Arrays.fill(shortPayload, (byte) 1);
        Arrays.fill(longPayload, (byte) 1);
        final ModuleWriter.Layout shortLayout = ModuleWriter.write(
                List.of(), List.of(body), List.of(new ModuleEntries.Custom(
                        "", CustomPlacement.FIRST, shortPayload)));
        final ModuleWriter.Layout longLayout = ModuleWriter.write(
                List.of(), List.of(body), List.of(new ModuleEntries.Custom(
                        "", CustomPlacement.FIRST, longPayload)));

        assertAll(
                () -> assertThat(shortLayout.codeSectionPayloadStart()).isEqualTo(139),
                () -> assertThat(shortLayout.functions().getFirst().bodyStart()).isEqualTo(141),
                () -> assertThat(shortLayout.functions().getFirst().bodyEnd()).isEqualTo(143),
                () -> assertThat(longLayout.codeSectionPayloadStart()).isEqualTo(141),
                () -> assertThat(longLayout.functions().getFirst().bodyStart()).isEqualTo(143),
                () -> assertThat(longLayout.functions().getFirst().bodyEnd()).isEqualTo(145));
    }

    @Test
    @DisplayName("rejects oversized synthetic layouts before allocating an array")
    void rejectsOversizedModulesBeforeAllocation() {
        assertAll(
                () -> assertThatThrownBy(() -> ModuleWriter.checkedModuleSize(
                        List.of((long) ByteSink.MAX_SIZE)))
                        .isInstanceOf(WasmBuildException.class)
                        .hasMessage("the module would be 2147483647 bytes; at most 2147483639 bytes can be encoded"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ModuleWriter.checkedModuleSize(List.of(-1L)))
                        .withMessage("encoded part size must be non-negative, but was -1"));
    }

    /**
     * Returns type, function and export sections for the golden modules.
     */
    @NotNull
    private static List<EncodedSection> goldenFunctionSections() {
        return List.of(
                new EncodedSection(1, HexFormat.of().parseHex("01600000")),
                new EncodedSection(3, HexFormat.of().parseHex("0100")),
                new EncodedSection(7, HexFormat.of().parseHex("010372756e0000")));
    }

    /**
     * Renders bytes as lower-case hexadecimal.
     */
    @NotNull
    private static String hex(@NotNull final byte @NotNull [] bytes) {
        return HexFormat.of().formatHex(bytes);
    }
}

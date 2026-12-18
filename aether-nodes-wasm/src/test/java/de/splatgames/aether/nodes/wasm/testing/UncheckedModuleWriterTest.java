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

package de.splatgames.aether.nodes.wasm.testing;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact unchecked module and fragment byte writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UncheckedModuleWriterTest {

    @Test
    @DisplayName("complete and fragment writers start with the documented bytes")
    void createsHeadersAndFragments() {
        final UncheckedModuleWriter module = UncheckedModuleWriter.create();
        final UncheckedModuleWriter fragment = UncheckedModuleWriter.fragment();

        assertAll(
                () -> assertThat(HexFormat.of().formatHex(module.toBytes()))
                        .isEqualTo("0061736d01000000"),
                () -> assertThat(module.size()).isEqualTo(8),
                () -> assertThat(module).hasToString("UncheckedModuleWriter[size=8]"),
                () -> assertThat(fragment.toBytes()).isEmpty(),
                () -> assertThat(fragment.size()).isZero());
    }

    @Test
    @DisplayName("writes sections, raw bytes, names and unsigned values literally")
    void writesEveryForm() {
        final byte[] payload = {(byte) 0xAA, (byte) 0xBB};
        final UncheckedModuleWriter writer = UncheckedModuleWriter.fragment()
                .u8(0xFF)
                .u32(0)
                .u32(127)
                .u32(128)
                .u32(4_294_967_295L)
                .u32Padded(0, 5)
                .name("A" + Character.toString(0) + Character.toString(0) + "2")
                .section(10, payload)
                .raw(new byte[]{1, 2});
        payload[0] = 0;

        assertThat(HexFormat.of().formatHex(writer.toBytes())).isEqualTo(
                "ff007f8001ffffffff0f808080800004410000320a02aabb0102");
    }

    @Test
    @DisplayName("section lengths use minimal two-byte LEB128 when needed")
    void writesLongSectionSize() {
        final byte[] payload = new byte[200];
        final byte[] bytes = UncheckedModuleWriter.fragment().section(10, payload).toBytes();

        assertAll(
                () -> assertThat(bytes).hasSize(203),
                () -> assertThat(bytes[0]).isEqualTo((byte) 10),
                () -> assertThat(bytes[1]).isEqualTo((byte) 0xC8),
                () -> assertThat(bytes[2]).isEqualTo((byte) 0x01));
    }

    @Test
    @DisplayName("rejects out-of-range integers, lengths, identifiers and section ids")
    void rejectsInvalidScalars() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u8(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u8(256)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u32(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u32(4_294_967_296L)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u32Padded(128, 1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u32Padded(0, 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().u32Padded(0, 6)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().section(256, new byte[0])),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().name("a\uD800")));
    }

    @Test
    @DisplayName("copies returned bytes and remains usable after snapshots")
    void copiesAndRemainsUsable() {
        final UncheckedModuleWriter writer = UncheckedModuleWriter.fragment().u8(1);
        final byte[] first = writer.toBytes();
        first[0] = 9;
        writer.raw(new byte[0]).u8(2);

        assertAll(
                () -> assertThat(writer.toBytes()).containsExactly(1, 2),
                () -> assertThat(writer.size()).isEqualTo(2),
                () -> assertThat(writer).hasToString("UncheckedModuleWriter[size=2]"));
    }

    @Test
    @DisplayName("rejects null byte arrays and names")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().section(0, null)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().raw(null))
                        .withMessage("bytes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> UncheckedModuleWriter.fragment().name(null)));
    }
}

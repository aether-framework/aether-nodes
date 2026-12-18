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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies atomic byte-sink writes, exact encodings, growth and copying.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ByteSinkTest {

    @Test
    @DisplayName("integer writers emit exact WebAssembly encodings")
    void writesIntegerEncodings() {
        assertAll(
                () -> assertThat(new ByteSink().u8(255).toByteArray()).containsExactly(bytes(0xFF)),
                () -> assertThat(new ByteSink().u32(624_485).toByteArray())
                        .containsExactly(bytes(0xE5, 0x8E, 0x26)),
                () -> assertThat(new ByteSink().u64(-1L).toByteArray())
                        .containsExactly(bytes(0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0x01)),
                () -> assertThat(new ByteSink().s32(Integer.MIN_VALUE).toByteArray())
                        .containsExactly(bytes(0x80, 0x80, 0x80, 0x80, 0x78)),
                () -> assertThat(new ByteSink().s33(64).toByteArray()).containsExactly(bytes(0xC0, 0x00)),
                () -> assertThat(new ByteSink().s33(0x70).toByteArray()).containsExactly(bytes(0xF0, 0x00)),
                () -> assertThat(new ByteSink().s64(Long.MIN_VALUE).toByteArray())
                        .containsExactly(bytes(0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x80, 0x7F)));
    }

    @Test
    @DisplayName("floating-point raw bits remain verbatim and little-endian")
    void writesRawFloatingPointBits() {
        assertAll(
                () -> assertThat(new ByteSink().f32Bits(0x7F80_0001).toByteArray())
                        .containsExactly(bytes(0x01, 0x00, 0x80, 0x7F)),
                () -> assertThat(new ByteSink().f64Bits(0x7FF0_0000_0000_0001L).toByteArray())
                        .containsExactly(bytes(0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0xF0, 0x7F)));
    }

    @Test
    @DisplayName("byte and vector writers preserve exact source ranges")
    void writesBytesAndVectors() {
        final ByteSink sink = new ByteSink(0);
        final byte[] source = bytes(0x10, 0x20, 0x30, 0x40);

        sink.bytes(source, 1, 2).bytes(bytes(0x50)).sizedBytes(bytes(0x60, 0x70));

        assertThat(sink.toByteArray()).containsExactly(bytes(0x20, 0x30, 0x50, 0x02, 0x60, 0x70));
        assertThat(new ByteSink().sizedBytes(new byte[0]).toByteArray()).containsExactly(bytes(0x00));
    }

    @Test
    @DisplayName("names use strict UTF-8 after an unsigned byte length")
    void writesNames() {
        assertAll(
                () -> assertThat(new ByteSink().name("").toByteArray()).containsExactly(bytes(0x00)),
                () -> assertThat(new ByteSink().name("A").toByteArray()).containsExactly(bytes(0x01, 0x41)),
                () -> assertThat(new ByteSink().name("𝄞").toByteArray())
                        .containsExactly(bytes(0x04, 0xF0, 0x9D, 0x84, 0x9E)),
                () -> assertThat(new ByteSink().name("\u0000").toByteArray()).containsExactly(bytes(0x01, 0x00)),
                () -> assertThat(new ByteSink().name("﻿").toByteArray())
                        .containsExactly(bytes(0x03, 0xEF, 0xBB, 0xBF)));
    }

    @Test
    @DisplayName("rejected scalar writes leave existing bytes unchanged")
    void rejectsRangesAtomically() {
        final ByteSink sink = new ByteSink().u8(0x55);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.u8(-1)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.u8(256)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.u32(-1)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.u32(0x1_0000_0000L)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.s33(-0x1_0000_0001L)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.s33(0x1_0000_0000L)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> sink.name("a\uD800")),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x55)));
    }

    @Test
    @DisplayName("geometric growth keeps ten thousand appended bytes intact")
    void growsWithoutLosingBytes() {
        final ByteSink sink = new ByteSink();
        final byte[] expected = new byte[10_000];
        for (int index = 0; index < expected.length; index++) {
            final int value = index & 0xFF;
            sink.u8(value);
            expected[index] = (byte) value;
        }

        assertAll(
                () -> assertThat(sink.size()).isEqualTo(10_000),
                () -> assertThat(sink.toByteArray()).containsExactly(expected));
    }

    @Test
    @DisplayName("append supports another sink and the sink itself")
    void appendsSinkContent() {
        final ByteSink other = new ByteSink().bytes(bytes(0x01, 0x02));
        final ByteSink sink = new ByteSink().u8(0x03).append(other);

        sink.append(sink);

        assertAll(
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x03, 0x01, 0x02, 0x03, 0x01, 0x02)),
                () -> assertThat(other.toByteArray()).containsExactly(bytes(0x01, 0x02)));
    }

    @Test
    @DisplayName("copying honours its offset and validates the whole destination first")
    void copiesToTargetRange() {
        final ByteSink sink = new ByteSink().bytes(bytes(0x01, 0x02, 0x03));
        final byte[] target = bytes(0x55, 0x55, 0x55, 0x55, 0x55);
        sink.copyTo(target, 1);

        assertAll(
                () -> assertThat(target).containsExactly(bytes(0x55, 0x01, 0x02, 0x03, 0x55)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> sink.copyTo(bytes(0x55, 0x55), 0)));
    }

    @Test
    @DisplayName("clear resets size while retaining a reusable sink")
    void clearsForReuse() {
        final ByteSink sink = new ByteSink().bytes(bytes(0x01, 0x02, 0x03));

        sink.clear();
        sink.u8(0x7F);

        assertAll(
                () -> assertThat(sink.size()).isEqualTo(1),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x7F)),
                () -> assertThat(sink.toString()).isEqualTo("ByteSink[size=1]"));
    }

    @Test
    @DisplayName("constructor and reference arguments reject API misuse")
    @SuppressWarnings("NullAway")
    void rejectsMisuse() {
        final ByteSink sink = new ByteSink();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ByteSink(-1)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new ByteSink(ByteSink.MAX_SIZE + 1)),
                () -> assertThatNullPointerException().isThrownBy(() -> sink.bytes(null)).withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> sink.sizedBytes(null)).withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> sink.append(null)).withMessage("other"),
                () -> assertThatNullPointerException().isThrownBy(() -> sink.name(null)).withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> sink.copyTo(null, 0)).withMessage("target"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> sink.bytes(new byte[2], 1, 2)));
    }

    @Test
    @DisplayName("toByteArray returns independent exact-size copies")
    void returnsIndependentCopies() {
        final ByteSink sink = new ByteSink().bytes(bytes(0x01, 0x02));
        final byte[] first = sink.toByteArray();
        final byte[] second = sink.toByteArray();
        Arrays.fill(first, (byte) 0);

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(second).containsExactly(bytes(0x01, 0x02)),
                () -> assertThat(sink.toByteArray()).containsExactly(bytes(0x01, 0x02)));
    }

    /**
     * Converts unsigned byte literals to a byte array.
     *
     * @param values values from zero through 255
     * @return a new byte array containing the low eight bits of each value
     */
    @NotNull
    private static byte[] bytes(final int @NotNull ... values) {
        final byte[] result = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = (byte) values[index];
        }
        return result;
    }
}

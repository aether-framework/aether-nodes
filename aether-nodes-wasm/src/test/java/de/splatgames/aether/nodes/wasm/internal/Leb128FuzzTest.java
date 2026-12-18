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

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes bounded LEB128 decoding with status and round-trip invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class Leb128FuzzTest {

    @FuzzTest
    void decodeNeverThrows(@NotNull final byte[] data) {
        check(data);
    }

    @Test
    @DisplayName("committed LEB128 seeds reach valid, unused, excessive and truncated shapes")
    void seedsReachTheirShapes() throws IOException {
        assertAll(
                () -> assertSeed("s32-unused", Leb128.Status.UNUSED_BITS),
                () -> assertSeed("u32-padded", Leb128.Status.OK),
                () -> assertSeed("u32-too-long", Leb128.Status.TOO_LONG),
                () -> assertSeed("u64-max", Leb128.Status.OK),
                () -> assertSeed("u64-unused", Leb128.Status.UNUSED_BITS),
                () -> assertSeed("s64-unused", Leb128.Status.UNUSED_BITS),
                () -> assertSeed("s33-min", Leb128.Status.OK),
                () -> assertSeed("s33-unused", Leb128.Status.UNUSED_BITS),
                () -> assertSeed("u32-truncated", Leb128.Status.TRUNCATED));
    }

    /**
     * Checks the invariants for one raw fuzzer input.
     *
     * @param data the selector byte followed by a candidate LEB128 field
     */
    private static void check(@NotNull final byte[] data) {
        final Leb128.Format[] formats = Leb128.Format.values();
        final int offset = data.length == 0 ? 0 : 1;
        final Leb128.Format format = formats[data.length == 0 ? 0 : (data[0] & 0xFF) % formats.length];
        final int available = data.length - offset;
        final Leb128.Decoded decoded = Leb128.decode(data, offset, data.length, format);

        assertThat(decoded.length()).isBetween(0, Math.min(format.maxBytes(), available));
        if (decoded.status() != Leb128.Status.OK) {
            assertThat(decoded.value()).isZero();
            return;
        }

        assertThat(format.contains(decoded.value())).isTrue();
        final int minimalLength = format.signed()
                ? Leb128.signedLength(decoded.value())
                : Leb128.unsignedLength(decoded.value());
        final byte[] minimal = new byte[minimalLength];
        if (format.signed()) {
            Leb128.writeSigned(decoded.value(), minimal, 0);
        } else {
            Leb128.writeUnsigned(decoded.value(), minimal, 0);
        }
        assertAll(
                () -> assertThat(minimalLength).isLessThanOrEqualTo(decoded.length()),
                () -> assertThat(Leb128.decode(minimal, 0, minimal.length, format))
                        .isEqualTo(new Leb128.Decoded(decoded.value(), minimalLength, Leb128.Status.OK)));
    }

    /**
     * Reads and verifies one committed regression seed.
     *
     * @param name the resource file name
     * @param expected the intended status
     * @throws IOException if the committed resource cannot be read
     */
    private static void assertSeed(@NotNull final String name, @NotNull final Leb128.Status expected)
            throws IOException {
        final byte[] data = readSeed(name);
        check(data);
        final Leb128.Format[] formats = Leb128.Format.values();
        final Leb128.Format format = formats[(data[0] & 0xFF) % formats.length];
        assertThat(Leb128.decode(data, 1, data.length, format).status()).isSameAs(expected);
    }

    /**
     * Loads one seed from the Jazzer regression corpus.
     *
     * @param name the seed file name
     * @return the exact committed bytes
     * @throws IOException if the resource is absent or cannot be read
     */
    @NotNull
    private static byte[] readSeed(@NotNull final String name) throws IOException {
        final String path = "/de/splatgames/aether/nodes/wasm/internal/"
                + "Leb128FuzzTestInputs/decodeNeverThrows/" + name;
        try (final InputStream input = Leb128FuzzTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing seed resource " + path);
            }
            return input.readAllBytes();
        }
    }
}

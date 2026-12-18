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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies SHA-256 values, canonical forms, file streaming, and ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DigestTest {

    @Test
    @DisplayName("the SHA-256 abc vector decodes into four big-endian words")
    void hashesKnownVectorIntoWords() {
        final Digest digest = Digest.of("abc".getBytes(StandardCharsets.UTF_8));
        assertAll(
                () -> assertThat(digest.w0()).isEqualTo(0xba7816bf8f01cfeaL),
                () -> assertThat(digest.w1()).isEqualTo(0x414140de5dae2223L),
                () -> assertThat(digest.w2()).isEqualTo(0xb00361a396177a9cL),
                () -> assertThat(digest.w3()).isEqualTo(0xb410ff61f20015adL),
                () -> assertThat(digest.toHex())
                        .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"),
                () -> assertThat(digest.toString())
                        .isEqualTo("sha256:ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
    }

    @Test
    @DisplayName("empty input has the standard SHA-256 digest")
    void hashesEmptyInput() {
        assertThat(Digest.of(new byte[0]).toHex())
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    @Test
    @DisplayName("byte and hexadecimal encodings round-trip without sharing arrays")
    void roundTripsCanonicalEncodings() {
        final Digest digest = Digest.parseHex(
                "0123456789abcdef0000000000000000ffffffffffffffff8000000000000000");
        final byte[] bytes = digest.toBytes();
        final Digest decoded = Digest.fromBytes(bytes);
        bytes[0] = 0;
        assertAll(
                () -> assertThat(decoded).isEqualTo(digest),
                () -> assertThat(digest.toHex())
                        .isEqualTo("0123456789abcdef0000000000000000ffffffffffffffff8000000000000000"),
                () -> assertThat(digest.toBytes()[0]).isEqualTo((byte) 0x01));
    }

    @Test
    @DisplayName("canonical parsing rejects wrong length, upper case, and non-hex text")
    void rejectsNonCanonicalHex() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Digest.parseHex("a".repeat(63)))
                        .withMessageContaining("64"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Digest.parseHex("A" + "0".repeat(63)))
                        .withMessageContaining("index 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Digest.parseHex("g" + "0".repeat(63)))
                        .withMessageContaining("index 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Digest.fromBytes(new byte[31]))
                        .withMessageContaining("32"));
    }

    @Test
    @DisplayName("file hashing crosses several 64 KiB chunks")
    void hashesFileInChunks(@NotNull @TempDir final Path directory) throws IOException {
        final byte[] bytes = new byte[200_000];
        for (int index = 0; index < bytes.length; index++) {
            bytes[index] = (byte) (index * 31);
        }
        final Path file = directory.resolve("input.bin");
        Files.write(file, bytes);
        assertThat(Digest.ofFile(file)).isEqualTo(Digest.of(bytes));
    }

    @Test
    @DisplayName("file hashing observes a pre-cancelled token before reading")
    void observesCancellation(@NotNull @TempDir final Path directory) throws IOException {
        final Path file = Files.write(directory.resolve("input.bin"), new byte[]{1, 2, 3});
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> Digest.ofFile(file, source.token())).isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("unsigned comparison matches canonical hexadecimal order")
    void comparesWordsUnsigned() {
        final Digest low = new Digest(0x7fffffffffffffffL, 0L, 0L, 0L);
        final Digest high = new Digest(0x8000000000000000L, 0L, 0L, 0L);
        assertAll(
                () -> assertThat(low.compareTo(high)).isNegative(),
                () -> assertThat(high.compareTo(low)).isPositive(),
                () -> assertThat(low.toHex().compareTo(high.toHex())).isNegative(),
                () -> assertThat(low.compareTo(new Digest(low.w0(), low.w1(), low.w2(), low.w3()))).isZero());
    }

    @Test
    @DisplayName("hash codes remain distributed when only the final word differs")
    void distributesHashCodes() {
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 1_000; index++) {
            hashes.add(new Digest(1L, 2L, 3L, index).hashCode());
        }
        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }

    @Test
    @DisplayName("reference inputs are rejected by name")
    void rejectsNullInputs() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Digest.of(null)).withMessage("bytes"),
                () -> assertThatNullPointerException().isThrownBy(() -> Digest.fromBytes(null)).withMessage("sha256"),
                () -> assertThatNullPointerException().isThrownBy(() -> Digest.parseHex(null)).withMessage("hex"),
                () -> assertThatNullPointerException().isThrownBy(() -> Digest.ofFile(null)).withMessage("file"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Digest.ofFile(Path.of("x"), null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Digest(0L, 0L, 0L, 0L).compareTo(null))
                        .withMessage("other"));
    }
}

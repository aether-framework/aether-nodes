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

package de.splatgames.aether.nodes.process.exec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies standard-input source factories and defensive byte copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StdinTest {

    @Test
    @DisplayName("empty input is shared and file input preserves its path")
    void createsEmptyAndFileSources() {
        final Path file = Path.of("input.bin");
        assertAll(
                () -> assertThat(Stdin.empty()).isSameAs(Stdin.Empty.INSTANCE),
                () -> assertThat(Stdin.fromFile(file)).isEqualTo(new Stdin.FromFile(file)),
                () -> assertThatNullPointerException().isThrownBy(() -> Stdin.fromFile(null))
                        .withMessage("file"));
    }

    @Test
    @DisplayName("byte input copies both the source and returned arrays")
    void copiesByteArrays() {
        final byte[] source = {1, 2, 3};
        final Stdin.Bytes input = (Stdin.Bytes) Stdin.of(source);
        source[0] = 9;
        final byte[] returned = input.bytes();
        returned[1] = 9;
        assertAll(
                () -> assertThat(input.bytes()).containsExactly(1, 2, 3),
                () -> assertThat(input.length()).isEqualTo(3),
                () -> assertThat(input.toString()).isEqualTo("Stdin.Bytes[length=3]"),
                () -> assertThat(Stdin.of(new byte[] {1})).isNotEqualTo(Stdin.of(new byte[] {1})),
                () -> assertThatNullPointerException().isThrownBy(() -> Stdin.of(null))
                        .withMessage("bytes"));
    }

    @Test
    @DisplayName("UTF-8 input uses explicit multibyte encoding")
    void encodesUtf8() {
        final Stdin.Bytes input = (Stdin.Bytes) Stdin.utf8("héllo\n");
        assertThat(input.bytes()).containsExactly(0x68, 0xc3, 0xa9, 0x6c, 0x6c, 0x6f, 0x0a);
    }
}

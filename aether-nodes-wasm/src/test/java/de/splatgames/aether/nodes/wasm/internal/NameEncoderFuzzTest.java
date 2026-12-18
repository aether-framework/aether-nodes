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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes strict UTF-8 name decoding with canonical re-encoding as the oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NameEncoderFuzzTest {

    @FuzzTest
    void decodeNeverThrows(@NotNull final byte[] data) {
        final String decoded = check(data);
        if (decoded != null) {
            assertThat(NameEncoder.encode(decoded)).containsExactly(data);
        }
    }

    @Test
    @DisplayName("committed UTF-8 seeds reach malformed, scalar and byte-order-mark shapes")
    void seedsReachTheirShapes() throws IOException {
        assertAll(
                () -> assertThat(check(readSeed("malformed-two-byte"))).isNull(),
                () -> assertThat(check(readSeed("cesu-surrogate"))).isNull(),
                () -> assertThat(check(readSeed("maximum-scalar"))).isEqualTo("􏿿"),
                () -> assertThat(check(readSeed("bom-and-ascii"))).isEqualTo("﻿a"));
    }

    /**
     * Decodes one raw fuzzer input without interpreting malformed content as an exception.
     *
     * @param data the candidate UTF-8 bytes
     * @return the decoded name, or {@code null} for malformed UTF-8
     */
    @Nullable
    private static String check(@NotNull final byte[] data) {
        return NameEncoder.decode(data, 0, data.length);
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
                + "NameEncoderFuzzTestInputs/decodeNeverThrows/" + name;
        try (final InputStream input = NameEncoderFuzzTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing seed resource " + path);
            }
            return input.readAllBytes();
        }
    }
}

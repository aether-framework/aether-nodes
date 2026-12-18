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

package de.splatgames.aether.nodes.maven.plugin;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonValue;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes fork wire decoding and heap-size parsing with round-trip invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ForkWireFuzzTest {

    @FuzzTest
    void requestDecodesOrRejects(@NotNull final byte[] data) {
        final JsonValue value = parse(data);
        if (value == null) {
            return;
        }
        try {
            final ForkedDriverRequest request = ForkWire.REQUEST.decode(value);
            assertThat(ForkWire.REQUEST.decode(ForkWire.REQUEST.encode(request))).isEqualTo(request);
        } catch (final JsonDecodeException _) {
            // Rejection is the codec contract for a parsed value with the wrong request shape.
        }
    }

    @FuzzTest
    void responseDecodesOrRejects(@NotNull final byte[] data) {
        final JsonValue value = parse(data);
        if (value == null) {
            return;
        }
        try {
            final ForkedDriverResponse response = ForkWire.RESPONSE.decode(value);
            assertThat(ForkWire.RESPONSE.decode(ForkWire.RESPONSE.encode(response))).isEqualTo(response);
        } catch (final JsonDecodeException _) {
            // Rejection is the codec contract for a parsed value with the wrong response shape.
        }
    }

    @FuzzTest
    void heapParsesOrRejects(@NotNull final byte[] data) {
        final String text = new String(data, StandardCharsets.UTF_8);
        try {
            assertThat(ForkHeap.parse(text)).isGreaterThanOrEqualTo(16_777_216L);
        } catch (final IllegalArgumentException failure) {
            assertThat(failure).hasMessageStartingWith("invalid forkHeap \"");
        }
    }

    @Test
    @DisplayName("valid corpus seeds reach their intended request, response, and heap shapes")
    void validSeedsReachIntendedShapes() throws Exception {
        final JsonValue requestValue = Json.readUtf8(seed("requestDecodesOrRejects/valid")).valueOrThrow();
        final JsonValue responseValue = Json.readUtf8(seed("responseDecodesOrRejects/valid")).valueOrThrow();
        final String heap = new String(seed("heapParsesOrRejects/valid"), StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(ForkWire.REQUEST.decode(requestValue).language()).isEqualTo("calc"),
                () -> assertThat(ForkWire.RESPONSE.decode(responseValue).units()).isEqualTo(1),
                () -> assertThat(ForkHeap.parse(heap)).isEqualTo(536_870_912L));
    }

    /**
     * Parses UTF-8 JSON, returning {@code null} for malformed JSON input.
     *
     * @param data raw fuzz bytes
     * @return parsed value, or {@code null} when syntax or UTF-8 decoding fails
     */
    @Nullable
    private static JsonValue parse(@NotNull final byte[] data) {
        try {
            return Json.readUtf8(data).valueOrThrow();
        } catch (final DiagnosticException _) {
            return null;
        }
    }

    /**
     * Reads one committed seed from the method-specific Jazzer corpus directory.
     *
     * @param relativePath method directory and seed name
     * @return exact seed bytes
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String relativePath) throws IOException {
        final String resource = "/de/splatgames/aether/nodes/maven/plugin/ForkWireFuzzTestInputs/" + relativePath;
        try (InputStream input = Objects.requireNonNull(
                ForkWireFuzzTest.class.getResourceAsStream(resource),
                resource)) {
            return input.readAllBytes();
        }
    }
}

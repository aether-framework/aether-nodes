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

package de.splatgames.aether.nodes.json;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies strict incremental UTF-8 decoding, decoded limits, offsets, and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonReadUtf8Test {

    @Test
    @DisplayName("UTF-8 facade overloads reject every null reference argument")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        final byte[] bytes = {0x31};
        final JsonLimits limits = JsonLimits.defaults();
        assertThatNullPointerException().isThrownBy(() -> Json.readUtf8((byte[]) null)).withMessage("bytes");
        assertThatNullPointerException().isThrownBy(() -> Json.readUtf8(null, limits)).withMessage("bytes");
        assertThatNullPointerException().isThrownBy(() -> Json.readUtf8(bytes, null)).withMessage("limits");
        assertThatNullPointerException()
                .isThrownBy(() -> Json.readUtf8(null, limits, Cancellation.NONE))
                .withMessage("bytes");
        assertThatNullPointerException()
                .isThrownBy(() -> Json.readUtf8(bytes, limits, null))
                .withMessage("cancellation");
    }

    @Test
    @DisplayName("decodes valid multibyte content and rejects a UTF-8 byte-order mark as JSON syntax")
    void decodesValidUtf8AndRejectsBom() {
        final JsonParseResult valid = Json.readUtf8("\"é😀\"".getBytes(StandardCharsets.UTF_8));
        final JsonParseResult bom = Json.readUtf8(new byte[] {(byte) 0xef, (byte) 0xbb, (byte) 0xbf, 0x7b, 0x7d});
        assertAll(
                () -> assertThat(valid.value()).isEqualTo(new JsonString("é😀")),
                () -> assertThat(bom.error().code()).isSameAs(JsonCodes.UNEXPECTED_CHARACTER),
                () -> assertThat(bom.error().offset()).isZero());
    }

    @Test
    @DisplayName("reports malformed, surrogate, overlong, out-of-range, and truncated sequences at byte offsets")
    void reportsMalformedSequences() {
        assertMalformed(new byte[] {0x7b, 0x22, 0x61, 0x22, 0x3a, 0x22, (byte) 0xc3, 0x28, 0x22, 0x7d}, 6, 6);
        assertMalformed(new byte[] {0x22, (byte) 0xed, (byte) 0xa0, (byte) 0x80, 0x22}, 1, 1);
        assertMalformed(new byte[] {0x22, (byte) 0xc0, (byte) 0xaf, 0x22}, 1, 1);
        assertMalformed(new byte[] {0x22, (byte) 0xf4, (byte) 0x90, (byte) 0x80, (byte) 0x80, 0x22}, 1, 1);
        assertMalformed(new byte[] {0x22, (byte) 0xe2, (byte) 0x82}, 1, 1);
    }

    @Test
    @DisplayName("enforces decoded UTF-16 length rather than encoded byte count")
    void enforcesDecodedLength() {
        final byte[] text = "\"é\"".getBytes(StandardCharsets.UTF_8);
        final JsonParseResult tooLong = Json.readUtf8(text, JsonLimits.defaults().withMaxLength(2));
        final JsonParseResult exact = Json.readUtf8(text, JsonLimits.defaults().withMaxLength(3));
        assertAll(
                () -> assertThat(tooLong.error().code()).isSameAs(JsonCodes.LENGTH_LIMIT),
                () -> assertThat(tooLong.error().offset()).isEqualTo(2),
                () -> assertThat(exact.value()).isEqualTo(new JsonString("é")));
    }

    @Test
    @DisplayName("anchors an overflowing surrogate-pair payload at the exact UTF-16 length bound")
    void anchorsOverflowAtUtf16Limit() {
        final JsonParseResult result = Json.readUtf8(
                "\"😀\"".getBytes(StandardCharsets.UTF_8), JsonLimits.defaults().withMaxLength(2));
        final JsonSyntaxException exception = catchThrowableOfType(JsonSyntaxException.class, result::valueOrThrow);
        assertAll(
                () -> assertThat(result.error().code()).isSameAs(JsonCodes.LENGTH_LIMIT),
                () -> assertThat(result.error().offset()).isEqualTo(2),
                () -> assertThat(exception.getMessage()).isEqualTo(
                        "<json>:1:2: error[AN0927]: JSON text exceeds the limit of 2 characters"));
    }

    @Test
    @DisplayName("preserves a four-byte sequence straddling the one-MiB decode boundary")
    void decodesSequenceAcrossSliceBoundary() {
        final String text = '"' + "a".repeat(1_048_573) + "😀\"";
        final JsonString value = (JsonString) Json.readUtf8(text.getBytes(StandardCharsets.UTF_8)).valueOrThrow();
        assertAll(
                () -> assertThat(value.value()).hasSize(1_048_575),
                () -> assertThat(value.value()).endsWith("😀"));
    }

    @Test
    @DisplayName("reports a malformed sequence beginning exactly at the one-MiB boundary")
    void reportsMalformedAtSliceBoundary() {
        final byte[] bytes = new byte[1_048_579];
        bytes[0] = '"';
        Arrays.fill(bytes, 1, 1_048_576, (byte) 'a');
        bytes[1_048_576] = (byte) 0xc3;
        bytes[1_048_577] = '(';
        bytes[1_048_578] = '"';
        assertMalformed(bytes, 1_048_576, 1_048_576);
    }

    @Test
    @DisplayName("cancellation before the second decode slice propagates without a parse result")
    void cancelsBetweenSlices() {
        final byte[] bytes = ('"' + "a".repeat(3 * 1_048_576) + '"').getBytes(StandardCharsets.UTF_8);
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;
        assertThatExceptionOfType(CancelledException.class)
                .isThrownBy(() -> Json.readUtf8(bytes, JsonLimits.defaults(), cancellation));
        assertThat(polls).hasValue(2);
    }

    /**
     * Asserts one malformed byte sequence's code, UTF-16 offset, and byte message.
     *
     * @param bytes malformed input
     * @param byteOffset expected sequence-start byte offset
     * @param characterOffset expected decoded UTF-16 prefix length
     */
    private static void assertMalformed(@NotNull final byte @NotNull [] bytes,
            final int byteOffset,
            final int characterOffset) {
        final JsonError error = Json.readUtf8(bytes).error();
        assertAll(
                () -> assertThat(error).isNotNull(),
                () -> assertThat(error.code()).isSameAs(JsonCodes.MALFORMED_UTF8),
                () -> assertThat(error.offset()).isEqualTo(characterOffset),
                () -> assertThat(error.message().toPlainString())
                        .isEqualTo("malformed UTF-8 in JSON input at byte " + byteOffset));
    }
}

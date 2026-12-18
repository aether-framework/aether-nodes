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
import de.splatgames.aether.nodes.control.CancellationSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pull-token order, accessors, peeking, skipping, errors, and cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonReaderTest {

    @Test
    @DisplayName("returns the exact token, offset, and depth sequence for nested content")
    void returnsExactTokenSequence() {
        final JsonReader reader = JsonReader.of("{\"a\":[1,\"x\",true,null],\"b\":{}}");
        final List<JsonToken> tokens = new ArrayList<>();
        final List<Integer> offsets = new ArrayList<>();
        final List<Integer> depths = new ArrayList<>();
        while (true) {
            final JsonToken token = reader.next();
            tokens.add(token);
            offsets.add(reader.offset());
            depths.add(reader.depth());
            if (token == JsonToken.END) {
                break;
            }
        }
        assertAll(
                () -> assertThat(tokens).containsExactly(
                        JsonToken.BEGIN_OBJECT, JsonToken.NAME, JsonToken.BEGIN_ARRAY, JsonToken.NUMBER,
                        JsonToken.STRING, JsonToken.TRUE, JsonToken.NULL, JsonToken.END_ARRAY, JsonToken.NAME,
                        JsonToken.BEGIN_OBJECT, JsonToken.END_OBJECT, JsonToken.END_OBJECT, JsonToken.END),
                () -> assertThat(offsets).containsExactly(0, 1, 5, 6, 8, 12, 17, 21, 23, 27, 28, 29, 30),
                () -> assertThat(depths).containsExactly(1, 1, 2, 2, 2, 2, 2, 1, 1, 2, 1, 0, 0),
                () -> assertThat(reader.next()).isSameAs(JsonToken.END));
    }

    @Test
    @DisplayName("peek caches a token without changing current accessors or offset")
    void peeksWithoutConsumption() {
        final JsonReader reader = JsonReader.of("[\"x\"]");
        assertThat(reader.next()).isSameAs(JsonToken.BEGIN_ARRAY);
        final int offset = reader.offset();
        assertThat(reader.peek()).isSameAs(JsonToken.STRING);
        assertAll(
                () -> assertThat(reader.offset()).isEqualTo(offset),
                () -> assertThat(reader.toString()).isEqualTo("JsonReader[offset=0, depth=1, token=BEGIN_ARRAY]"),
                () -> assertThat(reader.next()).isSameAs(JsonToken.STRING),
                () -> assertThat(reader.stringValue()).isSameAs(reader.stringValue()));
    }

    @Test
    @DisplayName("payload accessors reject the wrong current token with its actual name")
    void rejectsWrongAccessor() {
        final JsonReader reader = JsonReader.of("\"x\"");
        assertThat(reader.next()).isSameAs(JsonToken.STRING);
        assertThatIllegalStateException().isThrownBy(reader::name)
                .withMessage("name() requires the current token NAME, but it is STRING");
        assertThatIllegalStateException().isThrownBy(reader::numberValue)
                .withMessage("numberValue() requires the current token NUMBER, but it is STRING");
    }

    @Test
    @DisplayName("skipValue skips a name and complete nested value then resumes at its sibling")
    void skipsNestedMemberValue() {
        final JsonReader reader = JsonReader.of("{\"a\":{\"b\":[1,2]},\"c\":3}");
        assertThat(reader.next()).isSameAs(JsonToken.BEGIN_OBJECT);
        reader.skipValue();
        assertThat(reader.next()).isSameAs(JsonToken.NAME);
        assertThat(reader.name()).isEqualTo("c");
        assertThatIllegalStateException().isThrownBy(reader::stringValue);
    }

    @Test
    @DisplayName("skipValue fully validates duplicate names and invalid escapes")
    void validatesSkippedValues() {
        final JsonReader duplicate = JsonReader.of("[{\"a\":1,\"a\":2}]");
        assertThat(duplicate.next()).isSameAs(JsonToken.BEGIN_ARRAY);
        duplicate.skipValue();
        assertThat(duplicate.peek()).isSameAs(JsonToken.ERROR);
        assertThat(duplicate.error().code()).isSameAs(JsonCodes.DUPLICATE_NAME);

        final JsonReader escape = JsonReader.of("[\"\\x\"]");
        assertThat(escape.next()).isSameAs(JsonToken.BEGIN_ARRAY);
        escape.skipValue();
        assertThat(escape.peek()).isSameAs(JsonToken.ERROR);
        assertThat(escape.error().code()).isSameAs(JsonCodes.INVALID_ESCAPE);
    }

    @Test
    @DisplayName("skipValue rejects positions before closing or document-end tokens")
    void rejectsSkippingWithoutValue() {
        final JsonReader reader = JsonReader.of("[]");
        assertThat(reader.next()).isSameAs(JsonToken.BEGIN_ARRAY);
        assertThatIllegalStateException().isThrownBy(reader::skipValue)
                .withMessage("no value to skip before END_ARRAY");
    }

    @Test
    @DisplayName("errors and end are terminal and preserve the first error identity")
    void repeatsTerminalTokens() {
        final JsonReader reader = JsonReader.of("[");
        assertThat(reader.next()).isSameAs(JsonToken.BEGIN_ARRAY);
        assertThat(reader.next()).isSameAs(JsonToken.ERROR);
        final JsonError error = reader.error();
        assertAll(
                () -> assertThat(reader.next()).isSameAs(JsonToken.ERROR),
                () -> assertThat(reader.peek()).isSameAs(JsonToken.ERROR),
                () -> assertThat(reader.error()).isSameAs(error));
    }

    @Test
    @DisplayName("polls cancellation first and at exact 65536-unit scan intervals")
    void pollsCancellationAtBoundedIntervals() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 3;
        final JsonReader reader = JsonReader.of(
                '"' + "a".repeat(300_000) + '"',
                JsonLimits.defaults(),
                cancellation);
        assertThatExceptionOfType(CancelledException.class).isThrownBy(reader::next);
        assertThat(polls).hasValue(3);
        assertThatIllegalStateException().isThrownBy(reader::next).withMessage("the reader was cancelled");
        assertThatIllegalStateException().isThrownBy(reader::peek).withMessage("the reader was cancelled");
        assertThatIllegalStateException().isThrownBy(reader::skipValue).withMessage("the reader was cancelled");
        assertThatIllegalStateException().isThrownBy(reader::name).withMessage("the reader was cancelled");
        assertThatIllegalStateException().isThrownBy(reader::stringValue).withMessage("the reader was cancelled");
        assertThatIllegalStateException().isThrownBy(reader::numberValue).withMessage("the reader was cancelled");
        assertAll(
                () -> assertThat(reader.error()).isNull(),
                () -> assertThat(reader.offset()).isZero(),
                () -> assertThat(reader.depth()).isZero(),
                () -> assertThat(reader.limits()).isSameAs(JsonLimits.defaults()),
                () -> assertThat(reader.toString()).isEqualTo("JsonReader[offset=0, depth=0, token=NONE]"));
    }

    @Test
    @DisplayName("already-cancelled sources abort before scanning and factories reject nulls")
    void rejectsCancellationAndNullArguments() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final JsonReader reader = JsonReader.of("1", JsonLimits.defaults(), source.token());
        assertThatExceptionOfType(CancelledException.class).isThrownBy(reader::peek);
        assertThatNullPointerException().isThrownBy(() -> JsonReader.of(null));
        assertThatNullPointerException().isThrownBy(() -> JsonReader.of("1", null));
        assertThatNullPointerException().isThrownBy(() -> JsonReader.of("1", JsonLimits.defaults(), null));
    }

    @Test
    @DisplayName("oversized text reports the length error on the first token without scanning")
    void rejectsOversizedTextOnFirstToken() {
        final JsonReader reader = JsonReader.of("xxxxxxxxxx", JsonLimits.defaults().withMaxLength(5));
        assertThat(reader.next()).isSameAs(JsonToken.ERROR);
        assertAll(
                () -> assertThat(reader.error().code()).isSameAs(JsonCodes.LENGTH_LIMIT),
                () -> assertThat(reader.error().offset()).isEqualTo(5));
    }
}

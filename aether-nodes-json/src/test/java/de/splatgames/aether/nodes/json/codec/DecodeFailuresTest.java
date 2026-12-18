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

package de.splatgames.aether.nodes.json.codec;

import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonString;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the shared bounded decode-failure vocabulary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DecodeFailuresTest {

    @Test
    @DisplayName("kind names cover all six JSON value kinds")
    void namesEveryJsonKind() {
        assertAll(
                () -> assertThat(DecodeFailures.kind(JsonObject.empty())).isEqualTo("an object"),
                () -> assertThat(DecodeFailures.kind(JsonArray.empty())).isEqualTo("an array"),
                () -> assertThat(DecodeFailures.kind(new JsonString("x"))).isEqualTo("a string"),
                () -> assertThat(DecodeFailures.kind(JsonNumber.of(1))).isEqualTo("a number"),
                () -> assertThat(DecodeFailures.kind(JsonBoolean.TRUE)).isEqualTo("a boolean"),
                () -> assertThat(DecodeFailures.kind(JsonNull.INSTANCE)).isEqualTo("null"));
    }

    @Test
    @DisplayName("mismatch and unexpected failures are root-relative with literal wording")
    void createsRootRelativeFailures() {
        final JsonDecodeException mismatch = DecodeFailures.mismatch("an integer", new JsonString("1"));
        final JsonDecodeException unexpected = DecodeFailures.unexpected("a finite number", "1e400");

        assertAll(
                () -> assertThat(mismatch.getMessage()).isEqualTo("expected an integer, found a string"),
                () -> assertThat(mismatch.path().isRoot()).isTrue(),
                () -> assertThat(unexpected.getMessage()).isEqualTo("expected a finite number, found 1e400"),
                () -> assertThat(unexpected.path().isRoot()).isTrue());
    }

    @Test
    @DisplayName("number display keeps 64 units and truncates 65 units to 61 plus dots")
    void boundsNumberLexemesAtSixtyFourUnits() {
        final JsonNumber sixtyFour = JsonNumber.parse(
                "1111111111111111111111111111111111111111111111111111111111111111");
        final JsonNumber sixtyFive = JsonNumber.parse(
                "11111111111111111111111111111111111111111111111111111111111111111");

        assertAll(
                () -> assertThat(DecodeFailures.shown(sixtyFour))
                        .isEqualTo("1111111111111111111111111111111111111111111111111111111111111111"),
                () -> assertThat(DecodeFailures.shown(sixtyFive))
                        .isEqualTo("1111111111111111111111111111111111111111111111111111111111111..."));
    }
}

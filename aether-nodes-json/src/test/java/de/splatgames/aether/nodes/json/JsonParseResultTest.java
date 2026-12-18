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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies success/failure accessors, fail-fast conversion, and bounded descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonParseResultTest {

    @Test
    @DisplayName("success exposes only its value and returns it from valueOrThrow")
    void exposesSuccess() {
        final JsonParseResult result = Json.read("1");
        assertAll(
                () -> assertThat(result.isSuccess()).isTrue(),
                () -> assertThat(result.value()).isEqualTo(JsonNumber.of(1)),
                () -> assertThat(result.error()).isNull(),
                () -> assertThat(result.valueOrThrow()).isSameAs(result.value()),
                () -> assertThat(result.toString()).isEqualTo("JsonParseResult[success]"));
    }

    @Test
    @DisplayName("failure exposes only its error and creates a fresh exception on every conversion")
    void exposesFailureAndCreatesFreshExceptions() {
        final JsonParseResult result = Json.read("[");
        final JsonSyntaxException first = catchThrowableOfType(JsonSyntaxException.class, result::valueOrThrow);
        final JsonSyntaxException second = catchThrowableOfType(JsonSyntaxException.class, result::valueOrThrow);
        assertAll(
                () -> assertThat(result.isSuccess()).isFalse(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.error().code()).isSameAs(JsonCodes.UNEXPECTED_END),
                () -> assertThat(result.toString()).isEqualTo("JsonParseResult[AN0921 at 1]"),
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.getMessage()).isEqualTo(second.getMessage()));
    }
}

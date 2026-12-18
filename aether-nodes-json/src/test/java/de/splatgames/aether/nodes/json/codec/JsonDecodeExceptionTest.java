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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stackless decode failures and constant-time path prefix accumulation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonDecodeExceptionTest {

    @Test
    @DisplayName("prepends unwind segments in outermost-first pointer order")
    void prependsNestedPath() {
        final JsonDecodeException exception = new JsonDecodeException("expected a number")
                .within("start")
                .within("range");
        assertAll(
                () -> assertThat(exception.reason()).isEqualTo("expected a number"),
                () -> assertThat(exception.path().toString()).isEqualTo("/range/start"),
                () -> assertThat(exception.getMessage()).isEqualTo("expected a number at /range/start"),
                () -> assertThat(exception.getStackTrace()).isEmpty());
    }

    @Test
    @DisplayName("root failures omit the path suffix and allow an empty reason")
    void formatsRootFailure() {
        final JsonDecodeException exception = new JsonDecodeException("");
        assertAll(
                () -> assertThat(exception.path()).isSameAs(JsonPointer.root()),
                () -> assertThat(exception.getMessage()).isEmpty());
    }

    @Test
    @DisplayName("one hundred thousand prefixes materialize without recursive stack use")
    void materializesDeepPrefixesIteratively() {
        final JsonDecodeException[] exception = {new JsonDecodeException("x")};
        for (int index = 0; index < 100_000; index++) {
            exception[0] = exception[0].within("a");
        }
        assertThat(exception[0].path().segments()).hasSize(100_000);
    }

    @Test
    @DisplayName("deep prefix chains serialize without recursive stack use")
    void serializesDeepPrefixesIteratively() throws IOException {
        final JsonDecodeException[] exception = {new JsonDecodeException("x")};
        for (int index = 0; index < 5_000; index++) {
            exception[0] = exception[0].within("a");
        }
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (final ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception[0]);
        }
        assertThat(bytes.size()).isPositive();
    }

    @Test
    @DisplayName("serialization preserves both base and accumulated path segments")
    void preservesPathThroughSerialization() throws IOException, ClassNotFoundException {
        final JsonDecodeException original = new JsonDecodeException("x", JsonPointer.of("leaf"))
                .within("outer");
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (final ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(original);
        }
        final JsonDecodeException copy;
        try (final ObjectInputStream input = new ObjectInputStream(
                new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = (JsonDecodeException) input.readObject();
        }
        assertAll(
                () -> assertThat(copy.reason()).isEqualTo("x"),
                () -> assertThat(copy.path()).isEqualTo(JsonPointer.of("outer", "leaf")),
                () -> assertThat(copy.getStackTrace()).isEmpty());
    }

    @Test
    @DisplayName("constructors and within reject null reference arguments")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> new JsonDecodeException(null));
        assertThatNullPointerException().isThrownBy(() -> new JsonDecodeException("x", null));
        final JsonDecodeException exception = new JsonDecodeException("x");
        assertThatNullPointerException().isThrownBy(() -> exception.within(null));
    }
}

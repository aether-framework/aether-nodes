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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies key-option factories, identity, validation, and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KeyOptionTest {

    @Test
    @DisplayName("factories expose stable bounded option descriptions")
    void describesEveryOptionKind() {
        final String longText = "0123456789012345678901234567890123456789tail";

        assertAll(
                () -> assertThat(KeyOption.required()).isSameAs(KeyOption.required()),
                () -> assertThat(KeyOption.required().toString()).isEqualTo("required"),
                () -> assertThat(KeyOption.defaultValue(IntegerValue.of(8080)).toString())
                        .isEqualTo("defaultValue(8080)"),
                () -> assertThat(KeyOption.deprecated("server.address").toString())
                        .isEqualTo("deprecated(\"server.address\")"),
                () -> assertThat(KeyOption.deprecated(null).toString()).isEqualTo("deprecated(none)"),
                () -> assertThat(KeyOption.documentation(longText).toString())
                        .isEqualTo("documentation(\"0123456789012345678901234567890123456789...\")"),
                () -> assertThat(KeyOption.deprecated("x".repeat(100_000)).toString())
                        .hasSizeLessThanOrEqualTo(64));
    }

    @Test
    @DisplayName("payload factories retain identity equality")
    void retainsIdentityEquality() {
        final KeyOption first = KeyOption.defaultValue(IntegerValue.of(1));
        final KeyOption second = KeyOption.defaultValue(IntegerValue.of(1));

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @DisplayName("required payload factories reject null with public parameter names")
    @SuppressWarnings("NullAway")
    void rejectsNullPayloads() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KeyOption.defaultValue(null))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KeyOption.documentation(null))
                        .withMessage("text"));
    }
}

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

package de.splatgames.aether.nodes.kit.config.value;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies opaque payload comparison and type-name validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OpaqueValueTest {

    @Test
    @DisplayName("opaque equality and sameness use exact type name and payload equality")
    void comparesPayloads() {
        final OpaqueValue first = new OpaqueValue(new String("payload"), "secret");
        final OpaqueValue equal = new OpaqueValue(new String("payload"), "secret");

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first.sameAs(equal)).isTrue(),
                () -> assertThat(first.sameAs(new OpaqueValue("other", "secret"))).isFalse(),
                () -> assertThat(first.sameAs(new OpaqueValue("payload", "other"))).isFalse(),
                () -> assertThat(first.typeName()).isEqualTo("secret"));
    }

    @Test
    @DisplayName("empty and built-in type names are reserved")
    void rejectsReservedTypeNames() {
        final List<String> reserved = List.of(
                "null", "boolean", "integer", "float", "string", "list", "table", "unknown", "deferred");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new OpaqueValue("x", ""))
                .withMessage("opaque type name must not be empty");
        for (final String name : reserved) {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> new OpaqueValue("x", name))
                    .withMessage("opaque type name is reserved: " + name);
        }
    }

    @Test
    @DisplayName("opaque payloads reject built-in configuration values")
    void rejectsConfigValuePayloads() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new OpaqueValue(ListValue.of(IntegerValue.of(1)), "custom"))
                .withMessage("opaque payload must not be a ConfigValue; use a built-in configuration value");
    }

    @Test
    @DisplayName("opaque components reject null")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OpaqueValue(null, "custom"))
                        .withMessage("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new OpaqueValue("x", null))
                        .withMessage("typeName"));
    }
}

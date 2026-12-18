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
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the closed value set's type names and cross-type comparison contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigValueTest {

    @Test
    @DisplayName("all ten concrete values expose their specified type names")
    void exposesTypeNames() {
        final List<ConfigValue> values = values();

        assertThat(values.stream().map(ConfigValue::typeName).toList())
                .containsExactly(
                        "null", "boolean", "integer", "float", "string",
                        "list", "table", "unknown", "deferred", "custom");
    }

    @Test
    @DisplayName("different concrete value types are neither equal nor the same")
    void rejectsCrossTypeEquality() {
        final List<ConfigValue> values = values();

        for (int left = 0; left < values.size(); left++) {
            for (int right = 0; right < values.size(); right++) {
                if (left != right) {
                    assertThat(values.get(left)).isNotEqualTo(values.get(right));
                    assertThat(values.get(left).sameAs(values.get(right))).isFalse();
                }
            }
        }
    }

    @Test
    @DisplayName("sameness rejects null")
    void samenessRejectsNull() {
        for (final ConfigValue value : values()) {
            assertThatNullPointerException()
                    .isThrownBy(() -> value.sameAs(null))
                    .withMessage("other");
        }
    }

    /**
     * Creates one representative of every permitted concrete type in declaration order.
     *
     * @return the ten representative values
     */
    @org.jetbrains.annotations.NotNull
    private static List<ConfigValue> values() {
        return List.of(
                NullValue.INSTANCE,
                BooleanValue.TRUE,
                IntegerValue.of(1),
                FloatValue.of(1),
                StringValue.of("1"),
                ListValue.of(),
                TableValue.builder().build(),
                UnknownValue.of("missing"),
                DeferredValue.of(context -> NullValue.INSTANCE),
                new OpaqueValue("payload", "custom"));
    }
}

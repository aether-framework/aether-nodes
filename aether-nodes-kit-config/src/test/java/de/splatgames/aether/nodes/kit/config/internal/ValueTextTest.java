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

package de.splatgames.aether.nodes.kit.config.internal;

import de.splatgames.aether.nodes.kit.config.value.BooleanValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.NullValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded and unambiguous configuration value descriptions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ValueTextTest {

    @Test
    @DisplayName("scalar and container descriptions use their documented one-line forms")
    void describesValues() {
        assertAll(
                () -> assertThat(ValueText.describe(NullValue.INSTANCE)).isEqualTo("null"),
                () -> assertThat(ValueText.describe(BooleanValue.of(true))).isEqualTo("true"),
                () -> assertThat(ValueText.describe(IntegerValue.of(-7))).isEqualTo("-7"),
                () -> assertThat(ValueText.describe(ListValue.of(IntegerValue.of(1))))
                        .isEqualTo("a list of 1 element"),
                () -> assertThat(ValueText.describe(ListValue.of(IntegerValue.of(1), IntegerValue.of(2))))
                        .isEqualTo("a list of 2 elements"),
                () -> assertThat(ValueText.describe(TableValue.builder().put("x", IntegerValue.of(1)).build()))
                        .isEqualTo("a table of 1 entry"),
                () -> assertThat(ValueText.describe(UnknownValue.of("missing"))).isEqualTo("an unknown value"),
                () -> assertThat(ValueText.describe(DeferredValue.of(context -> NullValue.INSTANCE)))
                        .isEqualTo("a deferred value"));
    }

    @Test
    @DisplayName("strings escape syntax controls line separators and bidi controls")
    void escapesStringContent() {
        final String value = "a\\\"\n" + (char) 0x2028 + (char) 0x202E;

        assertThat(ValueText.describe(StringValue.of(value)))
                .isEqualTo("\"a\\\\\\\"\\u000A\\u2028\\u202E\"");
    }

    @Test
    @DisplayName("string truncation never retains half a surrogate pair")
    void truncatesBeforeSurrogatePair() {
        final String value = "a".repeat(39) + "😀";

        assertThat(ValueText.describe(StringValue.of(value)))
                .isEqualTo("\"" + "a".repeat(39) + "...\"");
    }

    @Test
    @DisplayName("null values are rejected")
    @SuppressWarnings("DataFlowIssue")
    void rejectsNull() {
        assertThatNullPointerException().isThrownBy(() -> ValueText.describe(null)).withMessage("value");
    }
}

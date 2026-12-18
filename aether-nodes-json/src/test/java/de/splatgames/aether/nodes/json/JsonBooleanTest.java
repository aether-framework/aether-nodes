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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies canonical JSON boolean values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsonBooleanTest {

    @Test
    @DisplayName("selects canonical constants and renders lower-case literals")
    void selectsAndRendersConstants() {
        assertAll(
                () -> assertThat(JsonBoolean.of(true)).isSameAs(JsonBoolean.TRUE),
                () -> assertThat(JsonBoolean.of(false)).isSameAs(JsonBoolean.FALSE),
                () -> assertThat(JsonBoolean.TRUE.value()).isTrue(),
                () -> assertThat(JsonBoolean.FALSE.value()).isFalse(),
                () -> assertThat(JsonBoolean.TRUE.toString()).isEqualTo("true"),
                () -> assertThat(JsonBoolean.FALSE.toString()).isEqualTo("false"));
    }
}

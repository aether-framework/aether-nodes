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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies configuration null naming, sameness, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NullValueTest {

    @Test
    @DisplayName("singleton reports null type and readable text")
    void reportsNullValue() {
        assertAll(
                () -> assertThat(NullValue.INSTANCE.typeName()).isEqualTo("null"),
                () -> assertThat(NullValue.INSTANCE).hasToString("NullValue"),
                () -> assertThat(NullValue.INSTANCE.sameAs(NullValue.INSTANCE)).isTrue(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> NullValue.INSTANCE.sameAs(null))
                        .withMessage("other"));
    }
}

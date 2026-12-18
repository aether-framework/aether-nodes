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
 * Verifies verbatim string construction and equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StringValueTest {

    @Test
    @DisplayName("factory retains empty and Unicode strings verbatim")
    void retainsVerbatimStrings() {
        final StringValue empty = StringValue.of("");
        final StringValue unicode = StringValue.of("İ😀");

        assertAll(
                () -> assertThat(empty.value()).isEmpty(),
                () -> assertThat(unicode.value()).isEqualTo("İ😀"),
                () -> assertThat(unicode.sameAs(new StringValue("İ😀"))).isTrue(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StringValue.of(null))
                        .withMessage("value"));
    }
}

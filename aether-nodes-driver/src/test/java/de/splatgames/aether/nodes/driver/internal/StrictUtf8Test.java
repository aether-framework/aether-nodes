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

package de.splatgames.aether.nodes.driver.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies shared strict UTF-8 encoding behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StrictUtf8Test {

    @Test
    @DisplayName("encodes scalar text and rejects either unpaired surrogate")
    void encodesStrictly() {
        final String scalarText = "A€😀";
        assertAll(
                () -> assertThat(StrictUtf8.encode(scalarText)).isEqualTo(
                        scalarText.getBytes(StandardCharsets.UTF_8)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> StrictUtf8.encode("a\ud800b"))
                        .withMessage("text contains an unpaired surrogate"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> StrictUtf8.encode("a\udc00b"))
                        .withMessage("text contains an unpaired surrogate"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> StrictUtf8.encode(null))
                        .withMessage("text"));
    }
}

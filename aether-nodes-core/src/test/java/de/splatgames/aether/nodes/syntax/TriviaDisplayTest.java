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

package de.splatgames.aether.nodes.syntax;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the initial trivia display constants while allowing future additions by contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TriviaDisplayTest {

    @Test
    @DisplayName("initial trivia display values retain their declaration order")
    void valuesRetainOrder() {
        assertThat(TriviaDisplay.values()).containsExactly(
                TriviaDisplay.SIBLINGS, TriviaDisplay.ATTACHED, TriviaDisplay.HIDDEN);
    }

    @Test
    @DisplayName("every current trivia display value round trips through valueOf")
    void namesRoundTrip() {
        for (final TriviaDisplay value : TriviaDisplay.values()) {
            assertThat(TriviaDisplay.valueOf(value.name())).isSameAs(value);
        }
    }
}

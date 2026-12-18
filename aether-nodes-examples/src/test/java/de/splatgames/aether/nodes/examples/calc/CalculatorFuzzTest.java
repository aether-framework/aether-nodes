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

package de.splatgames.aether.nodes.examples.calc;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.parse.InputStatus;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fuzzes calculator totality, status consistency and diagnostic rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CalculatorFuzzTest {

    @FuzzTest
    @DisplayName("all bounded calculator strings return a consistent renderable result")
    void evaluateNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        if (text.length() > 4_096) {
            return;
        }

        final LanguageResult<Long> result = Calculator.evaluate(text);
        if (text.length() > 50 && text.chars().allMatch(character -> character == '(')) {
            return;
        }
        final boolean successfulStatus = result.status() == InputStatus.COMPLETE
                || result.status() == InputStatus.EMPTY;
        final String rendered = result.render();

        assertAll(
                () -> assertEquals(result.hasErrors(), !successfulStatus),
                () -> {
                    if (!result.hasErrors() && result.status() == InputStatus.COMPLETE) {
                        assertNotNull(result.value());
                    }
                },
                () -> assertTrue(rendered.isEmpty() || rendered.endsWith("\n")));
    }
}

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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes the facade boundary for total, lossless and renderable malformed-input handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageFuzzTest {

    /**
     * Immutable facade reused across fuzz inputs so each iteration exercises parsing rather than setup.
     */
    @NotNull
    private static final Language LANGUAGE = LanguageTestSupport.language();

    @FuzzTest
    void parseNeverThrows(@NotNull final byte[] data) {
        final String text = new String(data, StandardCharsets.UTF_8);

        final LanguageResult<SyntaxTree> result = LANGUAGE.parse(text);
        final String rendering = result.render();
        final boolean successfulStatus = result.status() == InputStatus.COMPLETE
                || result.status() == InputStatus.EMPTY;

        assertAll(
                () -> assertThat(result.unit()).isNotNull(),
                () -> assertThat(result.value()).isNotNull(),
                () -> assertThat(result.value().text()).isEqualTo(text),
                () -> assertThat(rendering.isEmpty() || rendering.endsWith("\n")).isTrue(),
                () -> assertThat(successfulStatus).isEqualTo(!result.hasErrors()));
    }
}

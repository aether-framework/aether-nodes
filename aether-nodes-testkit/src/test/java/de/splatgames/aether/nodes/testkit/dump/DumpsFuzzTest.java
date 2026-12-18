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

package de.splatgames.aether.nodes.testkit.dump;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises parse dumping against arbitrary malformed and valid Unicode text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DumpsFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary language input always produces a deterministic newline-terminated parse dump")
    void treeDumpIsTotal(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        final LanguageResult<SyntaxTree> first = TinyLanguage.parse(text);
        final LanguageResult<SyntaxTree> second = TinyLanguage.parse(text);

        final String firstDump = Dumps.parse(first);
        final String secondDump = Dumps.parse(second);

        assertAll(
                () -> assertThat(firstDump).isNotNull().endsWith("\n"),
                () -> assertThat(secondDump).isEqualTo(firstDump));
    }
}

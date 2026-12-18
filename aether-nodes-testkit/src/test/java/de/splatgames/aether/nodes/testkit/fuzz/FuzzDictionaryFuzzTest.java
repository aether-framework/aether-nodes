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

package de.splatgames.aether.nodes.testkit.fuzz;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises dictionary ASCII and line framing over fuzzed fragments.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FuzzDictionaryFuzzTest {

    @FuzzTest
    @DisplayName("rendered dictionaries contain only framed printable ASCII lines")
    void renderIsAsciiLines(@NotNull final FuzzedDataProvider data) {
        final int count = data.consumeInt(0, 8);
        final List<String> fragments = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            final String fragment = data.consumeString(64);
            if (!fragment.isEmpty()) {
                fragments.add(fragment);
            }
        }
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(fragments);

        final String rendered = FuzzDictionary.render(vocabulary);

        for (int index = 0; index < rendered.length(); index++) {
            final char value = rendered.charAt(index);
            assertThat(value == '\n' || (value >= 0x20 && value <= 0x7E)).isTrue();
        }
        final List<String> lines = rendered.lines().toList();
        assertThat(lines.size()).isLessThanOrEqualTo(vocabulary.size());
        for (final String line : lines) {
            assertThat(line).startsWith("\"").endsWith("\"");
        }
    }
}

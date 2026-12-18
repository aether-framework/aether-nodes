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

package de.splatgames.aether.nodes.testkit.generate;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.testkit.internal.Utf16Boundaries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises generated edit bounds and pair-safe endpoints over fuzzed text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EditGeneratorFuzzTest {

    /**
     * Fixed non-empty vocabulary for all fuzz draws.
     */
    private static final FragmentVocabulary VOCABULARY =
            FragmentVocabulary.of(List.of("+", "let", "x", "\r\n"));

    @FuzzTest
    @DisplayName("generated edits remain applicable and on configured boundaries")
    void editsStayOnBoundaries(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeString(1_024);
        final long seed = data.consumeLong();
        final boolean split = data.consumeBoolean();
        final EditGenerator generator = EditGenerator.of(VOCABULARY, seed).splitLineBreaks(split);

        for (int index = 0; index < 16; index++) {
            final GeneratedEdit edit = generator.next(text);
            assertThat(edit.start()).isBetween(0, text.length());
            assertThat(edit.end()).isBetween(edit.start(), text.length());
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, edit.start())).isFalse();
            assertThat(Utf16Boundaries.splitsSurrogatePair(text, edit.end())).isFalse();
            if (!split) {
                assertThat(Utf16Boundaries.splitsCrlf(text, edit.start())).isFalse();
                assertThat(Utf16Boundaries.splitsCrlf(text, edit.end())).isFalse();
            }
            assertThat(edit.applyTo(text)).isNotNull();
        }
    }
}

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

package de.splatgames.aether.nodes.testkit.diagnostic;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises lock-file parsing against arbitrary Unicode text and round-trip invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeLockFileFuzzTest {

    @FuzzTest
    @DisplayName("arbitrary lock-file text returns bounded problems and round-trippable entries")
    void parseNeverThrows(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();

        final CodeLockFile.Parsed parsed = CodeLockFile.parse(text);
        final List<CodeLockFile.Entry> activeEntries = new ArrayList<>(parsed.entries().size());
        for (final CodeLockFile.Entry entry : parsed.entries()) {
            assertThat(entry.id()).isNotEmpty().doesNotContain("\t", "\r", "\n");
            activeEntries.add(new CodeLockFile.Entry(entry.id(), false));
        }
        final StringBuilder rendered = new StringBuilder();
        for (final CodeLockFile.Entry entry : activeEntries) {
            rendered.append(entry.id()).append("\tactive\n");
        }
        final CodeLockFile.Parsed reparsed = CodeLockFile.parse(rendered.toString());
        final int lineCount = text.isEmpty()
                ? 0
                : text.split("\n", -1).length - (text.endsWith("\n") ? 1 : 0);

        assertAll(
                () -> assertThat(reparsed.entries()).containsExactlyElementsOf(activeEntries),
                () -> assertThat(reparsed.problems()).isEmpty(),
                () -> assertThat(parsed.entries().size() + parsed.problems().size()).isLessThanOrEqualTo(lineCount));
    }
}

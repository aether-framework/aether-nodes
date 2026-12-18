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

package de.splatgames.aether.nodes.process.toolchain;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes independently quoted word lists through the environment splitter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ShellWordsFuzzTest {

    @FuzzTest
    void quotedWordsRoundTrip(@NotNull final byte @NotNull [] input) {
        final String decoded = new String(input, StandardCharsets.UTF_8);
        final List<String> words = splitAtNul(decoded);
        final String command = words.stream().map(ShellWordsFuzzTest::quote).reduce((left, right) -> left + " " + right)
                .orElse("");

        assertThat(ShellWords.split(command, true)).isEqualTo(words);
    }

    /**
     * Splits arbitrary decoded data into NUL-free expected words.
     *
     * @param text decoded fuzz data
     * @return immutable words with empty positions retained
     */
    @NotNull
    private static List<String> splitAtNul(@NotNull final String text) {
        final List<String> result = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) == '\0') {
                result.add(text.substring(start, index));
                start = index + 1;
            }
        }
        result.add(text.substring(start));
        return List.copyOf(result);
    }

    /**
     * Quotes one expected word with an independent POSIX single-quote transform.
     *
     * @param word arbitrary NUL-free word
     * @return shell text that decodes to {@code word}
     */
    @NotNull
    private static String quote(@NotNull final String word) {
        return "'" + word.replace("'", "'\\''") + "'";
    }
}

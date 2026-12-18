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

package de.splatgames.aether.nodes.driver.input;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.driver.internal.RelativePathRule;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that arbitrary UTF-16 patterns and paths preserve glob result invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GlobFuzzTest {

    @FuzzTest
    void compileAndMatch(@NotNull final byte @NotNull [] data) {
        final byte[] even = Arrays.copyOf(data, data.length & ~1);
        final int split = even.length / 2 & ~1;
        final String pattern = new String(even, 0, split, StandardCharsets.UTF_16BE);
        final String path = new String(even, split, even.length - split, StandardCharsets.UTF_16BE);
        check(pattern, path);
    }

    @Test
    @DisplayName("the braces seed reaches nested alternative compilation")
    void replaysBracesSeed() {
        check("{a,{b,c}}", "c");
    }

    @Test
    @DisplayName("the class seed reaches negated range matching")
    void replaysClassSeed() {
        check("[!a-c]x", "dx");
    }

    @Test
    @DisplayName("the double-star seed reaches whole-segment matching")
    void replaysDoubleStarSeed() {
        check("**/*.java", "src/Foo.java");
    }

    @Test
    @DisplayName("the escape seed reaches escaped metacharacter matching")
    void replaysEscapeSeed() {
        check("a\\*b", "a*b");
    }

    @Test
    @DisplayName("the unterminated seed reaches invalid class handling")
    void replaysUnterminatedSeed() {
        check("[a", "a");
    }

    /**
     * Applies totality and exact-literal invariants to one decoded pair.
     *
     * @param pattern candidate pattern
     * @param path candidate path
     */
    private static void check(@NotNull final String pattern, @NotNull final String path) {
        final GlobResult result = Glob.compile(pattern);
        assertThat((result.glob() == null) ^ (result.problem() == null)).isTrue();
        if (result.problem() != null) {
            assertThat(result.problem().code().id()).isEqualTo("AN0822");
        } else {
            Objects.requireNonNull(result.glob(), "glob").matches(path);
        }
        if (RelativePathRule.violation(path) == null) {
            final String escaped = escape(path);
            if (escaped.length() <= Glob.MAX_PATTERN_LENGTH) {
                final Glob exact = Objects.requireNonNull(Glob.compile(escaped).glob(), "exact glob");
                assertThat(exact.matches(path)).isTrue();
                if (path.length() < 4_096) {
                    assertThat(exact.matches(path + 'x')).isFalse();
                }
            }
        }
    }

    /**
     * Escapes every glob metacharacter while retaining path separators.
     *
     * @param path valid portable path
     * @return exact-literal glob pattern
     */
    @NotNull
    private static String escape(@NotNull final String path) {
        final StringBuilder escaped = new StringBuilder(path.length());
        for (int offset = 0; offset < path.length();) {
            final int codePoint = path.codePointAt(offset);
            if (codePoint == '\\' || codePoint == '*' || codePoint == '?' || codePoint == '[' || codePoint == ']'
                    || codePoint == '{' || codePoint == '}' || codePoint == ',') {
                escaped.append('\\');
            }
            escaped.appendCodePoint(codePoint);
            offset += Character.charCount(codePoint);
        }
        return escaped.toString();
    }
}

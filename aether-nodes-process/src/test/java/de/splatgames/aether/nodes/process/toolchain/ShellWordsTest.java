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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Tests shell-style environment command splitting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Shell words")
class ShellWordsTest {

    @Test
    @DisplayName("whitespace separates ordinary words")
    void splitsOrdinaryWords() {
        assertThat(ShellWords.split("ccache gcc -m32", true)).containsExactly("ccache", "gcc", "-m32");
        assertThat(ShellWords.split("a\tb\nc\rd", true)).containsExactly("a", "b", "c", "d");
        assertThat(ShellWords.split("  ", true)).isEqualTo(List.of());
    }

    @Test
    @DisplayName("quoted and adjacent parts form complete words")
    void joinsQuotedParts() {
        assertThat(ShellWords.split("'my cc' -m32", true)).containsExactly("my cc", "-m32");
        assertThat(ShellWords.split("pre' middle 'post", true)).containsExactly("pre middle post");
        assertThat(ShellWords.split("''", true)).containsExactly("");
        assertThat(ShellWords.split("\"a\\\"b\"", true)).containsExactly("a\"b");
        assertThat(ShellWords.split("\"a\\qb\"", true)).containsExactly("a\\qb");
    }

    @Test
    @DisplayName("POSIX backslashes quote unquoted characters and continue double-quoted lines")
    void handlesPosixBackslashes() {
        assertThat(ShellWords.split("a\\ b", true)).containsExactly("a b");
        assertThat(ShellWords.split("\"a\\\nb\"", true)).containsExactly("ab");
        assertThat(ShellWords.split("a\\\nb", true)).containsExactly("a\nb");
    }

    @Test
    @DisplayName("disabled escapes retain Windows path backslashes")
    void retainsWindowsBackslashes() {
        assertThat(ShellWords.split("C:\\LLVM\\bin\\clang.exe", false))
                .containsExactly("C:\\LLVM\\bin\\clang.exe");
        assertThat(ShellWords.split("a\\", false)).containsExactly("a\\");
    }

    @Test
    @DisplayName("incomplete quoting or escaping returns null")
    void rejectsIncompleteInput() {
        assertThat(ShellWords.split("\"x", true)).isNull();
        assertThat(ShellWords.split("'x", true)).isNull();
        assertThat(ShellWords.split("a\\", true)).isNull();
    }

    @Test
    @DisplayName("null input is rejected")
    void rejectsNullInput() {
        assertThatNullPointerException().isThrownBy(() -> ShellWords.split(null, true));
    }
}

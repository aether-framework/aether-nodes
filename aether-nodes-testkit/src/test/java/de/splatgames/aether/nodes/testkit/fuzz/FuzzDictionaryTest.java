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

import de.splatgames.aether.nodes.testkit.generate.FragmentVocabulary;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies deterministic libFuzzer dictionary escaping, deduplication and writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FuzzDictionaryTest {

    @Test
    @DisplayName("renders the exact sorted ASCII dictionary")
    void rendersGoldenDictionary() {
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of(
                "\"q\"", "a\\b", "é", "\t", "😀", "a\uD800", "a?", "let"));

        final String rendered = FuzzDictionary.render(vocabulary);

        assertThat(rendered).isEqualTo("""
                "\\x09"
                "\\\"q\\\""
                "a?"
                "a\\\\b"
                "let"
                "\\xC3\\xA9"
                "\\xF0\\x9F\\x98\\x80"
                """);
        for (final byte value : rendered.getBytes(StandardCharsets.US_ASCII)) {
            assertThat(value == '\n' || (value >= 0x20 && value <= 0x7E)).isTrue();
        }
    }

    @Test
    @DisplayName("escapes raw line feed, tab, quote and backslash bytes")
    void escapesDictionarySyntaxAndWhitespace() {
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("\n", "\t", "\"", "\\"));

        assertThat(FuzzDictionary.render(vocabulary)).isEqualTo("""
                "\\x09"
                "\\x0A"
                "\\\""
                "\\\\"
                """);
    }

    @Test
    @DisplayName("deduplicates fragments whose UTF-8 replacement bytes match")
    void deduplicatesEncodedLines() {
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("a?", "a\uD800"));

        assertThat(FuzzDictionary.render(vocabulary)).isEqualTo("\"a?\"\n");
    }

    @Test
    @DisplayName("empty vocabulary renders empty text")
    void rendersEmptyVocabulary() {
        assertThat(FuzzDictionary.render(FragmentVocabulary.of(List.of()))).isEmpty();
    }

    @Test
    @DisplayName("write creates parent directories and writes the rendered ASCII bytes")
    void writesDictionary(@TempDir @NotNull final Path temporary) throws IOException {
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("let", "+"));
        final Path target = temporary.resolve("nested/tiny.dict");

        FuzzDictionary.write(vocabulary, target);

        assertThat(Files.readAllBytes(target))
                .containsExactly(FuzzDictionary.render(vocabulary).getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    @DisplayName("rejects null vocabulary and target")
    void rejectsNulls(@TempDir @NotNull final Path temporary) {
        final FragmentVocabulary vocabulary = FragmentVocabulary.of(List.of("x"));

        assertThatNullPointerException()
                .isThrownBy(() -> FuzzDictionary.render(null))
                .withMessage("vocabulary");
        assertThatNullPointerException()
                .isThrownBy(() -> FuzzDictionary.write(null, temporary.resolve("x")))
                .withMessage("vocabulary");
        assertThatNullPointerException()
                .isThrownBy(() -> FuzzDictionary.write(vocabulary, null))
                .withMessage("target");
    }
}

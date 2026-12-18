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

package de.splatgames.aether.nodes.driver.cli;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Checks argument-file tokenizer invariants for every strictly decodable UTF-8 input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgumentFileFuzzTest {

    /**
     * Diagnostic ids the tokenizer may produce.
     */
    @NotNull
    private static final Set<String> TOKENIZER_CODES = Set.of("AN0806", "AN0807", "AN0808");

    @FuzzTest
    void tokenize(@NotNull final byte @NotNull [] data) {
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(data))
                    .toString();
        } catch (final CharacterCodingException _) {
            return;
        }
        final ArgumentFileTokenizer.Result result = ArgumentFileTokenizer.tokenize(
                text, Path.of("fuzz.args"), Cancellation.NONE);
        final int lineCount = physicalLineCount(text);
        assertThat(result.tokens()).allSatisfy(token -> {
            assertThat(token.line()).isBetween(1, lineCount);
            if (token.text().indexOf('\r') >= 0 || token.text().indexOf('\n') >= 0) {
                assertThat(text.contains("\\n") || text.contains("\\r")).isTrue();
            }
        });
        assertThat(result.diagnostics().codeIds()).allMatch(TOKENIZER_CODES::contains);
    }

    @Test
    @DisplayName("committed tokenizer seeds reach their intended grammar shapes")
    void committedSeedsReachTokenizerShapes() throws IOException {
        final ArgumentFileTokenizer.Result quotes = tokenizeSeed("quotes");
        final ArgumentFileTokenizer.Result escapes = tokenizeSeed("escapes");
        final ArgumentFileTokenizer.Result crlf = tokenizeSeed("crlf");
        final ArgumentFileTokenizer.Result comment = tokenizeSeed("comment");
        final ArgumentFileTokenizer.Result atToken = tokenizeSeed("at-token");

        assertAll(
                () -> assertThat(quotes.tokens()).extracting(ArgumentFileTokenizer.Token::text)
                        .containsExactly("a b", "c"),
                () -> assertThat(escapes.tokens()).extracting(ArgumentFileTokenizer.Token::text)
                        .containsExactly("a\n\t"),
                () -> assertThat(crlf.diagnostics().codeIds()).containsExactly("AN0806"),
                () -> assertThat(comment.tokens()).extracting(ArgumentFileTokenizer.Token::text)
                        .containsExactly("a#b", "x"),
                () -> assertThat(atToken.tokens()).extracting(ArgumentFileTokenizer.Token::text).containsExactly("@x"),
                () -> assertThat(atToken.diagnostics().codeIds()).containsExactly("AN0807"));
    }

    /**
     * Tokenizes one committed UTF-8 seed under the same entry point as the fuzz method.
     *
     * @param name seed file name
     * @return tokenizer result for the seed
     * @throws IOException if the test resource cannot be read
     */
    @NotNull
    private static ArgumentFileTokenizer.Result tokenizeSeed(@NotNull final String name) throws IOException {
        final String text = new String(readSeed(name), StandardCharsets.UTF_8);
        return ArgumentFileTokenizer.tokenize(text, Path.of("seed.args"), Cancellation.NONE);
    }

    /**
     * Reads one tokenizer seed from the class path.
     *
     * @param name seed file name
     * @return seed bytes
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IOException if the resource cannot be read
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        Objects.requireNonNull(name, "name");
        final String resource = "ArgumentFileFuzzTestInputs/tokenize/" + name;
        final InputStream opened = ArgumentFileFuzzTest.class.getResourceAsStream(resource);
        try (InputStream input = Objects.requireNonNull(opened, resource)) {
            return input.readAllBytes();
        }
    }

    /**
     * Counts CRLF, CR, and LF physical lines without using a broad line-break regular expression.
     *
     * @param text decoded file text
     * @return at least one physical line
     */
    private static int physicalLineCount(@NotNull final String text) {
        int lines = 1;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\r') {
                lines++;
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
            } else if (character == '\n') {
                lines++;
            }
        }
        return lines;
    }
}

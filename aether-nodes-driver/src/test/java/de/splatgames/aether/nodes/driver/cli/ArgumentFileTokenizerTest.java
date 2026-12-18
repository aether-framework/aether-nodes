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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies argument-file quoting, escaping, line accounting, comments, and nested-file rejection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgumentFileTokenizerTest {

    /**
     * File name used in literal diagnostic expectations.
     */
    @NotNull
    private static final Path FILE = Path.of("args.txt");

    @Test
    @DisplayName("quotes concatenate token parts and can produce an empty token")
    void tokenizesQuotes() {
        final ArgumentFileTokenizer.Result result = tokenize("'it''s' \"it's\" a\"b c\"d \"\"");
        assertAll(
                () -> assertThat(texts(result)).containsExactly("its", "it's", "ab cd", ""),
                () -> assertThat(lines(result)).containsExactly(1, 1, 1, 1),
                () -> assertThat(result.diagnostics().isEmpty()).isTrue());
    }

    @Test
    @DisplayName("comments start only where a token can start")
    void tokenizesComments() {
        final ArgumentFileTokenizer.Result result = tokenize("a#b # c\nx");
        assertAll(
                () -> assertThat(texts(result)).containsExactly("a#b", "x"),
                () -> assertThat(lines(result)).containsExactly(1, 2));
    }

    @Test
    @DisplayName("quoted escapes follow JDK argument-file rules")
    void tokenizesEscapes() {
        final ArgumentFileTokenizer.Result result = tokenize(
                "\"C:\\new\" \"C:\\dir\" \"C:\\\\dir\" C:\\new \"a\\\n   b\"");
        assertThat(texts(result)).containsExactly(
                "C:\new",
                "C:dir",
                "C:\\dir",
                "C:\\new",
                "ab");
    }

    @Test
    @DisplayName("raw line breaks in quotes drop the token and resume on the next line")
    void reportsLineBreakInsideQuote() {
        final ArgumentFileTokenizer.Result result = tokenize("before \"bad\nnext");
        assertAll(
                () -> assertThat(texts(result)).containsExactly("before", "next"),
                () -> assertThat(lines(result)).containsExactly(1, 2),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0806"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("line break inside a quoted argument in args.txt line 1"));
    }

    @Test
    @DisplayName("CRLF and lone CR count as one physical line each")
    void countsPhysicalLines() {
        final ArgumentFileTokenizer.Result result = tokenize("a\r\nb\r\"bad\r\nnext");
        assertAll(
                () -> assertThat(texts(result)).containsExactly("a", "b", "next"),
                () -> assertThat(lines(result)).containsExactly(1, 2, 4),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("line break inside a quoted argument in args.txt line 3"));
    }

    @Test
    @DisplayName("end of text in a quote drops the token and reports AN0808")
    void reportsUnterminatedQuote() {
        final ArgumentFileTokenizer.Result quote = tokenize("a \"abc");
        final ArgumentFileTokenizer.Result backslash = tokenize("a \"abc\\");
        assertAll(
                () -> assertThat(texts(quote)).containsExactly("a"),
                () -> assertThat(quote.diagnostics().codeIds()).containsExactly("AN0808"),
                () -> assertThat(texts(backslash)).containsExactly("a"),
                () -> assertThat(backslash.diagnostics().codeIds()).containsExactly("AN0808"));
    }

    @Test
    @DisplayName("nested argument files are rejected while escaped at signs remain literal")
    void handlesAtSigns() {
        final ArgumentFileTokenizer.Result result = tokenize("@@x @ @other.txt tail");
        assertAll(
                () -> assertThat(texts(result)).containsExactly("@x", "@", "tail"),
                () -> assertThat(result.tokens()).extracting(ArgumentFileTokenizer.Token::index)
                        .containsExactly(0, 1, 2),
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN0807"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("argument file args.txt line 1 names another argument file other.txt; "
                                + "nested argument files are not expanded"));
    }

    @Test
    @DisplayName("Unicode line separator remains part of a token")
    void preservesUnicodeLineSeparator() {
        assertThat(texts(tokenize("a\u2028b"))).containsExactly("a\u2028b");
    }

    @Test
    @DisplayName("a pre-cancelled token aborts before tokenization")
    void observesCancellation() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            assertThatThrownBy(() -> ArgumentFileTokenizer.tokenize("a", FILE, source.token()))
                    .isInstanceOf(CancelledException.class);
        }
    }

    @Test
    @DisplayName("quoted escape runs poll cancellation at bounded intervals")
    void pollsCancellationAcrossEscapes() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };
        final String text = "\"" + "\\x".repeat(100_000) + "\"";

        final ArgumentFileTokenizer.Result result =
                ArgumentFileTokenizer.tokenize(text, FILE, cancellation);
        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.tokens().getFirst().text()).hasSize(100_000),
                () -> assertThat(polls).hasValueGreaterThanOrEqualTo(4));
    }

    @Test
    @DisplayName("quoted continuation whitespace polls cancellation at bounded intervals")
    void pollsCancellationAcrossContinuationWhitespace() {
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> {
            polls.incrementAndGet();
            return false;
        };
        final String text = "\"\\\n" + "\r\n".repeat(100_000) + "x\"";

        final ArgumentFileTokenizer.Result result =
                ArgumentFileTokenizer.tokenize(text, FILE, cancellation);
        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result.tokens().getFirst().text()).isEqualTo("x"),
                () -> assertThat(polls).hasValueGreaterThanOrEqualTo(4));
    }

    /**
     * Tokenizes text with the common file and no cancellation.
     *
     * @param text file text
     * @return tokenizer result
     */
    @NotNull
    private static ArgumentFileTokenizer.Result tokenize(@NotNull final String text) {
        return ArgumentFileTokenizer.tokenize(text, FILE, Cancellation.NONE);
    }

    /**
     * Extracts token text without duplicating tokenizer logic.
     *
     * @param result tokenizer result
     * @return token text in encounter order
     */
    @NotNull
    private static List<String> texts(@NotNull final ArgumentFileTokenizer.Result result) {
        return result.tokens().stream().map(ArgumentFileTokenizer.Token::text).toList();
    }

    /**
     * Extracts token start lines.
     *
     * @param result tokenizer result
     * @return start lines in encounter order
     */
    @NotNull
    private static List<Integer> lines(@NotNull final ArgumentFileTokenizer.Result result) {
        return result.tokens().stream().map(ArgumentFileTokenizer.Token::line).toList();
    }
}

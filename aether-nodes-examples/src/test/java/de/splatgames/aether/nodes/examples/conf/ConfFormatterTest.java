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

package de.splatgames.aether.nodes.examples.conf;

import de.splatgames.aether.nodes.format.cst.FormatResult;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies canonical physical formatting, conservative recovery and meaning-preserving directive handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfFormatterTest {

    @Test
    @DisplayName("formatting canonicalizes spacing and bounds blank lines without moving comments")
    void formatsSpacingAndBlankLines() {
        final String input = "# Server block.\n[ server ]   # main\n\n\n\nhost=example.org   \n"
                + "  port   =   8080\n# trailing note";

        assertEquals("# Server block.\n[server] # main\n\nhost = example.org\n"
                + "port = 8080\n# trailing note\n", ConfFormatter.format("app.conf", input));
    }

    @Test
    @DisplayName("empty input remains empty")
    void keepsEmptyInputEmpty() {
        assertEquals("", ConfFormatter.format("app.conf", ""));
    }

    @Test
    @DisplayName("non-empty output receives exactly one final line feed")
    void addsTheFinalLineBreak() {
        assertAll(
                () -> assertEquals("# only\n", ConfFormatter.format("app.conf", "# only")),
                () -> assertEquals("[a]\n", ConfFormatter.format("app.conf", "[a]")));
    }

    @Test
    @DisplayName("empty values have canonical assignment spacing without a trailing blank")
    void printsEmptyValuesWithoutTrailingBlank() {
        assertAll(
                () -> assertEquals("b =\n", ConfFormatter.format("app.conf", "b =")),
                () -> assertEquals("c =\n", ConfFormatter.format("app.conf", "c=   ")));
    }

    @Test
    @DisplayName("nodes with missing required tokens keep their own source spelling")
    void keepsNodesWithMissingTokensVerbatim() {
        assertAll(
                () -> assertEquals("[a]\nb\nc = 1\n",
                        ConfFormatter.format("app.conf", "[a]\nb\nc=1\n")),
                () -> assertEquals("[a\nb = 1\n",
                        ConfFormatter.format("app.conf", "[a\nb=1\n")),
                () -> assertEquals("[]\nc = 1\n",
                        ConfFormatter.format("app.conf", "[]\nc=1\n")));
    }

    @Test
    @DisplayName("a comment between header tokens is retained with that header verbatim")
    void keepsCommentsInsideHeaders() {
        final String text = "[ # x\na]\n";

        assertEquals(text, ConfFormatter.format("app.conf", text));
    }

    @Test
    @DisplayName("a file-level error node keeps the complete file unchanged")
    void keepsFilesWithErrorNodesUnchanged() {
        final String text = "[server\nport 80\nhost = x";
        final SyntaxTree tree = parse(text);
        final FormatResult result = ConfFormatter.FORMATTER.format(tree);

        assertAll(
                () -> assertEquals(text, result.text()),
                () -> assertFalse(result.changed()),
                () -> assertTrue(result.succeeded()),
                () -> assertEquals(1, result.problems().size()),
                () -> assertEquals("AN0903", result.problems().getFirst().code().id()));
    }

    @Test
    @DisplayName("whole-file recovery leaves CR and CRLF input byte-for-byte unchanged")
    void keepsLineEndsDuringWholeFileRecovery() {
        final String syntaxError = "]\r\n[server]\r\nhost = a\r\n";
        final String midLineDirective = "[server] @define X 1\rhost=a\r";

        assertAll(
                () -> assertEquals(syntaxError, ConfFormatter.format("app.conf", syntaxError)),
                () -> assertEquals(midLineDirective, ConfFormatter.format("app.conf", midLineDirective)));
    }

    @Test
    @DisplayName("mid-line directives remain in place while indented line-start directives normalize")
    void keepsMidLineDirectivesInPlace() {
        final String midLine = "[server] @define X 1\nhost = a\n";
        final String indented = "  @define X 1\n[server]\nhost=a\n";

        assertAll(
                () -> assertEquals(midLine, ConfFormatter.format("app.conf", midLine)),
                () -> assertEquals("@define X 1\n[server]\nhost = a\n",
                        ConfFormatter.format("app.conf", indented)));
    }

    @Test
    @DisplayName("formatting normalizes CRLF and lone CR line ends to LF")
    void normalizesLineEnds() {
        assertEquals("[server]\nhost = a\nport = 1\n",
                ConfFormatter.format("app.conf", "[server]\r\nhost = a\rport=1\r\n"));
    }

    @Test
    @DisplayName("formatting is idempotent")
    void isIdempotent() {
        final String input = "\n\n[ server ]\n\nhost= a   \n";
        final String once = ConfFormatter.format("app.conf", input);

        assertEquals(once, ConfFormatter.format("app.conf", once));
    }

    @Test
    @DisplayName("several complete items sharing physical lines are split one per line")
    void splitsItemsSharingALine() {
        assertEquals("[a]\nb = 1\n[c]\n[d]\n",
                ConfFormatter.format("app.conf", "[a] b = 1\n[c] [d]\n"));
    }

    @Test
    @DisplayName("formatter entry points reject null arguments")
    void rejectsNulls() {
        assertAll(
                () -> assertThrows(NullPointerException.class, () -> ConfFormatter.format(null, "")),
                () -> assertThrows(NullPointerException.class, () -> ConfFormatter.format("app.conf", null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new ConfFormatter().format((SyntaxNode) null, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new ConfFormatter().format(parse("").root(), null)));
    }

    /**
     * Parses physical source and requires its tree.
     *
     * @param text complete source text
     * @return attached lossless syntax tree
     */
    @NotNull
    private static SyntaxTree parse(@NotNull final String text) {
        return Objects.requireNonNull(ConfLanguage.LANGUAGE.parse("app.conf", text).value());
    }
}

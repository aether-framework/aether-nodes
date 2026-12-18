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

package de.splatgames.aether.nodes.examples.lines;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.Expect;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies modal tokenization, line-ending boundaries and restart classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineLexerTest {

    @Test
    @DisplayName("CRLF is retained as one newline token between entries")
    void tokenizesCrLf() {
        Expect.expect("""
            KEY@0..1 "a" [AT_LINE_START]
            WHITESPACE@1..2 " "
            EQ@2..3 "="
            WHITESPACE@3..4 " "
            TEXT@4..5 "x"
            NEWLINE@5..7 "\\r\\n"
            KEY@7..8 "b" [PRECEDED_BY_NEWLINE,AT_LINE_START]
            WHITESPACE@8..9 " "
            EQ@9..10 "="
            WHITESPACE@10..11 " "
            TEXT@11..12 "y" [JOINT_WITH_NEXT]
            EOF@12..12 ""
            """).assertMatches(Dumps.tokens(tokens("a = x\r\nb = y")));
    }

    @Test
    @DisplayName("a lone carriage return ends value mode and starts a new entry")
    void tokenizesLoneCr() {
        Expect.expect("""
            KEY@0..1 "a" [AT_LINE_START]
            WHITESPACE@1..2 " "
            EQ@2..3 "="
            WHITESPACE@3..4 " "
            TEXT@4..5 "x"
            NEWLINE@5..6 "\\r"
            KEY@6..7 "b" [PRECEDED_BY_NEWLINE,AT_LINE_START]
            WHITESPACE@7..8 " "
            EQ@8..9 "="
            WHITESPACE@9..10 " "
            TEXT@10..11 "y" [JOINT_WITH_NEXT]
            EOF@11..11 ""
            """).assertMatches(Dumps.tokens(tokens("a = x\rb = y")));
    }

    @Test
    @DisplayName("a CRLF comment excludes the carriage return from comment text")
    void tokenizesCrLfComment() {
        Expect.expect("""
            COMMENT@0..3 "# c"
            NEWLINE@3..5 "\\r\\n"
            KEY@5..6 "a" [PRECEDED_BY_NEWLINE,AT_LINE_START]
            WHITESPACE@6..7 " "
            EQ@7..8 "="
            WHITESPACE@8..9 " "
            TEXT@9..10 "1" [JOINT_WITH_NEXT]
            EOF@10..10 ""
            """).assertMatches(Dumps.tokens(tokens("# c\r\na = 1")));
    }

    @Test
    @DisplayName("interpolation tokens are separated from surrounding free text")
    void tokenizesInterpolation() {
        Expect.expect("""
            KEY@0..1 "a" [AT_LINE_START]
            WHITESPACE@1..2 " "
            EQ@2..3 "="
            WHITESPACE@3..4 " "
            DOLLAR_BRACE@4..6 "${" [JOINT_WITH_NEXT]
            KEY@6..9 "key"
            WHITESPACE@9..10 " "
            GT@10..11 ">" [JOINT_WITH_NEXT]
            GT@11..12 ">"
            WHITESPACE@12..13 " "
            NUMBER@13..14 "2" [JOINT_WITH_NEXT]
            R_BRACE@14..15 "}"
            WHITESPACE@15..16 " "
            TEXT@16..20 "tail" [JOINT_WITH_NEXT]
            EOF@20..20 ""
            """).assertMatches(Dumps.tokens(tokens("a = ${key >> 2} tail")));
    }

    @Test
    @DisplayName("only the base line-mode stack is restartable")
    void classifiesRestartableModes() {
        final LineLexer lexer = newLineLexer();

        assertAll(
                () -> assertTrue(lexer.isRestartable(LineLexer.BASE)),
                () -> assertFalse(lexer.isRestartable(LineLexer.BASE.push(new LineMode.Value()))));
    }

    /**
     * Tokenizes one standalone input through the configured language options.
     *
     * @param text complete source contents
     * @return the lossless token buffer
     */
    @NotNull
    private static TokenBuffer tokens(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("lexer.lines", text));
        return LineConfigLanguage.LANGUAGE.tokenize(unit, Cancellation.NONE);
    }

    /**
     * Obtains the package-private stateless lexer through a fresh constructor boundary.
     *
     * @return a new stateless lexer
     */
    @NotNull
    private static LineLexer newLineLexer() {
        return new LineLexer();
    }
}

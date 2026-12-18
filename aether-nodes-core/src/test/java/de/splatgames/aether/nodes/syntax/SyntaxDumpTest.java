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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic indented and S-expression syntax dumps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxDumpTest {

    /**
     * Expected sibling-trivia dump for the canonical fixture.
     */
    private static final String SIBLINGS = """
            FILE@0..16
              ENTRY@0..10
                IDENT@0..1 "a"
                WHITESPACE@1..2 " "
                EQ@2..3 "="
                WHITESPACE@3..4 " "
                VALUE@4..10
                  INT@4..5 "1"
                  WHITESPACE@5..6 " "
                  COMMENT@6..9 "# c"
                  NEWLINE@9..10 "\\n"
              ENTRY@10..16
                IDENT@10..11 "b"
                WHITESPACE@11..12 " "
                EQ@12..13 "="
                WHITESPACE@13..14 " "
                VALUE@14..16
                  INT@14..15 "2"
                  NEWLINE@15..16 "\\n"
              EOF@16..16 ""
            """;

    /**
     * Expected attached-trivia dump for the canonical fixture.
     */
    private static final String ATTACHED = """
            FILE@0..16
              ENTRY@0..10
                IDENT@0..1 "a"
                  trailing WHITESPACE@1..2 " "
                EQ@2..3 "="
                  trailing WHITESPACE@3..4 " "
                VALUE@4..10
                  INT@4..5 "1"
                    trailing WHITESPACE@5..6 " "
                    trailing COMMENT@6..9 "# c"
                    trailing NEWLINE@9..10 "\\n"
              ENTRY@10..16
                IDENT@10..11 "b"
                  trailing WHITESPACE@11..12 " "
                EQ@12..13 "="
                  trailing WHITESPACE@13..14 " "
                VALUE@14..16
                  INT@14..15 "2"
                    trailing NEWLINE@15..16 "\\n"
              EOF@16..16 ""
            """;

    /**
     * Expected hidden-trivia dump for the canonical fixture.
     */
    private static final String HIDDEN = """
            FILE@0..16
              ENTRY@0..10
                IDENT@0..1 "a"
                EQ@2..3 "="
                VALUE@4..10
                  INT@4..5 "1"
              ENTRY@10..16
                IDENT@10..11 "b"
                EQ@12..13 "="
                VALUE@14..16
                  INT@14..15 "2"
              EOF@16..16 ""
            """;

    /**
     * Expected S-expression dump for the canonical fixture.
     */
    private static final String SEXPR = """
            (FILE
              (ENTRY
                (IDENT "a")
                (EQ "=")
                (VALUE (INT "1")))
              (ENTRY
                (IDENT "b")
                (EQ "=")
                (VALUE (INT "2"))))""";

    @Test
    @DisplayName("indented trivia modes match literal golden text")
    void indentedModesMatchGoldens() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThat(SyntaxDump.indented(root)).isEqualTo(SIBLINGS),
                () -> assertThat(SyntaxDump.indented(root, TriviaDisplay.SIBLINGS)).isEqualTo(SIBLINGS),
                () -> assertThat(SyntaxDump.indented(root, TriviaDisplay.ATTACHED)).isEqualTo(ATTACHED),
                () -> assertThat(SyntaxDump.indented(root, TriviaDisplay.HIDDEN)).isEqualTo(HIDDEN),
                () -> assertThat(SyntaxDump.indented(root, TriviaDisplay.SIBLINGS, Cancellation.NONE))
                        .isEqualTo(SIBLINGS));
    }

    @Test
    @DisplayName("S-expression output omits trivia and EOF without a final newline")
    void sexprMatchesGolden() {
        final String actual = SyntaxDump.sexpr(SyntaxFixtures.config().root());

        assertAll(
                () -> assertThat(actual).isEqualTo(SEXPR),
                () -> assertThat(actual).doesNotEndWith("\n"),
                () -> assertThat(SyntaxDump.indented(SyntaxFixtures.config().root())).endsWith("\n"));
    }

    @Test
    @DisplayName("an empty file indented dump retains its EOF token line")
    void emptyFileIndentedDumpIncludesEof() {
        assertThat(SyntaxDump.indented(SyntaxFixtures.empty().root())).isEqualTo("""
                FILE@0..0
                  EOF@0..0 ""
                """);
    }

    @Test
    @DisplayName("leading trivia is escaped and printed in document order")
    void leadingTriviaIsPrintedInDocumentOrder() {
        final SyntaxNode root = SyntaxFixtures.commentOnly().root();

        assertAll(
                () -> assertThat(SyntaxDump.indented(root, TriviaDisplay.SIBLINGS)).isEqualTo("""
                        FILE@0..4
                          COMMENT@0..3 "# c"
                          NEWLINE@3..4 "\\n"
                          EOF@4..4 ""
                        """),
                () -> assertThat(SyntaxDump.indented(root, TriviaDisplay.ATTACHED)).isEqualTo("""
                        FILE@0..4
                            leading COMMENT@0..3 "# c"
                            leading NEWLINE@3..4 "\\n"
                          EOF@4..4 ""
                        """));
    }

    @Test
    @DisplayName("empty and token-only nodes use compact S-expression forms")
    void compactSexprHandlesEmptyAndEof() {
        final GreenNode empty = GreenNode.of(SyntaxFixtures.LIST, List.of());
        final GreenNode eofOnly = GreenNode.of(
                SyntaxFixtures.LIST,
                List.of(GreenToken.of(SyntaxFixtures.EOF, "")));
        final GreenNode tokenAndEof = GreenNode.of(
                SyntaxFixtures.LIST,
                List.of(GreenToken.of(SyntaxFixtures.IDENT, "x"), GreenToken.of(SyntaxFixtures.EOF, "")));

        assertAll(
                () -> assertThat(SyntaxDump.sexpr(SyntaxTree.detached(empty).root())).isEqualTo("(LIST)"),
                () -> assertThat(SyntaxDump.sexpr(SyntaxTree.detached(eofOnly).root())).isEqualTo("(LIST)"),
                () -> assertThat(SyntaxDump.sexpr(SyntaxTree.detached(tokenAndEof).root()))
                        .isEqualTo("(LIST (IDENT \"x\"))"));
    }

    @Test
    @DisplayName("dump escaping covers quotes controls unsafe Unicode and surrogate pairing")
    void escapingMatchesSharedVocabulary() {
        final String text = "\"" + "\\" + "\t\r\n" + (char) 0 + (char) 0x00AD + (char) 0x2028
                + (char) 0xFEFF + (char) 0xD800 + "😀";
        final GreenNode root = GreenNode.of(
                SyntaxFixtures.LIST,
                List.of(GreenToken.of(SyntaxFixtures.BAD, text)));

        assertThat(SyntaxDump.sexpr(SyntaxTree.detached(root).root())).isEqualTo(
                "(LIST (BAD \"\\\"\\\\\\t\\r\\n\\u{0000}\\u{00AD}\\u{2028}\\u{FEFF}\\u{D800}😀\"))");
    }

    @Test
    @DisplayName("subtree dumps restart indentation at zero and rendering is deterministic")
    void subtreeAndRepeatAreDeterministic() {
        final SyntaxNode entry = SyntaxFixtures.config().root().children().getFirst();
        final String first = SyntaxDump.indented(entry);
        final String second = SyntaxDump.indented(entry);

        assertAll(
                () -> assertThat(first).startsWith("ENTRY@0..10\n"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(SyntaxDump.sexpr(entry)).isEqualTo(SyntaxDump.sexpr(entry)));
    }

    @Test
    @DisplayName("dump arguments reject null and large dumps observe cancellation")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullAndObservesCancellation() {
        final SyntaxNode root = SyntaxFixtures.deepChain(2_000).root();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxDump.indented(null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SyntaxDump.indented(root, null)),
                () -> assertThatNullPointerException().isThrownBy(
                        () -> SyntaxDump.indented(root, TriviaDisplay.SIBLINGS, null)),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxDump.sexpr(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxDump.sexpr(root, null)),
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(
                        () -> SyntaxDump.indented(root, TriviaDisplay.HIDDEN, () -> true)),
                () -> assertThatExceptionOfType(CancelledException.class).isThrownBy(
                        () -> SyntaxDump.sexpr(root, () -> true)),
                () -> assertThat(SyntaxDump.sexpr(SyntaxFixtures.config().root(), () -> true)).isEqualTo(SEXPR));
    }
}

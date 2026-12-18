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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.TriviaPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import de.splatgames.aether.nodes.syntax.green.SinkFixtures.TestKind;
import static de.splatgames.aether.nodes.syntax.green.SinkFixtures.kind;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lossless tree construction, trivia attachment and builder defaults.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GreenTreeSinkTest {

    @Test
    @DisplayName("builds an empty root containing one zero-width EOF token")
    void buildsEmptyInput() {
        final TokenBuffer tokens = SinkFixtures.tokens("");
        final SyntaxTree tree = SinkFixtures.events(tokens).replay(GreenTreeSink.builder(tokens).build());
        final SyntaxToken eof = tree.root().tokens().getFirst();

        assertAll(
                () -> assertThat(tree.text()).isEmpty(),
                () -> assertThat(tree.root().range()).isEqualTo(TextRange.empty(0)),
                () -> assertThat(eof.kind()).isSameAs(kind(TestKind.EOF)),
                () -> assertThat(eof.range()).isEqualTo(TextRange.empty(0)),
                () -> assertThat(eof.leadingTrivia()).isEmpty(),
                () -> assertThat(eof.trailingTrivia()).isEmpty());
    }

    @Test
    @DisplayName("attaches comment-only input as leading trivia of EOF")
    void attachesCommentOnlyInputToEof() {
        final String input = "# c\n";
        final SyntaxTree tree = SinkFixtures.parse(input);
        final SyntaxToken eof = tree.root().tokens().getFirst();

        assertAll(
                () -> assertThat(texts(eof.leadingTrivia())).containsExactly("# c", "\n"),
                () -> assertThat(eof.trailingTrivia()).isEmpty(),
                () -> assertThat(tree.root().range()).isEqualTo(TextRange.empty(4)),
                () -> assertThat(tree.root().fullRange()).isEqualTo(TextRange.of(0, 4)),
                () -> assertThat(tree.text()).isEqualTo(input));
    }

    @Test
    @DisplayName("attaches a final same-line comment to the preceding token")
    void attachesFinalCommentAsTrailing() {
        final String input = "a = 1 # c";
        final SyntaxTree tree = SinkFixtures.parse(input);
        final List<SyntaxToken> tokens = tree.root().tokens();
        final SyntaxToken integer = tokens.get(2);
        final SyntaxToken eof = tokens.get(3);

        assertAll(
                () -> assertThat(texts(integer.trailingTrivia())).containsExactly(" ", "# c"),
                () -> assertThat(eof.leadingTrivia()).isEmpty(),
                () -> assertThat(eof.trailingTrivia()).isEmpty(),
                () -> assertThat(tree.text()).isEqualTo(input));
    }

    @Test
    @DisplayName("reproduces the documented same-line trivia distribution for two entries")
    void distributesConfigurationTrivia() {
        final String input = "a = 1 # c\nb = 2\n";
        final SyntaxTree tree = SinkFixtures.parse(input);
        final List<SyntaxToken> tokens = tree.root().tokens();

        assertAll(
                () -> assertThat(texts(tokens.get(0).trailingTrivia())).containsExactly(" "),
                () -> assertThat(texts(tokens.get(1).trailingTrivia())).containsExactly(" "),
                () -> assertThat(texts(tokens.get(2).trailingTrivia())).containsExactly(" ", "# c", "\n"),
                () -> assertThat(texts(tokens.get(3).trailingTrivia())).containsExactly(" "),
                () -> assertThat(texts(tokens.get(4).trailingTrivia())).containsExactly(" "),
                () -> assertThat(texts(tokens.get(5).trailingTrivia())).containsExactly("\n"),
                () -> assertThat(tokens).allSatisfy(token -> assertThat(token.leadingTrivia()).isEmpty()),
                () -> assertThat(tree.text()).isEqualTo(input));
    }

    @Test
    @DisplayName("renders a flat lossless tree with trivia as sibling dump lines")
    void rendersFlatTree() {
        final SyntaxTree tree = SinkFixtures.parse("a + b");

        assertThat(SyntaxDump.indented(tree.root())).isEqualTo("""
                ROOT@0..5
                  IDENT@0..1 "a"
                  WHITESPACE@1..2 " "
                  PLUS@2..3 "+"
                  WHITESPACE@3..4 " "
                  IDENT@4..5 "b"
                  EOF@5..5 ""
                """);
    }

    @Test
    @DisplayName("splits one whitespace piece immediately after CRLF")
    void splitsOnePieceAfterCrLf() {
        final TokenBuffer tokens = SinkFixtures.buffer(
                "a  \r\n  b",
                List.of(kind(TestKind.IDENT), kind(TestKind.WHITESPACE), kind(TestKind.IDENT)),
                0, 1, 7);
        final SyntaxTree tree = SinkFixtures.direct(tokens, TriviaPolicy.sameLine());
        final List<SyntaxToken> result = tree.root().tokens();

        assertAll(
                () -> assertThat(texts(result.get(0).trailingTrivia())).containsExactly("  \r\n"),
                () -> assertThat(texts(result.get(1).leadingTrivia())).containsExactly("  "),
                () -> assertThat(result.get(0).trailingTrivia().getFirst().kind())
                        .isSameAs(kind(TestKind.WHITESPACE)),
                () -> assertThat(result.get(1).leadingTrivia().getFirst().kind())
                        .isSameAs(kind(TestKind.WHITESPACE)),
                () -> assertThat(tree.text()).isEqualTo("a  \r\n  b"));
    }

    @Test
    @DisplayName("keeps CR and LF trailing whether they occupy one or two pieces")
    void keepsCrLfTogetherAcrossPieces() {
        final SyntaxTree onePiece = SinkFixtures.parse("a\r\nb");
        final TokenBuffer splitBuffer = SinkFixtures.buffer(
                "a\r\nb",
                List.of(
                        kind(TestKind.IDENT), kind(TestKind.NEWLINE),
                        kind(TestKind.NEWLINE), kind(TestKind.IDENT)),
                0, 1, 2, 3);
        final SyntaxTree twoPieces = SinkFixtures.direct(splitBuffer, TriviaPolicy.sameLine());

        assertAll(
                () -> assertThat(texts(onePiece.root().tokens().getFirst().trailingTrivia()))
                        .containsExactly("\r\n"),
                () -> assertThat(texts(twoPieces.root().tokens().getFirst().trailingTrivia()))
                        .containsExactly("\r", "\n"),
                () -> assertThat(onePiece.text()).isEqualTo("a\r\nb"),
                () -> assertThat(twoPieces.text()).isEqualTo("a\r\nb"));
    }

    @Test
    @DisplayName("keeps a lone CR trailing")
    void keepsLoneCrTrailing() {
        final SyntaxTree tree = SinkFixtures.parse("a\rb");

        assertThat(texts(tree.root().tokens().getFirst().trailingTrivia())).containsExactly("\r");
        assertThat(tree.text()).isEqualTo("a\rb");
    }

    @Test
    @DisplayName("builds one glued token over adjacent raw tokens")
    void buildsGluedToken() {
        final TokenBuffer tokens = SinkFixtures.tokens(">>x");
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.SHR), 0, 2);
        sink.token(kind(TestKind.IDENT), 2, 1);
        sink.token(kind(TestKind.EOF), 3, 1);
        sink.finishNode();

        final SyntaxTree tree = sink.finish();
        final SyntaxToken shift = tree.root().tokens().getFirst();
        assertAll(
                () -> assertThat(shift.text()).isEqualTo(">>"),
                () -> assertThat(shift.range()).isEqualTo(TextRange.of(0, 2)),
                () -> assertThat(tree.text()).isEqualTo(">>x"));
    }

    @Test
    @DisplayName("builds zero-width virtual tokens without changing lossless text")
    void buildsVirtualToken() {
        final TokenBuffer tokens = SinkFixtures.buffer(
                "a", List.of(kind(TestKind.VIRTUAL), kind(TestKind.IDENT)), 0, 0);

        final SyntaxTree tree = SinkFixtures.direct(tokens, TriviaPolicy.sameLine());
        final List<SyntaxToken> result = tree.root().tokens();

        assertAll(
                () -> assertThat(result.get(0).kind()).isSameAs(kind(TestKind.VIRTUAL)),
                () -> assertThat(result.get(0).text()).isEmpty(),
                () -> assertThat(result.get(0).range()).isEqualTo(TextRange.empty(0)),
                () -> assertThat(result.get(1).text()).isEqualTo("a"),
                () -> assertThat(tree.text()).isEqualTo("a"));
    }

    @Test
    @DisplayName("accepts the maximum glued token count of eight")
    void acceptsMaximumGluedCount() {
        final TokenBuffer tokens = SinkFixtures.buffer(
                "abcdefgh",
                List.of(
                        kind(TestKind.IDENT), kind(TestKind.IDENT), kind(TestKind.IDENT), kind(TestKind.IDENT),
                        kind(TestKind.IDENT), kind(TestKind.IDENT), kind(TestKind.IDENT), kind(TestKind.IDENT)),
                0, 1, 2, 3, 4, 5, 6, 7);
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.SHR), 0, 8);
        sink.token(kind(TestKind.EOF), 8, 1);
        sink.finishNode();

        final SyntaxTree tree = sink.finish();

        assertAll(
                () -> assertThat(tree.root().tokens().getFirst().text()).isEqualTo("abcdefgh"),
                () -> assertThat(tree.text()).isEqualTo("abcdefgh"));
    }

    @Test
    @DisplayName("carries leading trivia across a node opened after the preceding token")
    void carriesLeadingTriviaAcrossNodeBoundary() {
        final TokenBuffer tokens = SinkFixtures.buffer(
                "a\n b",
                List.of(
                        kind(TestKind.IDENT), kind(TestKind.NEWLINE),
                        kind(TestKind.WHITESPACE), kind(TestKind.IDENT)),
                0, 1, 2, 3);
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.IDENT), 0, 1);
        sink.startNode(kind(TestKind.ENTRY));
        sink.token(kind(TestKind.IDENT), 3, 1);
        sink.finishNode();
        sink.token(kind(TestKind.EOF), 4, 1);
        sink.finishNode();

        final SyntaxTree tree = sink.finish();
        final List<SyntaxToken> result = new ArrayList<>();
        tree.root().descendantTokens().forEach(result::add);

        assertAll(
                () -> assertThat(texts(result.get(0).trailingTrivia())).containsExactly("\n"),
                () -> assertThat(texts(result.get(1).leadingTrivia())).containsExactly(" "),
                () -> assertThat(tree.text()).isEqualTo("a\n b"));
    }

    @Test
    @DisplayName("uses BOM-free source coordinates while retaining source metadata")
    void usesBomFreeCoordinates() {
        final SourceText source = SourceText.of("bom.test", "a", 3);
        final SourceUnit unit = SourceUnit.standalone(source);
        final TokenBuffer tokens = TokenBuffer.builder(unit, SinkFixtures.tokens("").vocabulary())
                .add(kind(TestKind.IDENT), 0, 0)
                .build(1);

        final SyntaxTree tree = SinkFixtures.direct(tokens, TriviaPolicy.sameLine());

        assertAll(
                () -> assertThat(tokens.source().bomLength()).isEqualTo(3),
                () -> assertThat(tree.root().tokens().getFirst().range()).isEqualTo(TextRange.of(0, 1)),
                () -> assertThat(tree.text()).isEqualTo("a"));
    }

    @Test
    @DisplayName("uses the buffer unit by default and permits an explicitly detached tree")
    void configuresUnitAttachment() {
        final TokenBuffer tokens = SinkFixtures.tokens("a");
        final SyntaxTree attached = SinkFixtures.events(tokens).replay(GreenTreeSink.builder(tokens).build());
        final SyntaxTree detached = SinkFixtures.events(tokens).replay(
                GreenTreeSink.builder(tokens).unit(null).build());

        assertAll(
                () -> assertThat(attached.unit()).isEqualTo(tokens.unit().id()),
                () -> assertThat(detached.unit()).isNull(),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> detached.root().span())
                        .withMessage("tree is detached; attach a source unit with SyntaxTree.of(root, unit) or "
                                + "withUnit(unit)"));
    }

    @Test
    @DisplayName("shares an explicit cache and otherwise creates one cache per sink")
    void configuresCacheReuse() {
        final TokenBuffer tokens = SinkFixtures.tokens("a");
        final GreenCache shared = GreenCache.create();
        final GreenTreeSink.Builder sharedBuilder = GreenTreeSink.builder(tokens).cache(shared);
        final SyntaxTree sharedFirst = SinkFixtures.events(tokens).replay(sharedBuilder.build());
        final SyntaxTree sharedSecond = SinkFixtures.events(tokens).replay(sharedBuilder.build());
        final GreenTreeSink.Builder freshBuilder = GreenTreeSink.builder(tokens);
        final SyntaxTree freshFirst = SinkFixtures.events(tokens).replay(freshBuilder.build());
        final SyntaxTree freshSecond = SinkFixtures.events(tokens).replay(freshBuilder.build());

        assertAll(
                () -> assertThat(sharedFirst.root().tokens().getFirst().green())
                        .isSameAs(sharedSecond.root().tokens().getFirst().green()),
                () -> assertThat(freshFirst.root().tokens().getFirst().green())
                        .isNotSameAs(freshSecond.root().tokens().getFirst().green()));
    }

    @Test
    @DisplayName("allLeading keeps every token trailing list empty without losing text")
    void supportsAllLeadingPolicy() {
        final String input = "a + b";
        final SyntaxTree tree = SinkFixtures.parse(input, TriviaPolicy.allLeading());
        final List<SyntaxToken> tokens = tree.root().tokens();

        assertAll(
                () -> assertThat(tokens).allSatisfy(token -> assertThat(token.trailingTrivia()).isEmpty()),
                () -> assertThat(texts(tokens.get(1).leadingTrivia())).containsExactly(" "),
                () -> assertThat(texts(tokens.get(2).leadingTrivia())).containsExactly(" "),
                () -> assertThat(tree.text()).isEqualTo(input));
    }

    @Test
    @DisplayName("keeps a cross-piece CRLF and its selected line feed leading")
    void keepsSelectedCrossPieceCrLfLeading() {
        final TokenBuffer buffer = SinkFixtures.buffer(
                "a \r\nb",
                List.of(
                        kind(TestKind.IDENT), kind(TestKind.WHITESPACE),
                        kind(TestKind.NEWLINE), kind(TestKind.IDENT)),
                0, 1, 3, 4);

        final SyntaxTree tree = SinkFixtures.direct(
                buffer, TriviaPolicy.sameLine(KindSet.of(kind(TestKind.NEWLINE))));
        final List<SyntaxToken> tokens = tree.root().tokens();

        assertAll(
                () -> assertThat(tokens.getFirst().trailingTrivia()).isEmpty(),
                () -> assertThat(texts(tokens.get(1).leadingTrivia())).containsExactly(" \r", "\n"),
                () -> assertThat(tree.text()).isEqualTo("a \r\nb"));
    }

    @Test
    @DisplayName("reports bounded progress before finish and a terminal marker afterwards")
    void rendersLifecycleState() {
        final TokenBuffer tokens = SinkFixtures.tokens("");
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();

        assertAll(
                () -> assertThat(GreenTreeSink.builder(tokens).toString()).isEqualTo(
                        "GreenTreeSink.Builder[tokens=1, unit=attached, policy=default, cache=fresh, "
                                + "cancellation=none]"),
                () -> assertThat(GreenTreeSink.builder(tokens).triviaPolicy(TriviaPolicy.allLeading()).toString())
                        .isEqualTo("GreenTreeSink.Builder[tokens=1, unit=attached, policy=configured, cache=fresh, "
                                + "cancellation=none]"),
                () -> assertThat(sink.toString()).isEqualTo(
                        "GreenTreeSink[depth=0, raw=0/1, eof=false]"));
        sink.startNode(kind(TestKind.ROOT));
        sink.token(kind(TestKind.EOF), 0, 1);
        sink.finishNode();
        sink.finish();

        assertThat(sink.toString()).isEqualTo("GreenTreeSink finished");
    }

    @Test
    @DisplayName("rejects a token buffer whose covered range starts after zero")
    void rejectsShiftedTokenBuffer() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("shifted", "xxxa"));
        final TokenBuffer buffer = TokenBuffer.builder(unit, SinkFixtures.tokens("").vocabulary(), 3)
                .add(kind(TestKind.IDENT), 3, 0)
                .build(4);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> GreenTreeSink.builder(buffer))
                .withMessage("a lossless tree needs a token buffer that starts at offset 0, found startOffset 3");
    }

    /**
     * Copies positioned trivia text in list order.
     *
     * @param trivia positioned trivia pieces
     * @return exact text values
     */
    @NotNull
    private static List<String> texts(@NotNull final List<SyntaxTrivia> trivia) {
        return trivia.stream().map(SyntaxTrivia::text).toList();
    }
}

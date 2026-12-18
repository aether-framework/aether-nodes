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

package de.splatgames.aether.nodes.kit.lines.lexing;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.lex.LexContext;
import de.splatgames.aether.nodes.lex.Lexer;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.Tokenizer;
import de.splatgames.aether.nodes.parse.CompletedMarker;
import de.splatgames.aether.nodes.parse.Marker;
import de.splatgames.aether.nodes.parse.ParseOptions;
import de.splatgames.aether.nodes.parse.Parser;
import de.splatgames.aether.nodes.parse.TreeMode;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.nodes.syntax.SyntaxVerifier;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises joined and lossless lexing routes with diagnostics and a lossless syntax tree.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LexingRoutesScenarioTest {

    @Test
    @DisplayName("tokenizes registered logical text and renders a lexer error at its physical position")
    void tokenizesRegisteredLogicalText() throws IOException {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "key = va\\\nlue $\nnext = 1\n"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final SourceUnit joined = logical.register();
        final TokenBuffer tokens = Tokenizer.tokenize(joined, LexingTestSupport.VOCABULARY, scenarioLexer());
        final int valueIndex = tokenIndex(tokens, "value");
        final String rendered = render(DiagnosticList.of(tokens.diagnostics()), map);

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("key = value $\nnext = 1\n"),
                () -> assertThat(tokens.span(valueIndex)).isEqualTo(joined.span(6, 11)),
                () -> assertThat(logical.toSourceSpan(6, 11)).isEqualTo(physical.span(6, 13)),
                () -> assertThat(map.fileRange(tokens.span(valueIndex))).isEqualTo(physical.span(6, 13)),
                () -> assertThat(tokens.diagnostics()).hasSize(1),
                () -> assertThat(rendered).isEqualTo("""
                        error[AN0100]: unexpected character `$`
                         --> app.conf:2:5
                          |
                        2 | lue $
                          |     ^

                        error: aborting due to 1 previous error
                        """));
    }

    @Test
    @DisplayName("builds a lossless CST with continuation and whitespace trivia in physical coordinates")
    void buildsLosslessPhysicalTree() {
        final String text = "k = a\\\n  b\n";
        final SourceUnit unit = LexingTestSupport.unit(text);
        final TokenBuffer tokens = Tokenizer.tokenize(unit, LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()));
        final SyntaxTree tree = flatTree(tokens);
        final SyntaxToken a = syntaxToken(tree, "a");
        final SyntaxToken b = syntaxToken(tree, "b");

        assertAll(
                () -> assertThat(SyntaxDump.indented(tree.root())).isEqualTo("""
                        ROOT@0..11
                          IDENT@0..1 "k"
                          WS@1..2 " "
                          EQ@2..3 "="
                          WS@3..4 " "
                          IDENT@4..5 "a"
                          CONT@5..7 "\134\134\134n"
                          WS@7..9 "  "
                          IDENT@9..10 "b"
                          NEWLINE@10..11 "\\n"
                          EOF@11..11 ""
                        """),
                () -> assertThat(SyntaxVerifier.verify(tree, tokens)).isEmpty(),
                () -> assertThat(tree.text()).isEqualTo(text),
                () -> assertThat(a.trailingTrivia()).extracting(SyntaxTrivia::text).containsExactly("\\\n"),
                () -> assertThat(b.leadingTrivia()).extracting(SyntaxTrivia::text).containsExactly("  "),
                () -> assertThat(b.trailingTrivia()).extracting(SyntaxTrivia::text).containsExactly("\n"));
    }

    @Test
    @DisplayName("agrees on logical content between lossless tokens and joined text")
    void agreesAcrossRoutes() {
        final String text = "k = a\\\n  b\n";
        final SourceUnit unit = LexingTestSupport.unit(text);
        final TokenBuffer tokens = Tokenizer.tokenize(unit, LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()));
        final String withoutContinuation = withoutContinuations(tokens);
        final LogicalText logical = LogicalText.of(unit, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final SourceUnit blankUnit = LexingTestSupport.unit("a\\\n\nb");
        final TokenBuffer blankTokens = Tokenizer.tokenize(blankUnit, LexingTestSupport.VOCABULARY,
                LexingTestSupport.continuationLexer(Continuation.backslash()));
        final String blankWithoutContinuation = withoutContinuations(blankTokens);
        final LogicalText blankLogical = LogicalText.of(blankUnit, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());

        assertAll(
                () -> assertThat(withoutContinuation).isEqualTo("k = a  b\n"),
                () -> assertThat(logical.text()).isEqualTo(withoutContinuation),
                () -> assertThat(blankWithoutContinuation).isEqualTo("a\nb"),
                () -> assertThat(blankLogical.text()).isEqualTo(blankWithoutContinuation));
    }

    /**
     * Creates the grouped identifier lexer used by the joined-route diagnostic scenario.
     *
     * @return the scenario lexer
     */
    @NotNull
    private static Lexer scenarioLexer() {
        return Lexer.of(LexingTestSupport.KINDS, (@NotNull final LexContext context) -> {
            if (context.atEnd()) {
                return LexingTestSupport.TestKind.EOF;
            }
            final int current = context.peek();
            if (Character.isLetterOrDigit(current)) {
                do {
                    context.advance();
                } while (Character.isLetterOrDigit(context.peek()));
                return LexingTestSupport.TestKind.IDENT;
            }
            if (current == ' ' || current == '\t') {
                do {
                    context.advance();
                } while (context.peek() == ' ' || context.peek() == '\t');
                return LexingTestSupport.TestKind.WS;
            }
            if (LineLexing.eatTerminator(context)) {
                return LexingTestSupport.TestKind.NEWLINE;
            }
            if (current == '=') {
                context.advance();
                return LexingTestSupport.TestKind.EQ;
            }
            if (current == '$') {
                context.error(LexCodes.UNEXPECTED_CHARACTER, Message.text("unexpected character `$`"));
            }
            context.advance();
            return LexingTestSupport.TestKind.OTHER;
        });
    }

    /**
     * Parses every significant token into one flat root and replays it into a green tree sink.
     *
     * @param tokens the lossless physical token buffer
     * @return the syntax tree
     */
    @NotNull
    private static SyntaxTree flatTree(@NotNull final TokenBuffer tokens) {
        final Parser parser = Parser.create(tokens, ParseOptions.forTests().withTreeMode(TreeMode.EVENTS),
                Diagnostics.create());
        final Marker marker = parser.open();
        while (!parser.atEof()) {
            parser.bump();
        }
        final CompletedMarker completed = marker.complete(
                LexingTestSupport.KINDS.kind(LexingTestSupport.TestKind.ROOT));
        if (completed.kind() != LexingTestSupport.KINDS.kind(LexingTestSupport.TestKind.ROOT)) {
            throw new AssertionError("flat root completed with another kind");
        }
        return parser.finish().replay(GreenTreeSink.builder(tokens).build());
    }

    /**
     * Reconstructs joined text by dropping physical continuation tokens.
     *
     * @param tokens the lossless physical tokens
     * @return all non-continuation token text in source order
     */
    @NotNull
    private static String withoutContinuations(@NotNull final TokenBuffer tokens) {
        final StringBuilder result = new StringBuilder(tokens.unit().length());
        for (int index = 0; index < tokens.size(); index++) {
            final LexingTestSupport.TestKind kind = LexingTestSupport.KINDS.require(tokens.kind(index));
            if (kind != LexingTestSupport.TestKind.CONT && kind != LexingTestSupport.TestKind.EOF) {
                result.append(tokens.text(index));
            }
        }
        return result.toString();
    }

    /**
     * Finds a token-buffer index by its exact text.
     *
     * @param tokens the token buffer to search
     * @param text the exact token text
     * @return the matching token index
     * @throws AssertionError if no token matches
     */
    private static int tokenIndex(@NotNull final TokenBuffer tokens, @NotNull final String text) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.textEquals(index, text)) {
                return index;
            }
        }
        throw new AssertionError("missing token text: " + text);
    }

    /**
     * Finds a significant syntax token by its exact text.
     *
     * @param tree the syntax tree to search
     * @param text the exact token text
     * @return the matching syntax token
     * @throws AssertionError if no token matches
     */
    @NotNull
    private static SyntaxToken syntaxToken(@NotNull final SyntaxTree tree, @NotNull final String text) {
        for (final SyntaxToken token : tree.root().tokens()) {
            if (token.text().equals(text)) {
                return token;
            }
        }
        throw new AssertionError("missing syntax token text: " + text);
    }

    /**
     * Renders diagnostics with deterministic test settings.
     *
     * @param diagnostics the diagnostics to render
     * @param map the source map containing their units
     * @return the rendered text
     * @throws IOException if the in-memory appendable rejects output
     */
    @NotNull
    private static String render(@NotNull final DiagnosticList diagnostics,
                                 @NotNull final SourceMap map) throws IOException {
        final StringBuilder output = new StringBuilder();
        HumanRenderer.forTesting().renderAll(diagnostics, map, output);
        return output.toString();
    }
}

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
import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import de.splatgames.aether.nodes.syntax.green.GreenTrivia;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact-text, raw-boundary, surrogate and fresh-reparse syntax checks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxVerifierTest {

    /**
     * Zero-width significant kind used to prove empty chunks do not hide adjacent surrogate halves.
     */
    @NotNull
    private static final SyntaxKind VIRTUAL = SyntaxFixtures.REGISTRY.register(
            "test", "VERIFIER_VIRTUAL", KindSpec.virtual());

    /**
     * Vocabulary covering the shared syntax fixture registry.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = Vocabulary.builder(SyntaxFixtures.REGISTRY)
            .eof(SyntaxFixtures.EOF)
            .errorToken(SyntaxFixtures.BAD)
            .errorNode(SyntaxFixtures.ERROR_NODE)
            .build();

    @Test
    @DisplayName("accepts a sink-built lossless tree in all three verifier modes")
    void acceptsCleanTree() {
        final TokenBuffer tokens = configTokens();
        final SyntaxTree tree = sinkTree(tokens);

        assertAll(
                () -> assertThat(SyntaxVerifier.verify(tree, tokens)).isEmpty(),
                () -> assertThat(SyntaxVerifier.verifyText(tree, "a = 1 # c\nb = 2\n")).isEmpty(),
                () -> assertThat(SyntaxVerifier.verifyReparse(tree, _ -> sinkTree(configTokens()))).isEmpty());
    }

    @Test
    @DisplayName("AN0301 reports the first differing UTF-16 unit with literal excerpts")
    void reportsTextMismatch() {
        final TokenBuffer tokens = expressionTokens("a = 1");
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(
                                SyntaxFixtures.IDENT, "a", List.of(), List.of(space())),
                        GreenToken.of(
                                SyntaxFixtures.EQ, "=", List.of(), List.of(space())),
                        GreenToken.of(SyntaxFixtures.INT, "2"),
                        GreenToken.of(SyntaxFixtures.EOF, ""))));

        final List<SyntaxProblem> problems = SyntaxVerifier.verify(tree, tokens);

        assertThat(problems).containsExactly(new SyntaxProblem(
                SyntaxCodes.LOSSLESS_MISMATCH,
                TextRange.empty(4),
                "tree text differs from the source text at offset 4: expected `1`, found `2`"));
    }

    @Test
    @DisplayName("AN0301 fills one bounded found excerpt across multiple tree chunks")
    void reportsBoundedTextExcerptAcrossChunks() {
        final SyntaxTree tree = flatTree(
                GreenToken.of(SyntaxFixtures.IDENT, "bbbbbbbb"),
                GreenToken.of(SyntaxFixtures.IDENT, "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"));

        final SyntaxProblem problem = SyntaxVerifier.verifyText(
                tree, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa").getFirst();

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.LOSSLESS_MISMATCH,
                TextRange.empty(0),
                "tree text differs from the source text at offset 0: expected `aaaaaaaaaaaaaaaa`, "
                        + "found `bbbbbbbbbbbbbbbb`"));
    }

    @Test
    @DisplayName("AN0301 reports literal shorter and longer length mismatches")
    void reportsLengthMismatches() {
        final SyntaxTree shorter = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "ab"));
        final SyntaxTree longer = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "abc"));

        assertAll(
                () -> assertThat(SyntaxVerifier.verifyText(shorter, "abc")).containsExactly(new SyntaxProblem(
                        SyntaxCodes.LOSSLESS_MISMATCH,
                        TextRange.empty(2),
                        "tree text differs from the source text at offset 2: expected `c`, found ``")),
                () -> assertThat(SyntaxVerifier.verifyText(longer, "ab")).containsExactly(new SyntaxProblem(
                        SyntaxCodes.LOSSLESS_MISMATCH,
                        TextRange.empty(2),
                        "tree text differs from the source text at offset 2: expected ``, found `c`")));
    }

    @Test
    @DisplayName("AN0302 reports a tree token that swallows raw trivia")
    void reportsTriviaInsideTreeTokenRange() {
        final TokenBuffer tokens = buffer(
                "a b",
                List.of(SyntaxFixtures.IDENT, SyntaxFixtures.WHITESPACE, SyntaxFixtures.IDENT),
                0, 1, 2);
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(SyntaxFixtures.IDENT, "a "),
                        GreenToken.of(SyntaxFixtures.IDENT, "b"),
                        GreenToken.of(SyntaxFixtures.EOF, ""))));

        final SyntaxProblem problem = only(SyntaxVerifier.verify(tree, tokens), SyntaxCodes.TOKEN_BOUNDARY_MISMATCH);

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.TOKEN_BOUNDARY_MISMATCH,
                TextRange.of(0, 2),
                "token 0 (`test:IDENT`) spans `0..2` in the tree but `0..1` in the token buffer"));
    }

    @Test
    @DisplayName("AN0302 reports a significant raw token when the tree has no tokens")
    void reportsMissingTreeToken() {
        final TokenBuffer tokens = buffer("a", List.of(SyntaxFixtures.IDENT), 0);
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE, List.of(GreenNode.of(SyntaxFixtures.ENTRY, List.of()))));

        final SyntaxProblem problem = only(SyntaxVerifier.verify(tree, tokens), SyntaxCodes.TOKEN_BOUNDARY_MISMATCH);

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.TOKEN_BOUNDARY_MISMATCH,
                TextRange.empty(0),
                "token 0 (`test:IDENT`) spans `absent` in the tree but `0..1` in the token buffer"));
    }

    @Test
    @DisplayName("AN0302 reports a tree token after all raw tokens were consumed")
    void reportsMissingBufferToken() {
        final TokenBuffer tokens = buffer("a", List.of(SyntaxFixtures.IDENT), 0);
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(SyntaxFixtures.IDENT, "a"),
                        GreenToken.of(SyntaxFixtures.EOF, ""),
                        GreenToken.of(SyntaxFixtures.IDENT, "b"))));

        final SyntaxProblem problem = only(SyntaxVerifier.verify(tree, tokens), SyntaxCodes.TOKEN_BOUNDARY_MISMATCH);

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.TOKEN_BOUNDARY_MISMATCH,
                TextRange.of(1, 2),
                "token 2 (`test:IDENT`) spans `1..2` in the tree but `absent` in the token buffer"));
    }

    @Test
    @DisplayName("AN0302 accepts one tree token spanning adjacent significant raw tokens")
    void acceptsGluedTokenBoundary() {
        final TokenBuffer tokens = buffer(
                "ab", List.of(SyntaxFixtures.IDENT, SyntaxFixtures.IDENT), 0, 1);
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(SyntaxFixtures.IDENT, "ab"),
                        GreenToken.of(SyntaxFixtures.EOF, ""))));

        assertThat(SyntaxVerifier.verify(tree, tokens))
                .noneMatch(problem -> problem.code() == SyntaxCodes.TOKEN_BOUNDARY_MISMATCH);
    }

    @Test
    @DisplayName("AN0304 crosses a zero-width token to report a split surrogate")
    void reportsSplitSurrogate() {
        final String text = "😀";
        final TokenBuffer tokens = buffer(
                text, List.of(SyntaxFixtures.IDENT, SyntaxFixtures.IDENT), 0, 1);
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(SyntaxFixtures.IDENT, text.substring(0, 1)),
                        GreenToken.of(VIRTUAL, ""),
                        GreenToken.of(SyntaxFixtures.IDENT, text.substring(1, 2)),
                        GreenToken.of(SyntaxFixtures.EOF, ""))));

        final SyntaxProblem problem = only(SyntaxVerifier.verify(tree, tokens), SyntaxCodes.SPLIT_SURROGATE);

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.SPLIT_SURROGATE,
                TextRange.empty(1),
                "token boundary at offset 1 splits a surrogate pair"));
        assertThat(SyntaxVerifier.verifyText(tree, text)).isEmpty();
    }

    @Test
    @DisplayName("verify returns at most one problem per check in code order")
    void ordersIndependentProblemsByCode() {
        final TokenBuffer tokens = buffer(
                "😀", List.of(SyntaxFixtures.IDENT, SyntaxFixtures.IDENT), 0, 1);
        final SyntaxTree tree = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(SyntaxFixtures.IDENT, "x" + "😀".substring(0, 1)),
                        GreenToken.of(SyntaxFixtures.IDENT, "😀".substring(1, 2)),
                        GreenToken.of(SyntaxFixtures.EOF, ""))));

        assertThat(SyntaxVerifier.verify(tree, tokens).stream().map(SyntaxProblem::code).toList())
                .containsExactly(
                        SyntaxCodes.LOSSLESS_MISMATCH,
                        SyntaxCodes.TOKEN_BOUNDARY_MISMATCH,
                        SyntaxCodes.SPLIT_SURROGATE);
    }

    @Test
    @DisplayName("AN0303 reports a root kind mismatch at the root path")
    void reportsReparseRootKindMismatch() {
        final SyntaxTree original = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "a"));
        final SyntaxTree fresh = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.ENTRY, List.of(GreenToken.of(SyntaxFixtures.IDENT, "a"))));

        final SyntaxProblem problem = SyntaxVerifier.verifyReparse(original, _ -> fresh).getFirst();

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.REPARSE_MISMATCH,
                TextRange.of(0, 1),
                "edited tree differs from a fresh parse at FILE: expected `test:FILE`, found `test:ENTRY`"));
    }

    @Test
    @DisplayName("AN0303 qualifies distinct token kinds that share a simple name")
    void qualifiesSameNamedKindsFromDifferentNamespaces() {
        final KindRegistry registry = KindRegistry.create();
        final SyntaxKind expectedKind = registry.register("expected", "IDENT", KindSpec.token());
        final SyntaxKind foundKind = registry.register("found", "IDENT", KindSpec.token());
        final SyntaxTree original = flatTree(GreenToken.of(expectedKind, "a"));
        final SyntaxTree fresh = flatTree(GreenToken.of(foundKind, "a"));

        final SyntaxProblem problem = SyntaxVerifier.verifyReparse(original, _ -> fresh).getFirst();

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.REPARSE_MISMATCH,
                TextRange.of(0, 1),
                "edited tree differs from a fresh parse at FILE/IDENT[0]: expected `expected:IDENT`, "
                        + "found `found:IDENT`"));
    }

    @Test
    @DisplayName("AN0303 reports node-token category mismatch at a child path")
    void reportsReparseCategoryMismatch() {
        final SyntaxTree original = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(GreenNode.of(
                        SyntaxFixtures.ENTRY, List.of(GreenToken.of(SyntaxFixtures.IDENT, "a"))))));
        final SyntaxTree fresh = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "a"));

        final SyntaxProblem problem = SyntaxVerifier.verifyReparse(original, _ -> fresh).getFirst();

        assertThat(problem.message()).isEqualTo(
                "edited tree differs from a fresh parse at FILE/ENTRY[0]: expected `node test:ENTRY`, "
                        + "found `token test:IDENT`");
    }

    @Test
    @DisplayName("AN0303 reports child-count mismatch before descending")
    void reportsReparseChildCountMismatch() {
        final SyntaxTree original = SyntaxTree.detached(GreenNode.of(
                SyntaxFixtures.FILE,
                List.of(
                        GreenToken.of(SyntaxFixtures.IDENT, "a"),
                        GreenToken.of(SyntaxFixtures.EOF, ""))));
        final SyntaxTree fresh = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "a"));

        final SyntaxProblem problem = SyntaxVerifier.verifyReparse(original, _ -> fresh).getFirst();

        assertThat(problem).isEqualTo(new SyntaxProblem(
                SyntaxCodes.REPARSE_MISMATCH,
                TextRange.empty(1),
                "edited tree differs from a fresh parse at FILE: expected `test:FILE with 2 children`, "
                        + "found `test:FILE with 1 child`"));
    }

    @Test
    @DisplayName("AN0303 reports token text mismatch with bounded quoted text")
    void reportsReparseTokenTextMismatch() {
        final SyntaxTree original = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "abc"));
        final SyntaxTree fresh = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "abd"));

        final SyntaxProblem problem = SyntaxVerifier.verifyReparse(original, _ -> fresh).getFirst();

        assertThat(problem.message()).isEqualTo(
                "edited tree differs from a fresh parse at FILE/IDENT[0]: expected `test:IDENT \"abc\"`, "
                        + "found `test:IDENT \"abd\"`");
    }

    @Test
    @DisplayName("AN0303 truncates long token spellings in a reparse mismatch")
    void reportsBoundedReparseTokenTextMismatch() {
        final SyntaxTree original = flatTree(GreenToken.of(
                SyntaxFixtures.IDENT, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"));
        final SyntaxTree fresh = flatTree(GreenToken.of(
                SyntaxFixtures.IDENT, "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"));

        final SyntaxProblem problem = SyntaxVerifier.verifyReparse(original, _ -> fresh).getFirst();

        assertThat(problem.message()).isEqualTo(
                "edited tree differs from a fresh parse at FILE/IDENT[0]: expected "
                        + "`test:IDENT \"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa...\"`, found "
                        + "`test:IDENT \"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb...\"`");
    }

    @Test
    @DisplayName("AN0303 reports trivia count and piece mismatches in side order")
    void reportsReparseTriviaMismatches() {
        final GreenTrivia space = space();
        final GreenTrivia comment = new GreenTrivia(SyntaxFixtures.COMMENT, "#");
        final SyntaxTree countOriginal = flatTree(GreenToken.of(
                SyntaxFixtures.IDENT, "a", List.of(space, comment), List.of()));
        final SyntaxTree countFresh = flatTree(GreenToken.of(
                SyntaxFixtures.IDENT, "a", List.of(space), List.of()));
        final SyntaxTree pieceOriginal = flatTree(GreenToken.of(
                SyntaxFixtures.IDENT, "a", List.of(), List.of(space)));
        final SyntaxTree pieceFresh = flatTree(GreenToken.of(
                SyntaxFixtures.IDENT, "a", List.of(), List.of(comment)));

        final SyntaxProblem count = SyntaxVerifier.verifyReparse(countOriginal, _ -> countFresh).getFirst();
        final SyntaxProblem piece = SyntaxVerifier.verifyReparse(pieceOriginal, _ -> pieceFresh).getFirst();

        assertAll(
                () -> assertThat(count.message()).isEqualTo(
                        "edited tree differs from a fresh parse at FILE/IDENT[0]: expected "
                                + "`2 leading trivia pieces`, found `1 leading trivia piece`"),
                () -> assertThat(piece.message()).isEqualTo(
                        "edited tree differs from a fresh parse at FILE/IDENT[0]: expected "
                                + "`trailing trivia 0 test:WHITESPACE \" \"`, found "
                                + "`trailing trivia 0 test:COMMENT \"#\"`"));
    }

    @Test
    @DisplayName("verifyReparse rejects null parser results and propagates parser exceptions unchanged")
    void handlesParserFailures() {
        final SyntaxTree tree = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "a"));
        final IllegalArgumentException failure = new IllegalArgumentException("parse failed");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SyntaxVerifier.verifyReparse(tree, _ -> null))
                        .withMessage("parser returned null for the tree's text"),
                () -> assertThatThrownBy(() -> SyntaxVerifier.verifyReparse(tree, _ -> {
                    throw failure;
                })).isSameAs(failure));
    }

    @Test
    @DisplayName("all cancellable entry points abort at their bounded polling interval")
    void supportsCancellation() {
        final TokenBuffer tokens = wideBuffer(1_100);
        final SyntaxTree tree = sinkTree(tokens);
        final Cancellation cancellation = () -> true;

        assertAll(
                () -> assertThatThrownBy(() -> SyntaxVerifier.verify(tree, tokens, cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> SyntaxVerifier.verifyText(tree, tree.text(), cancellation))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> SyntaxVerifier.verifyReparse(
                        tree, _ -> sinkTree(wideBuffer(1_100)), cancellation))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("short verifier forms equal long forms using Cancellation.NONE")
    void shortFormsUseNoCancellation() {
        final TokenBuffer tokens = configTokens();
        final SyntaxTree tree = sinkTree(tokens);

        assertAll(
                () -> assertThat(SyntaxVerifier.verify(tree, tokens))
                        .isEqualTo(SyntaxVerifier.verify(tree, tokens, Cancellation.NONE)),
                () -> assertThat(SyntaxVerifier.verifyText(tree, tree.text()))
                        .isEqualTo(SyntaxVerifier.verifyText(tree, tree.text(), Cancellation.NONE)),
                () -> assertThat(SyntaxVerifier.verifyReparse(tree, _ -> sinkTree(configTokens())))
                        .isEqualTo(SyntaxVerifier.verifyReparse(
                                tree, _ -> sinkTree(configTokens()), Cancellation.NONE)));
    }

    @Test
    @DisplayName("all verifier entry points return fresh unmodifiable result lists")
    void returnsFreshUnmodifiableResults() {
        final TokenBuffer tokens = configTokens();
        final SyntaxTree tree = sinkTree(tokens);
        final List<SyntaxProblem> verified = SyntaxVerifier.verify(tree, tokens);
        final List<SyntaxProblem> verifiedAgain = SyntaxVerifier.verify(tree, tokens);
        final List<SyntaxProblem> text = SyntaxVerifier.verifyText(tree, tree.text());
        final List<SyntaxProblem> textAgain = SyntaxVerifier.verifyText(tree, tree.text());
        final List<SyntaxProblem> reparsed = SyntaxVerifier.verifyReparse(tree, _ -> tree);
        final List<SyntaxProblem> reparsedAgain = SyntaxVerifier.verifyReparse(tree, _ -> tree);

        assertAll(
                () -> assertThat(verified).isNotSameAs(verifiedAgain),
                () -> assertThat(text).isNotSameAs(textAgain),
                () -> assertThat(reparsed).isNotSameAs(reparsedAgain),
                () -> assertThatThrownBy(() -> verified.add(new SyntaxProblem(
                        SyntaxCodes.LOSSLESS_MISMATCH, TextRange.empty(0), "failure")))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> text.add(new SyntaxProblem(
                        SyntaxCodes.LOSSLESS_MISMATCH, TextRange.empty(0), "failure")))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> reparsed.add(new SyntaxProblem(
                        SyntaxCodes.REPARSE_MISMATCH, TextRange.empty(0), "failure")))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("verify rejects a buffer whose covered range starts after zero")
    void rejectsShiftedBuffer() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("shifted", "xxxa"));
        final TokenBuffer tokens = TokenBuffer.builder(unit, VOCABULARY, 3)
                .add(SyntaxFixtures.IDENT, 3, 0)
                .build(4);
        final SyntaxTree tree = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "a"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> SyntaxVerifier.verify(tree, tokens))
                .withMessage("a lossless tree needs a token buffer that starts at offset 0, found startOffset 3");
    }

    @Test
    @DisplayName("all public verifier methods reject each null reference parameter")
    void rejectsNullParameters() {
        final TokenBuffer tokens = buffer("a", List.of(SyntaxFixtures.IDENT), 0);
        final SyntaxTree tree = sinkTree(tokens);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxVerifier.verify(null, tokens))
                        .withMessage("tree"),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxVerifier.verify(tree, null))
                        .withMessage("tokens"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SyntaxVerifier.verify(tree, tokens, null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxVerifier.verifyText(null, "a"))
                        .withMessage("tree"),
                () -> assertThatNullPointerException().isThrownBy(() -> SyntaxVerifier.verifyText(tree, null))
                        .withMessage("expectedText"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SyntaxVerifier.verifyText(tree, "a", null))
                        .withMessage("cancellation"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SyntaxVerifier.verifyReparse(null, _ -> tree))
                        .withMessage("tree"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SyntaxVerifier.verifyReparse(tree, null))
                        .withMessage("parser"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SyntaxVerifier.verifyReparse(tree, _ -> tree, null))
                        .withMessage("cancellation"));
    }

    @Test
    @DisplayName("repeated verification returns equal ordered problem lists")
    void isDeterministic() {
        final TokenBuffer tokens = expressionTokens("a = 1");
        final SyntaxTree tree = flatTree(GreenToken.of(SyntaxFixtures.IDENT, "wrong"));

        assertThat(SyntaxVerifier.verify(tree, tokens)).isEqualTo(SyntaxVerifier.verify(tree, tokens));
    }

    /**
     * Returns the only problem carrying one requested code.
     *
     * @param problems the verifier result
     * @param code the code to select
     * @return the sole matching problem
     */
    @NotNull
    private static SyntaxProblem only(@NotNull final List<SyntaxProblem> problems,
                                      @NotNull final SyntaxCodes code) {
        final List<SyntaxProblem> matching = problems.stream()
                .filter(problem -> problem.code() == code)
                .toList();
        assertThat(matching).hasSize(1);
        return matching.getFirst();
    }

    /**
     * Creates one standard space trivia value.
     *
     * @return immutable whitespace trivia
     */
    @NotNull
    private static GreenTrivia space() {
        return new GreenTrivia(SyntaxFixtures.WHITESPACE, " ");
    }

    /**
     * Wraps supplied green tokens in the fixture file root.
     *
     * @param tokens root children
     * @return a detached tree
     */
    @NotNull
    private static SyntaxTree flatTree(@NotNull final GreenToken... tokens) {
        return SyntaxTree.detached(GreenNode.of(SyntaxFixtures.FILE, List.of(tokens)));
    }

    /**
     * Drives every significant raw token through a flat green-tree sink.
     *
     * @param tokens the complete token buffer
     * @return the attached lossless tree
     */
    @NotNull
    private static SyntaxTree sinkTree(@NotNull final TokenBuffer tokens) {
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).build();
        sink.startNode(SyntaxFixtures.FILE);
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.isTrivia(index)) {
                sink.token(tokens.kind(index), index, 1);
            }
        }
        sink.finishNode();
        return sink.finish();
    }

    /**
     * Builds the canonical two-entry configuration token buffer.
     *
     * @return tokens for {@code a = 1 # c\nb = 2\n}
     */
    @NotNull
    private static TokenBuffer configTokens() {
        return buffer(
                "a = 1 # c\nb = 2\n",
                List.of(
                        SyntaxFixtures.IDENT,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.EQ,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.INT,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.COMMENT,
                        SyntaxFixtures.NEWLINE,
                        SyntaxFixtures.IDENT,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.EQ,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.INT,
                        SyntaxFixtures.NEWLINE),
                0, 1, 2, 3, 4, 5, 6, 9, 10, 11, 12, 13, 14, 15);
    }

    /**
     * Builds tokens for the three-significant-token expression fixture.
     *
     * @param text the exact five-unit source text
     * @return the token buffer
     */
    @NotNull
    private static TokenBuffer expressionTokens(@NotNull final String text) {
        return buffer(
                text,
                List.of(
                        SyntaxFixtures.IDENT,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.EQ,
                        SyntaxFixtures.WHITESPACE,
                        SyntaxFixtures.INT),
                0, 1, 2, 3, 4);
    }

    /**
     * Builds one significant raw token per source unit for cancellation tests.
     *
     * @param count the positive token count
     * @return the complete token buffer
     */
    @NotNull
    private static TokenBuffer wideBuffer(final int count) {
        final String text = "a".repeat(count);
        final List<SyntaxKind> kinds = new ArrayList<>(count);
        final int[] starts = new int[count];
        for (int index = 0; index < count; index++) {
            kinds.add(SyntaxFixtures.IDENT);
            starts[index] = index;
        }
        return buffer(text, kinds, starts);
    }

    /**
     * Creates a token buffer from explicit non-EOF kinds and starts.
     *
     * @param text the complete source text
     * @param kinds non-EOF raw kinds
     * @param starts starts parallel to {@code kinds}
     * @return a validated token buffer with EOF appended
     */
    @NotNull
    private static TokenBuffer buffer(@NotNull final String text, @NotNull final List<SyntaxKind> kinds,
                                      @NotNull final int... starts) {
        if (kinds.size() != starts.length) {
            throw new IllegalArgumentException("kinds and starts must have equal lengths");
        }
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("verifier.test", text));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, VOCABULARY);
        for (int index = 0; index < starts.length; index++) {
            builder.add(kinds.get(index), starts[index], 0);
        }
        return builder.build(text.length());
    }
}

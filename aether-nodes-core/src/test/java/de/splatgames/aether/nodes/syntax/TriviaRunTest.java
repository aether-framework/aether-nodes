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

import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.green.GreenTreeSink;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the policy-facing token-buffer trivia-run view through a real sink.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TriviaRunTest {

    /**
     * Documentation-comment kind used only by run-view tests.
     */
    @NotNull
    private static final SyntaxKind DOC = SyntaxFixtures.REGISTRY.register(
            "test", "RUN_DOC", KindSpec.docComment());

    /**
     * Raw greater-than kind used by the glued-token case.
     */
    @NotNull
    private static final SyntaxKind GT = SyntaxFixtures.REGISTRY.register(
            "test", "RUN_GT", KindSpec.fixed(">"));

    /**
     * Parser-recorded glued kind.
     */
    @NotNull
    private static final SyntaxKind SHR = SyntaxFixtures.REGISTRY.register(
            "test", "RUN_SHR", KindSpec.token());

    /**
     * Vocabulary covering the append-only syntax fixture registry.
     */
    @NotNull
    private static final Vocabulary VOCABULARY = Vocabulary.builder(SyntaxFixtures.REGISTRY)
            .eof(SyntaxFixtures.EOF)
            .errorToken(SyntaxFixtures.BAD)
            .errorNode(SyntaxFixtures.ERROR_NODE)
            .build();

    @Test
    @DisplayName("exposes exact pieces, total text and cached concatenation during the callback")
    @SuppressWarnings("ReferenceEquality")
    void exposesRunContents() {
        final List<Object> captured = new ArrayList<>();
        final TriviaPolicy policy = run -> {
            captured.add(run.pieceCount());
            captured.add(run.kind(0));
            captured.add(run.kind(1));
            captured.add(run.kind(2));
            captured.add(run.text(0).toString());
            captured.add(run.text(1).toString());
            captured.add(run.text(2).toString());
            captured.add(run.length());
            final CharSequence first = run.text();
            final CharSequence second = run.text();
            captured.add(first.toString());
            captured.add(first == second);
            return 0;
        };
        final TokenBuffer tokens = buffer(
                "a /// docs\nb",
                List.of(
                        SyntaxFixtures.IDENT, SyntaxFixtures.WHITESPACE,
                        DOC, SyntaxFixtures.NEWLINE, SyntaxFixtures.IDENT),
                0, 1, 2, 10, 11);

        direct(tokens, policy);

        assertThat(captured).containsExactly(
                3,
                SyntaxFixtures.WHITESPACE,
                DOC,
                SyntaxFixtures.NEWLINE,
                " ", "/// docs", "\n", 10, " /// docs\n", true);
    }

    @Test
    @DisplayName("rejects zero-width trivia before a policy can receive a run")
    void rejectsZeroWidthTrivia() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("trivia-run.test", "a"));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, VOCABULARY);
        builder.add(SyntaxFixtures.IDENT, 0, 0);
        builder.add(SyntaxFixtures.WHITESPACE, 1, 0);

        assertThatIllegalStateException().isThrownBy(() -> builder.build(1))
                .withMessage("token buffer invariant T3 violated at token 1: non-virtual token has zero width at 1");
    }

    @Test
    @DisplayName("reports the parser-recorded previous kind and raw next kind")
    void distinguishesPreviousAndNextKinds() {
        final List<SyntaxKind> captured = new ArrayList<>();
        final TokenBuffer tokens = buffer(
                ">> b",
                List.of(GT, GT, SyntaxFixtures.WHITESPACE, SyntaxFixtures.IDENT),
                0, 1, 2, 3);
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).triviaPolicy(run -> {
            captured.add(run.previousTokenKind());
            captured.add(run.nextTokenKind());
            return run.length();
        }).build();
        sink.startNode(SyntaxFixtures.FILE);
        sink.token(SHR, 0, 2);
        sink.token(SyntaxFixtures.IDENT, 3, 1);
        sink.token(SyntaxFixtures.EOF, 4, 1);
        sink.finishNode();
        sink.finish();

        assertThat(captured).containsExactly(SHR, SyntaxFixtures.IDENT);
    }

    @Test
    @DisplayName("reports EOF as the next raw kind for final trivia")
    void exposesEofAsNextKind() {
        final SyntaxKind[] next = new SyntaxKind[1];
        final TriviaPolicy policy = run -> {
            next[0] = run.nextTokenKind();
            return run.length();
        };
        final TokenBuffer tokens = buffer(
                "a ", List.of(SyntaxFixtures.IDENT, SyntaxFixtures.WHITESPACE), 0, 1);

        direct(tokens, policy);

        assertThat(next[0]).isSameAs(SyntaxFixtures.EOF);
    }

    @Test
    @DisplayName("rejects negative and past-end piece indices during the callback")
    void rejectsInvalidPieceIndices() {
        final Throwable[] failures = new Throwable[2];
        final TriviaPolicy policy = run -> {
            try {
                run.kind(-1);
            } catch (final Throwable failure) {
                failures[0] = failure;
            }
            try {
                run.text(run.pieceCount());
            } catch (final Throwable failure) {
                failures[1] = failure;
            }
            return 0;
        };
        final TokenBuffer tokens = buffer(
                "a b",
                List.of(SyntaxFixtures.IDENT, SyntaxFixtures.WHITESPACE, SyntaxFixtures.IDENT),
                0, 1, 2);

        direct(tokens, policy);

        assertAll(
                () -> assertThat(failures[0]).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThat(failures[1]).isInstanceOf(IndexOutOfBoundsException.class));
    }

    /**
     * Creates one complete token buffer over explicit non-EOF kinds and starts.
     *
     * @param text the complete source text
     * @param kinds the raw non-EOF kinds
     * @param starts the raw token starts
     * @return a validated buffer with EOF appended
     */
    @NotNull
    private static TokenBuffer buffer(@NotNull final String text, @NotNull final List<SyntaxKind> kinds,
                                      @NotNull final int... starts) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("trivia-run.test", text));
        final TokenBuffer.Builder builder = TokenBuffer.builder(unit, VOCABULARY);
        for (int index = 0; index < kinds.size(); index++) {
            builder.add(kinds.get(index), starts[index], 0);
        }
        return builder.build(text.length());
    }

    /**
     * Replays every significant raw token directly through one root.
     *
     * @param tokens the complete token buffer
     * @param policy the policy under test
     */
    private static void direct(@NotNull final TokenBuffer tokens, @NotNull final TriviaPolicy policy) {
        final GreenTreeSink sink = GreenTreeSink.builder(tokens).triviaPolicy(policy).build();
        sink.startNode(SyntaxFixtures.FILE);
        for (int index = 0; index < tokens.size(); index++) {
            if (!tokens.isTrivia(index)) {
                sink.token(tokens.kind(index), index, 1);
            }
        }
        sink.finishNode();
        sink.finish();
    }
}

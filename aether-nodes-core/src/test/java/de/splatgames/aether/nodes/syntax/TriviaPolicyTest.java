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

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the built-in trivia policies over exact piece and terminator boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TriviaPolicyTest {

    /**
     * Registry owning every ordinary test-run kind.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * Significant kind preceding each run.
     */
    @NotNull
    private static final SyntaxKind IDENT = REGISTRY.register("test", "IDENT", KindSpec.token());

    /**
     * Significant kind following each run.
     */
    @NotNull
    private static final SyntaxKind NEXT = REGISTRY.register("test", "NEXT", KindSpec.token());

    /**
     * Ordinary whitespace trivia kind.
     */
    @NotNull
    private static final SyntaxKind WHITESPACE = REGISTRY.register("test", "WHITESPACE", KindSpec.trivia());

    /**
     * Line-ending trivia kind.
     */
    @NotNull
    private static final SyntaxKind NEWLINE = REGISTRY.register("test", "NEWLINE", KindSpec.trivia());

    /**
     * Documentation-comment trivia kind.
     */
    @NotNull
    private static final SyntaxKind DOC = REGISTRY.register("test", "DOC", KindSpec.docComment());

    /**
     * Ordinary comment trivia kind.
     */
    @NotNull
    private static final SyntaxKind COMMENT = REGISTRY.register("test", "COMMENT", KindSpec.comment());

    @ParameterizedTest(name = "{0}")
    @MethodSource("sameLineCases")
    @DisplayName("sameLine splits after only the first LF, CRLF or CR")
    void sameLineRecognizesOnlyConfiguredTerminators(@NotNull final String description,
            @NotNull final List<String> pieces,
            final int expected) {
        final TestRun run = run(pieces);

        final int actual = TriviaPolicy.sameLine().trailingLength(run);

        assertThat(actual).as(description).isEqualTo(expected);
    }

    @Test
    @DisplayName("sameLine keeps selected kinds leading without separating a cross-piece CRLF")
    void sameLineKeepsSelectedKindsLeading() {
        final TriviaPolicy policy = TriviaPolicy.sameLine(KindSet.of(DOC));
        final TriviaPolicy linePolicy = TriviaPolicy.sameLine(KindSet.of(NEWLINE));

        assertAll(
                () -> assertThat(policy.trailingLength(runKinds(
                        List.of(DOC, WHITESPACE), List.of("/// docs", "\n")))).isZero(),
                () -> assertThat(policy.trailingLength(runKinds(
                        List.of(WHITESPACE, DOC, WHITESPACE), List.of(" ", "/// docs", "\n"))))
                        .isEqualTo(1),
                () -> assertThat(policy.trailingLength(runKinds(
                        List.of(WHITESPACE, COMMENT), List.of(" ", "# ordinary")))).isEqualTo(11),
                () -> assertThat(linePolicy.trailingLength(runKinds(
                        List.of(WHITESPACE, NEWLINE), List.of(" \r", "\n")))).isZero());
    }

    @Test
    @DisplayName("sameLine with an empty set returns the ordinary singleton without inspecting kinds")
    void emptySetUsesSingleton() {
        final TriviaPolicy ordinary = TriviaPolicy.sameLine();
        final TriviaPolicy empty = TriviaPolicy.sameLine(KindSet.empty(KindRegistry.create()));

        assertAll(
                () -> assertThat(empty).isSameAs(ordinary),
                () -> assertThat(empty.trailingLength(run(List.of("x")))).isEqualTo(1));
    }

    @Test
    @DisplayName("sameLine rejects run kinds from another registry")
    void rejectsKindsFromAnotherRegistry() {
        final KindRegistry other = KindRegistry.create();
        final SyntaxKind otherTrivia = other.register("other", "SPACE", KindSpec.trivia());
        final TriviaPolicy policy = TriviaPolicy.sameLine(KindSet.of(DOC));
        final TestRun run = runKinds(List.of(otherTrivia), List.of(" "));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> policy.trailingLength(run))
                .withMessage("kind other:SPACE belongs to a different registry");
    }

    @Test
    @DisplayName("allLeading always returns zero and built-in factories reuse their singletons")
    void allLeadingAndSingletonsAreStable() {
        assertAll(
                () -> assertThat(TriviaPolicy.allLeading().trailingLength(run(List.of("abc\n")))).isZero(),
                () -> assertThat(TriviaPolicy.sameLine()).isSameAs(TriviaPolicy.sameLine()),
                () -> assertThat(TriviaPolicy.allLeading()).isSameAs(TriviaPolicy.allLeading()));
    }

    @Test
    @DisplayName("built-in policies have deterministic factory-style string forms")
    void rendersFactoryStyleDescriptions() {
        assertAll(
                () -> assertThat(TriviaPolicy.sameLine().toString()).isEqualTo("TriviaPolicy.sameLine()"),
                () -> assertThat(TriviaPolicy.sameLine(KindSet.of(DOC)).toString())
                        .isEqualTo("TriviaPolicy.sameLine({DOC})"),
                () -> assertThat(TriviaPolicy.allLeading().toString()).isEqualTo("TriviaPolicy.allLeading()"));
    }

    @Test
    @DisplayName("built-in factories and callbacks reject null")
    void rejectsNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TriviaPolicy.sameLine(null))
                        .withMessage("neverTrailing"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TriviaPolicy.sameLine().trailingLength(null))
                        .withMessage("run"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TriviaPolicy.allLeading().trailingLength(null))
                        .withMessage("run"));
    }

    /**
     * Supplies literal same-line cases, including non-terminator Unicode and control characters.
     *
     * @return the parameterized case stream
     */
    @NotNull
    private static Stream<Arguments> sameLineCases() {
        return Stream.of(
                Arguments.of("LF inside a piece", List.of("ab\ncd"), 3),
                Arguments.of("CRLF inside a piece", List.of("ab\r\ncd"), 4),
                Arguments.of("CR at piece end before LF piece", List.of("ab\r", "\ncd"), 4),
                Arguments.of("CR before an empty piece and LF piece", List.of("ab\r", "", "\ncd"), 4),
                Arguments.of("CR at piece end before ordinary piece", List.of("ab\r", "cd"), 3),
                Arguments.of("CR followed by ordinary text", List.of("ab\rcd"), 3),
                Arguments.of("no terminator", List.of("ab", "cd"), 4),
                Arguments.of("one whitespace piece", List.of(" "), 1),
                Arguments.of("terminator in second piece", List.of("ab", "cd\n", "ef"), 5),
                Arguments.of("vertical tab is ordinary", List.of("a\u000Bb"), 3),
                Arguments.of("form feed is ordinary", List.of("a\u000Cb"), 3),
                Arguments.of("next line is ordinary", List.of("a\u0085b"), 3),
                Arguments.of("line separator is ordinary", List.of("a b"), 3),
                Arguments.of("paragraph separator is ordinary", List.of("a b"), 3));
    }

    /**
     * Creates an ordinary-kind run for supplied exact texts.
     *
     * @param texts exact piece texts
     * @return the immutable test run
     */
    @NotNull
    private static TestRun run(@NotNull final List<String> texts) {
        return runKinds(java.util.Collections.nCopies(texts.size(), WHITESPACE), texts);
    }

    /**
     * Creates a run from parallel immutable kind and text lists.
     *
     * @param kinds exact piece kinds
     * @param texts exact piece texts
     * @return the immutable test run
     */
    @NotNull
    private static TestRun runKinds(@NotNull final List<SyntaxKind> kinds, @NotNull final List<String> texts) {
        return new TestRun(kinds, texts);
    }

    /**
     * Supplies an immutable always-live run for direct built-in policy tests.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestRun implements TriviaRun {

        /**
         * Piece kinds in source order.
         */
        @NotNull
        private final List<SyntaxKind> kinds;

        /**
         * Exact piece texts in source order.
         */
        @NotNull
        private final List<String> texts;

        /**
         * Complete concatenated text.
         */
        @NotNull
        private final String text;

        /**
         * Creates one parallel-list run.
         *
         * @param kinds piece kinds
         * @param texts exact piece texts
         */
        TestRun(@NotNull final List<SyntaxKind> kinds, @NotNull final List<String> texts) {
            this.kinds = List.copyOf(kinds);
            this.texts = List.copyOf(texts);
            this.text = String.join("", texts);
        }

        /**
         * Returns the positive piece count.
         *
         * @return the positive piece count
         */
        @Override
        public int pieceCount() {
            return this.kinds.size();
        }

        /**
         * Returns one piece kind.
         *
         * @param piece the piece index
         * @return the selected kind
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int piece) {
            return this.kinds.get(piece);
        }

        /**
         * Returns one exact piece text.
         *
         * @param piece the piece index
         * @return the selected text
         */
        @NotNull
        @Override
        public CharSequence text(final int piece) {
            return this.texts.get(piece);
        }

        /**
         * Returns the complete UTF-16 length.
         *
         * @return the complete UTF-16 length
         */
        @Override
        public int length() {
            return this.text.length();
        }

        /**
         * Returns the complete run text.
         *
         * @return the complete run text
         */
        @NotNull
        @Override
        public CharSequence text() {
            return this.text;
        }

        /**
         * Returns the fixture preceding kind.
         *
         * @return the fixture preceding kind
         */
        @NotNull
        @Override
        public SyntaxKind previousTokenKind() {
            return IDENT;
        }

        /**
         * Returns the fixture following kind.
         *
         * @return the fixture following kind
         */
        @NotNull
        @Override
        public SyntaxKind nextTokenKind() {
            return NEXT;
        }
    }
}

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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable token-slice ranges, text, locations, equality, and hashing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenSliceTest {

    @Test
    @DisplayName("range creation rejects null, negative, reversed, and EOF-inclusive ranges")
    void rejectsInvalidRanges() {
        final TokenBuffer tokens = MiniCpp.tokens("a");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> TokenSlice.of(null, 0, 0))
                        .withMessage("tokens"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TokenSlice.of(tokens, -1, 0)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TokenSlice.of(tokens, 1, 0)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> TokenSlice.of(tokens, 0, tokens.size())));
    }

    @Test
    @DisplayName("buffer slices preserve comments and CRLF text exactly")
    void preservesBufferText() {
        final String text = "a  /* comment */\r\nb";
        final TokenBuffer tokens = MiniCpp.tokens(text);
        final TokenSlice slice = TokenSlice.of(tokens, 0, tokens.size() - 1);

        assertAll(
                () -> assertThat(slice.text()).isEqualTo(text),
                () -> assertThat(slice.span()).isEqualTo(Span.of(tokens.unit().id(), 0, text.length())),
                () -> assertThat(slice.isEmpty()).isFalse(),
                () -> assertThat(slice.size()).isEqualTo(tokens.size() - 1));
    }

    @Test
    @DisplayName("row-like slices insert one space unless tokens are joint")
    void separatesRowsWithoutTrivia() {
        final TokenSlice separated = TokenSlice.of(RowTokens.of(0), 0, 2);
        final TokenSlice joint = TokenSlice.of(RowTokens.of(TokenFlags.JOINT_WITH_NEXT), 0, 2);

        assertAll(
                () -> assertThat(separated.text()).isEqualTo("a b"),
                () -> assertThat(joint.text()).isEqualTo("ab"));
    }

    @Test
    @DisplayName("empty and mixed-unit slices select valid representative spans")
    void selectsRepresentativeSpans() {
        final RowTokens tokens = RowTokens.of(0);
        final TokenSlice empty = TokenSlice.of(tokens, 2, 2);
        final TokenSlice mixed = TokenSlice.of(tokens, 0, 2);

        assertAll(
                () -> assertThat(empty.span()).isEqualTo(Span.of(1, 1, 1)),
                () -> assertThat(mixed.span()).isEqualTo(Span.of(0, 0, 1)));
    }

    @Test
    @DisplayName("significant indices are ascending and returned as fresh copies")
    void copiesSignificantIndices() {
        final TokenBuffer tokens = MiniCpp.tokens(" a /*x*/ b ");
        final TokenSlice slice = TokenSlice.of(tokens, 0, tokens.size() - 1);
        final int[] first = slice.significant();
        first[0] = 99;

        assertAll(
                () -> assertThat(slice.significant()).containsExactly(1, 5),
                () -> assertThat(slice.toString()).isEqualTo(
                        "TokenSlice[0..7, 2 significant]"));
    }

    @Test
    @DisplayName("content equality crosses buffers and different spellings hash apart")
    void comparesByContentAndDistributesHashes() {
        final TokenSlice first = TokenSlice.of(MiniCpp.tokens("same"), 0, 1);
        final TokenSlice equal = TokenSlice.of(MiniCpp.tokens("same"), 0, 1);
        final TokenSlice different = TokenSlice.of(MiniCpp.tokens("else"), 0, 1);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first.hashCode()).isNotEqualTo(different.hashCode()));
    }

    @Test
    @DisplayName("surrogate-pair tokens retain UTF-16 offsets")
    void retainsUtf16Offsets() {
        final TokenBuffer tokens = MiniCpp.tokens("a😀b");
        final TokenSlice emoji = TokenSlice.of(tokens, 1, 2);

        assertAll(
                () -> assertThat(emoji.text()).isEqualTo("😀"),
                () -> assertThat(emoji.span().start()).isEqualTo(1),
                () -> assertThat(emoji.span().end()).isEqualTo(3));
    }

    /**
     * Supplies two significant rows in separate source units and a synthetic EOF row.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RowTokens implements TokenInput {

        /**
         * Flags placed on the first row.
         */
        private final int firstFlags;

        /**
         * Creates the tiny immutable input.
         *
         * @param firstFlags flags for the first row
         */
        private RowTokens(final int firstFlags) {
            this.firstFlags = firstFlags;
        }

        /**
         * Creates a tiny row input.
         *
         * @param firstFlags flags for the first row
         * @return a new immutable input
         */
        @NotNull
        private static RowTokens of(final int firstFlags) {
            return new RowTokens(firstFlags);
        }

        /**
         * Returns the fixture vocabulary.
         *
         * @return the mini-C vocabulary
         */
        @NotNull
        @Override
        public Vocabulary vocabulary() {
            return MiniCpp.VOCABULARY;
        }

        /**
         * Returns two rows and EOF.
         *
         * @return {@code 3}
         */
        @Override
        public int size() {
            return 3;
        }

        /**
         * Returns identifier kinds followed by EOF.
         *
         * @param index the token index
         * @return the token kind
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int index) {
            check(index);
            return index == 2 ? MiniCpp.KINDS.kind(MiniCpp.Kind.EOF)
                    : MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT);
        }

        /**
         * Returns configured first-row flags.
         *
         * @param index the token index
         * @return the row flags
         */
        @Override
        public int flags(final int index) {
            check(index);
            return index == 0 ? this.firstFlags : 0;
        }

        /**
         * Returns a distinct unit for each significant row.
         *
         * @param index the token index
         * @return the source-unit index
         */
        @Override
        public int unitId(final int index) {
            check(index);
            return index == 0 ? 0 : 1;
        }

        /**
         * Returns each row's local start.
         *
         * @param index the token index
         * @return zero for rows and one for EOF
         */
        @Override
        public int start(final int index) {
            check(index);
            return index == 2 ? 1 : 0;
        }

        /**
         * Returns each row's local end.
         *
         * @param index the token index
         * @return one for significant rows and EOF
         */
        @Override
        public int end(final int index) {
            check(index);
            return 1;
        }

        /**
         * Returns row spellings.
         *
         * @param index the token index
         * @return {@code a}, {@code b}, or the empty EOF spelling
         */
        @NotNull
        @Override
        public String text(final int index) {
            check(index);
            return switch (index) {
                case 0 -> "a";
                case 1 -> "b";
                default -> "";
            };
        }

        /**
         * Rejects indices outside the tiny input.
         *
         * @param index the candidate index
         * @throws IndexOutOfBoundsException when the index is invalid
         */
        private static void check(final int index) {
            if (index < 0 || index >= 3) {
                throw new IndexOutOfBoundsException(index);
            }
        }
    }
}

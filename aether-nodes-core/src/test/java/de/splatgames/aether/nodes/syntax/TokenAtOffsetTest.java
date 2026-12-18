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

import de.splatgames.aether.nodes.syntax.green.GreenNode;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies token lookup inside text, trivia, boundaries and zero-width runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TokenAtOffsetTest {

    @Test
    @DisplayName("fixture offsets distinguish interiors from boundaries")
    void fixtureOffsetsFindTouchingTokens() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertKinds(root.tokenAtOffset(0), null, "IDENT", true),
                () -> assertKinds(root.tokenAtOffset(1), "IDENT", "IDENT", false),
                () -> assertKinds(root.tokenAtOffset(2), "IDENT", "EQ", true),
                () -> assertKinds(root.tokenAtOffset(4), "EQ", "INT", true),
                () -> assertKinds(root.tokenAtOffset(7), "INT", "INT", false),
                () -> assertKinds(root.tokenAtOffset(10), "INT", "IDENT", true),
                () -> assertKinds(root.tokenAtOffset(15), "INT", "INT", false),
                () -> assertKinds(root.tokenAtOffset(16), "INT", "EOF", true));
    }

    @Test
    @DisplayName("nested lookup clamps the left token to the receiver")
    void nestedLookupDoesNotEscapeReceiver() {
        final SyntaxNode second = SyntaxFixtures.config().root().children().getLast();

        assertKinds(second.tokenAtOffset(10), null, "IDENT", true);
    }

    @Test
    @DisplayName("a zero-width predecessor outside a nested receiver is excluded")
    void zeroWidthPredecessorDoesNotEscapeNestedReceiver() {
        final GreenToken left = GreenToken.of(SyntaxFixtures.IDENT, "a");
        final GreenToken zero = GreenToken.of(SyntaxFixtures.EOF, "");
        final GreenNode entry = GreenNode.of(
                SyntaxFixtures.ENTRY, List.of(GreenToken.of(SyntaxFixtures.IDENT, "bcd")));
        final SyntaxNode receiver = SyntaxTree.detached(
                GreenNode.of(SyntaxFixtures.FILE, List.of(left, zero, entry))).root().child(SyntaxFixtures.ENTRY);

        assertKinds(receiver.tokenAtOffset(1), null, "IDENT", true);
    }

    @Test
    @DisplayName("a zero-width token is the first right token at its boundary")
    void zeroWidthTokenWinsRightBoundary() {
        final GreenToken left = GreenToken.of(SyntaxFixtures.IDENT, "a");
        final GreenToken zero = GreenToken.of(SyntaxFixtures.EOF, "");
        final GreenToken right = GreenToken.of(SyntaxFixtures.IDENT, "b");
        final SyntaxNode root = SyntaxTree.detached(
                GreenNode.of(SyntaxFixtures.LIST, List.of(left, zero, right))).root();

        assertKinds(root.tokenAtOffset(1), "IDENT", "EOF", true);
    }

    @Test
    @DisplayName("an empty file exposes its zero-width EOF token on the right")
    void emptyFileFindsEofOnRight() {
        final TokenAtOffset result = SyntaxFixtures.empty().root().tokenAtOffset(0);

        assertKinds(result, null, "EOF", true);
    }

    @Test
    @DisplayName("token-less nodes return two null components and report no boundary")
    void tokenlessNodeReturnsEmptyResult() {
        final SyntaxNode root = SyntaxTree.detached(GreenNode.of(SyntaxFixtures.LIST, List.of())).root();
        final TokenAtOffset result = root.tokenAtOffset(0);

        assertAll(
                () -> assertThat(result.left()).isNull(),
                () -> assertThat(result.right()).isNull(),
                () -> assertThat(result.isBetween()).isFalse(),
                () -> assertThat(result.preferRight()).isNull());
    }

    @Test
    @DisplayName("offsets outside the receiver complete range are rejected")
    void outsideOffsetsAreRejected() {
        final SyntaxNode root = SyntaxFixtures.config().root();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> root.tokenAtOffset(-1))
                        .withMessageContaining("offset -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> root.tokenAtOffset(17))
                        .withMessageContaining("0..16"));
    }

    /**
     * Asserts token kind names and boundary classification without deriving expected values.
     *
     * @param result the lookup result
     * @param left the expected left kind name, or {@code null}
     * @param right the expected right kind name, or {@code null}
     * @param between the expected boundary classification
     */
    private static void assertKinds(@org.jetbrains.annotations.NotNull final TokenAtOffset result,
                                    @org.jetbrains.annotations.Nullable final String left,
                                    @org.jetbrains.annotations.Nullable final String right,
                                    final boolean between) {
        assertAll(
                () -> assertThat(result.left() == null ? null : result.left().kind().name()).isEqualTo(left),
                () -> assertThat(result.right() == null ? null : result.right().kind().name()).isEqualTo(right),
                () -> assertThat(result.isBetween()).isEqualTo(between),
                () -> assertThat(result.preferRight())
                        .isEqualTo(result.right() != null ? result.right() : result.left()));
    }
}

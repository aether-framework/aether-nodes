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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies iterative record-tree construction, dropping, ranges and sink misuse detection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxSinkBuildingTest {

    @Test
    @DisplayName("building creates a nested record tree and drops punctuation selected by the factory")
    void buildsRecordTree() {
        final TokenBuffer tokens = TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.PLUS, "+"),
                TestParsers.piece(ParseKind.IDENT, "b"));
        final Parser parser = TestParsers.parser(tokens, ParseOptions.tree());
        final Marker root = parser.open();
        final Marker expression = parser.open();
        parser.bump();
        parser.bump();
        parser.bump();
        expression.complete(TestParsers.kind(ParseKind.EXPR));
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final Ast tree = parser.finish().replay(SyntaxSink.building(tokens, new AstFactory(true)));

        assertAll(
                () -> assertThat(tree.label()).isEqualTo("ROOT"),
                () -> assertThat(tree.start()).isZero(),
                () -> assertThat(tree.end()).isEqualTo(3),
                () -> assertThat(tree.children()).hasSize(2),
                () -> assertThat(tree.children().getFirst().label()).isEqualTo("EXPR"),
                () -> assertThat(tree.children().getFirst().children())
                        .extracting(Ast::label).containsExactly("IDENT:a", "IDENT:b"),
                () -> assertThat(tree.children().getLast().label()).isEqualTo("EOF:"));
    }

    @Test
    @DisplayName("empty nodes use the next raw token start as a zero-width insertion point")
    void positionsEmptyNode() {
        final TokenBuffer tokens = TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "abc"));
        final Parser parser = TestParsers.parser(tokens, ParseOptions.tree());
        final Marker root = parser.open();
        parser.open().complete(TestParsers.kind(ParseKind.EXPR));
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final Ast tree = parser.finish().replay(SyntaxSink.building(tokens, new AstFactory(false)));
        final Ast empty = tree.children().getFirst();

        assertAll(
                () -> assertThat(empty.label()).isEqualTo("EXPR"),
                () -> assertThat(empty.start()).isZero(),
                () -> assertThat(empty.end()).isZero());
    }

    @Test
    @DisplayName("node ranges include tokens even when the factory drops every token")
    void retainsRangesForDroppedTokens() {
        final TokenBuffer tokens = TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "abc"));
        final Ast tree = TestParsers.flatEvents(tokens)
                .replay(SyntaxSink.building(tokens, new DroppingFactory()));

        assertAll(
                () -> assertThat(tree.start()).isZero(),
                () -> assertThat(tree.end()).isEqualTo(3),
                () -> assertThat(tree.children()).isEmpty());
    }

    @Test
    @DisplayName("factory child lists are immutable snapshots that may be retained")
    void snapshotsChildrenImmutably() {
        final TokenBuffer tokens = TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a"));
        final Ast tree = TestParsers.flatEvents(tokens)
                .replay(SyntaxSink.building(tokens, new AstFactory(false)));

        assertThatThrownBy(() -> tree.children().add(tree)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("building rejects missing roots, multiple roots and finishNode without a frame")
    void rejectsUnbalancedCallbacks() {
        final TokenBuffer tokens = TestParsers.buffer();
        final SyntaxSink<Ast> empty = SyntaxSink.building(tokens, new AstFactory(false));
        final SyntaxSink<Ast> multiple = SyntaxSink.building(tokens, new AstFactory(false));
        multiple.startNode(TestParsers.kind(ParseKind.ROOT));
        multiple.finishNode();
        multiple.startNode(TestParsers.kind(ParseKind.EXPR));
        multiple.finishNode();
        final SyntaxSink<Ast> unbalanced = SyntaxSink.building(tokens, new AstFactory(false));

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(empty::finish)
                        .withMessageContaining("found 0"),
                () -> assertThatIllegalStateException().isThrownBy(multiple::finish)
                        .withMessageContaining("found 2"),
                () -> assertThatIllegalStateException().isThrownBy(unbalanced::finishNode)
                        .withMessageContaining("open node"));
    }

    @Test
    @DisplayName("value-mode events fail building because no root callbacks exist")
    void rejectsValueModeEvents() {
        final TokenBuffer tokens = TestParsers.buffer();
        final Parser parser = TestParsers.parser(tokens, ParseOptions.defaults());
        final ParseEvents events = parser.finish();

        assertThatIllegalStateException().isThrownBy(
                () -> events.replay(SyntaxSink.building(tokens, new AstFactory(false))))
                .withMessageContaining("found 0");
    }

    /**
     * Represents one test token or node with its range and retained children.
     *
     * @param label the literal kind and optional token spelling
     * @param start the inclusive unit offset
     * @param end the exclusive unit offset
     * @param children the immutable child list
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ast(@NotNull String label, int start, int end, @NotNull @Unmodifiable List<Ast> children) {
    }

    /**
     * Builds literal AST values and optionally drops plus punctuation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class AstFactory implements NodeFactory<Ast> {

        /**
         * Whether plus punctuation is omitted.
         */
        private final boolean dropPlus;

        /**
         * Creates a configurable fixture factory.
         *
         * @param dropPlus whether plus tokens return {@code null}
         */
        private AstFactory(final boolean dropPlus) {
            this.dropPlus = dropPlus;
        }

        /**
         * Creates one literal token value or drops plus punctuation.
         *
         * @param tokens the complete token input
         * @param kind the recorded token kind
         * @param firstIndex the first raw token index
         * @param count the raw token count
         * @return a token value, or {@code null} for dropped plus punctuation
         */
        @Nullable
        @Override
        public Ast token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                         final int firstIndex, final int count) {
            if (this.dropPlus && kind == TestParsers.kind(ParseKind.PLUS)) {
                return null;
            }
            return new Ast(kind.name() + ":" + tokens.text(firstIndex),
                    tokens.start(firstIndex), tokens.end(firstIndex + count - 1), List.of());
        }

        /**
         * Creates one literal node value and retains the immutable child list.
         *
         * @param kind the completed node kind
         * @param children the immutable child list
         * @param start the inclusive node offset
         * @param end the exclusive node offset
         * @return a new AST node
         */
        @NotNull
        @Override
        public Ast node(@NotNull final SyntaxKind kind, @NotNull @Unmodifiable final List<Ast> children,
                        final int start, final int end) {
            return new Ast(kind.name(), start, end, children);
        }
    }

    /**
     * Drops every token while retaining node ranges supplied by the sink.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DroppingFactory implements NodeFactory<Ast> {

        /**
         * Drops every token.
         *
         * @param tokens the complete token input
         * @param kind the token kind
         * @param firstIndex the first raw index
         * @param count the raw token count
         * @return {@code null}
         */
        @Nullable
        @Override
        public Ast token(@NotNull final TokenInput tokens, @NotNull final SyntaxKind kind,
                         final int firstIndex, final int count) {
            return null;
        }

        /**
         * Creates one node with the range observed independently of retained children.
         *
         * @param kind the node kind
         * @param children the empty immutable child list
         * @param start the inclusive node offset
         * @param end the exclusive node offset
         * @return a new AST node
         */
        @NotNull
        @Override
        public Ast node(@NotNull final SyntaxKind kind, @NotNull @Unmodifiable final List<Ast> children,
                        final int start, final int end) {
            return new Ast(kind.name(), start, end, children);
        }
    }
}

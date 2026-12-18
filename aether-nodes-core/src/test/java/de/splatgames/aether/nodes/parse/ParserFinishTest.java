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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.kind.Vocabulary;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser finalization, trailing input, root validation and single-use lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserFinishTest {

    @Test
    @DisplayName("an EOF-only event parse puts EOF inside an empty root without diagnostics")
    void finishesEmptyRoot() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        parser.open().complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(events.dump()).isEqualTo("""
                        ROOT@0..0
                          EOF@0..0 ""
                        """),
                () -> assertThat(events.errors()).isEmpty(),
                () -> assertThat(parser.hasErrors()).isFalse());
    }

    @Test
    @DisplayName("unexpected trailing input records AN0203 and wraps the remainder before EOF")
    void recordsTrailingInput() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.NUMBER, "1"),
                TestParsers.piece(ParseKind.WHITESPACE, " "),
                TestParsers.piece(ParseKind.NUMBER, "2")), ParseOptions.tree());
        final Marker root = parser.open();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();
        final SyntaxError error = events.errors().getFirst();

        assertAll(
                () -> assertThat(events.dump()).isEqualTo("""
                        ROOT@0..3
                          NUMBER@0..1 "1"
                          ERROR_NODE@2..3
                            !AN0203@2..3 "unexpected `2` after the end of the input"
                            NUMBER@2..3 "2"
                          EOF@3..3 ""
                        """),
                () -> assertThat(events.errors()).hasSize(1),
                () -> assertThat(error.diagnostic().code()).isSameAs(ParseCodes.UNEXPECTED_TRAILING_INPUT),
                () -> assertThat(error.diagnostic().anchorSpan()).hasToString("#0:2..3"),
                () -> assertThat(error.position()).isEqualTo(1),
                () -> assertThat(error.atEndOfInput()).isFalse(),
                () -> assertThat(error.fromGrammarReport()).isFalse(),
                () -> assertThat(parser.hasErrors()).isTrue(),
                () -> assertThat(parser.errorReported()).isNotNull());
    }

    @Test
    @DisplayName("partial-input mode keeps trailing tokens lossless without a diagnostic or error node")
    void permitsPartialInput() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.NUMBER, "1"),
                TestParsers.piece(ParseKind.NUMBER, "2")),
                ParseOptions.tree().withPartialInput(true));
        final Marker root = parser.open();
        parser.bump();
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(events.errors()).isEmpty(),
                () -> assertThat(events.dump()).isEqualTo("""
                        ROOT@0..2
                          NUMBER@0..1 "1"
                          NUMBER@1..2 "2"
                          EOF@2..2 ""
                        """));
    }

    @Test
    @DisplayName("trailing input across source units anchors only the first unconsumed token")
    void anchorsNonContiguousTrailingInput() {
        final Parser parser = Parser.create(new NonContiguousInput(), ParseOptions.tree(), Diagnostics.create());
        final Span current = parser.currentSpan();
        parser.open().complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(current).isEqualTo(Span.of(7, 10, 11)),
                () -> assertThat(events.errors()).hasSize(1),
                () -> assertThat(events.errors().getFirst().diagnostic().anchorSpan())
                        .isEqualTo(Span.of(7, 10, 11)));
    }

    @Test
    @DisplayName("event mode requires exactly one completed top-level root")
    void requiresSingleRoot() {
        final Parser noRoot = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Parser twoRoots = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        twoRoots.open().complete(TestParsers.kind(ParseKind.ROOT));
        twoRoots.open().complete(TestParsers.kind(ParseKind.EXPR));

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(noRoot::finish)
                        .withMessage("the grammar produced no root node"),
                () -> assertThatIllegalStateException().isThrownBy(twoRoots::finish)
                        .withMessage("the grammar produced 2 top-level nodes"));
    }

    @Test
    @DisplayName("finish names every open marker and includes captured sites in debug mode")
    void reportsOpenMarkers() {
        final Parser ordinary = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        ordinary.open();
        final Parser debug = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.tree().withDebug(true));
        debug.open();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(ordinary::finish)
                        .withMessageContaining("[0]"),
                () -> assertThatIllegalStateException().isThrownBy(debug::finish)
                        .withMessageContaining("event 0 created at"));
    }

    @Test
    @DisplayName("an event-limit failure during finish still consumes the parser lifecycle")
    void consumesLifecycleAfterEventLimitFailure() {
        final TestParsers.Piece[] pieces = new TestParsers.Piece[ParseOptions.MIN_MAX_EVENTS - 2];
        for (int index = 0; index < pieces.length; index++) {
            pieces[index] = TestParsers.piece(ParseKind.IDENT, "x");
        }
        final Parser parser = TestParsers.parser(TestParsers.buffer(pieces),
                ParseOptions.tree().withMaxEvents(ParseOptions.MIN_MAX_EVENTS));
        final Marker root = parser.open();
        for (int index = 0; index < pieces.length - 1; index++) {
            parser.bump();
        }
        root.complete(TestParsers.kind(ParseKind.ROOT));

        assertThatThrownBy(parser::finish).isInstanceOf(GrammarException.class);

        assertThatIllegalStateException().isThrownBy(parser::finish)
                .withMessage("parser already finished");
    }

    @Test
    @DisplayName("successful finish consumes cursor operations but leaves identity and error accessors usable")
    void enforcesSingleUse() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        parser.open().complete(TestParsers.kind(ParseKind.ROOT));
        parser.finish();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(parser::finish)
                        .withMessage("parser already finished"),
                () -> assertThatIllegalStateException().isThrownBy(parser::current),
                () -> assertThatIllegalStateException().isThrownBy(parser::bump),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> parser.bumpRemap(TestParsers.kind(ParseKind.IDENT))),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> parser.bumpGlued(TestParsers.kind(ParseKind.SHIFT_RIGHT), 2)),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> parser.eat(TestParsers.kind(ParseKind.EOF))),
                () -> assertThatIllegalStateException().isThrownBy(
                        () -> parser.expect(TestParsers.kind(ParseKind.EOF))),
                () -> assertThatIllegalStateException().isThrownBy(() -> parser.recoverAt(
                        de.splatgames.aether.nodes.kind.KindSet.of(TestParsers.kind(ParseKind.SEMI)))),
                () -> assertThatIllegalStateException().isThrownBy(parser::atRecovery),
                () -> assertThatIllegalStateException().isThrownBy(() -> parser.recover("unexpected")),
                () -> assertThatIllegalStateException().isThrownBy(() -> parser.skipToRecovery("unexpected")),
                () -> assertThatIllegalStateException().isThrownBy(parser::nest),
                () -> assertThatIllegalStateException().isThrownBy(parser::depth),
                () -> assertThatIllegalStateException().isThrownBy(parser::checkpoint),
                () -> assertThatIllegalStateException().isThrownBy(parser::open),
                () -> assertThat(parser.tokens()).isNotNull(),
                () -> assertThat(parser.vocabulary()).isSameAs(ParseKind.KINDS.vocabulary()),
                () -> assertThat(parser.options().treeMode()).isSameAs(TreeMode.EVENTS),
                () -> assertThat(parser.hasErrors()).isFalse(),
                () -> assertThat(parser.errorReported()).isNull());
    }

    @Test
    @DisplayName("value mode uses shared inert markers and returns no events while retaining trailing errors")
    void finishesValueMode() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.defaults());
        final Marker first = parser.open();
        final Marker second = parser.open();
        final CompletedMarker completed = first.complete(TestParsers.kind(ParseKind.ROOT));
        second.abandon();
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.toString()).isEqualTo("Marker[inert]"),
                () -> assertThat(completed.startPosition()).isEqualTo(-1),
                () -> assertThat(events.size()).isZero(),
                () -> assertThat(events.dump()).isEmpty(),
                () -> assertThat(events.errors()).hasSize(1),
                () -> assertThat(parser.hasErrors()).isTrue());
    }

    @Test
    @DisplayName("finish rejects every open recovery, nesting and checkpoint scope")
    void rejectsOpenScopes() {
        final Parser recoveryParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        recoveryParser.open().complete(TestParsers.kind(ParseKind.ROOT));
        final RecoveryScope recovery = recoveryParser.recoverAt(
                de.splatgames.aether.nodes.kind.KindSet.of(TestParsers.kind(ParseKind.SEMI)));
        final Parser nestingParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        nestingParser.open().complete(TestParsers.kind(ParseKind.ROOT));
        final NestingScope nesting = nestingParser.nest();
        final Parser checkpointParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        checkpointParser.open().complete(TestParsers.kind(ParseKind.ROOT));
        final Checkpoint checkpoint = checkpointParser.checkpoint();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(recoveryParser::finish)
                        .withMessage("1 recovery scope(s) still open"),
                () -> assertThatIllegalStateException().isThrownBy(nestingParser::finish)
                        .withMessage("1 nesting scope(s) still open"),
                () -> assertThatIllegalStateException().isThrownBy(checkpointParser::finish)
                        .withMessage("1 checkpoint(s) still open"));
        recovery.close();
        nesting.close();
        checkpoint.close();
    }

    @Test
    @DisplayName("cascade suppression keeps a trailing-input error event but emits no second diagnostic")
    void suppressesTrailingInputDuringCascade() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "x")), ParseOptions.tree());
        final Marker root = parser.open();
        parser.error("first");
        root.complete(TestParsers.kind(ParseKind.ROOT));
        final ParseEvents events = parser.finish();

        assertAll(
                () -> assertThat(events.errors()).hasSize(2),
                () -> assertThat(events.errors().get(1).diagnostic().code())
                        .isSameAs(ParseCodes.UNEXPECTED_TRAILING_INPUT),
                () -> assertThat(events.errors().get(1).suppressed()).isTrue(),
                () -> assertThat(parser.submittedDiagnostics()).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("AN0201"),
                () -> assertThat(events.dump()).contains("!AN0203@0..1", "ERROR_NODE@0..1"));
    }

    /**
     * Supplies significant tokens from different source units to exercise non-contiguous spans.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class NonContiguousInput implements TokenInput {

        /**
         * Creates the fixed three-token input.
         */
        private NonContiguousInput() {
        }

        /**
         * Returns the shared parser-test vocabulary.
         *
         * @return the parser-test vocabulary
         */
        @NotNull
        @Override
        public Vocabulary vocabulary() {
            return ParseKind.KINDS.vocabulary();
        }

        /**
         * Returns two ordinary tokens plus EOF.
         *
         * @return three
         */
        @Override
        public int size() {
            return 3;
        }

        /**
         * Returns identifier, number and EOF kinds in order.
         *
         * @param index the token index
         * @return the token kind
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        @NotNull
        @Override
        public SyntaxKind kind(final int index) {
            requireIndex(index);
            return switch (index) {
                case 0 -> TestParsers.kind(ParseKind.IDENT);
                case 1 -> TestParsers.kind(ParseKind.NUMBER);
                default -> TestParsers.kind(ParseKind.EOF);
            };
        }

        /**
         * Returns no token flags.
         *
         * @param index the token index
         * @return zero
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        @Override
        public int flags(final int index) {
            requireIndex(index);
            return 0;
        }

        /**
         * Places the first token in unit seven and the remainder in unit eight.
         *
         * @param index the token index
         * @return seven for the first token or eight otherwise
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        @Override
        public int unitId(final int index) {
            requireIndex(index);
            return index == 0 ? 7 : 8;
        }

        /**
         * Returns each fixed local start offset.
         *
         * @param index the token index
         * @return ten, twenty or twenty-one
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        @Override
        public int start(final int index) {
            requireIndex(index);
            return switch (index) {
                case 0 -> 10;
                case 1 -> 20;
                default -> 21;
            };
        }

        /**
         * Returns each fixed local end offset.
         *
         * @param index the token index
         * @return eleven or twenty-one
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        @Override
        public int end(final int index) {
            requireIndex(index);
            return index == 0 ? 11 : 21;
        }

        /**
         * Returns each token's fixed spelling.
         *
         * @param index the token index
         * @return {@code a}, {@code 2} or the empty EOF spelling
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        @NotNull
        @Override
        public String text(final int index) {
            requireIndex(index);
            return switch (index) {
                case 0 -> "a";
                case 1 -> "2";
                default -> "";
            };
        }

        /**
         * Validates one fixed token index.
         *
         * @param index the candidate token index
         * @throws IndexOutOfBoundsException if {@code index} is outside zero through two
         */
        private static void requireIndex(final int index) {
            if (index < 0 || index >= 3) {
                throw new IndexOutOfBoundsException(index);
            }
        }
    }
}

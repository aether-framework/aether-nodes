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

import org.jetbrains.annotations.NotNull;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies marker completion, abandonment, preceding and stale-marker detection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ParserMarkersTest {

    @Test
    @DisplayName("completion records the node kind and significant half-open range")
    void completesMarker() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker marker = parser.open();
        parser.bump();
        final CompletedMarker completed = marker.complete(TestParsers.kind(ParseKind.EXPR));

        assertAll(
                () -> assertThat(completed.kind()).isSameAs(TestParsers.kind(ParseKind.EXPR)),
                () -> assertThat(completed.startPosition()).isZero(),
                () -> assertThat(completed.endPosition()).isEqualTo(1),
                () -> assertThat(marker.toString()).isEqualTo("Marker[event=0, completed]"),
                () -> assertThat(completed.toString())
                        .isEqualTo("CompletedMarker[event=0, kind=EXPR, 0..1]"));
    }

    @Test
    @DisplayName("empty completion keeps equal significant start and end positions")
    void completesEmptyNode() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final CompletedMarker completed = parser.open().complete(TestParsers.kind(ParseKind.ROOT));

        assertThat(completed.startPosition()).isZero();
        assertThat(completed.endPosition()).isZero();
        assertThat(parser.finish().dump()).isEqualTo("""
                ROOT@0..0
                  EOF@0..0 ""
                """);
    }

    @Test
    @DisplayName("completing, abandoning or mixing terminal marker operations twice reports AN0292")
    void rejectsMarkerReuse() {
        final Parser completeParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker completed = completeParser.open();
        completed.complete(TestParsers.kind(ParseKind.ROOT));
        final Parser abandonParser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker abandoned = abandonParser.open();
        abandoned.abandon();

        assertAll(
                () -> assertContractViolation(() -> completed.complete(TestParsers.kind(ParseKind.ROOT))),
                () -> assertContractViolation(completed::abandon),
                () -> assertContractViolation(abandoned::abandon),
                () -> assertContractViolation(() -> abandoned.complete(TestParsers.kind(ParseKind.ROOT))));
    }

    @Test
    @DisplayName("completion rejects token kinds and kinds from a foreign registry")
    void validatesCompletedKind() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker marker = parser.open();

        assertAll(
                () -> assertContractViolation(() -> marker.complete(TestParsers.kind(ParseKind.IDENT))),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> marker.complete(
                        TestParsers.ForeignKind.KINDS.kind(TestParsers.ForeignKind.ROOT))));
    }

    @Test
    @DisplayName("precede wraps a completed node and rejects a second parent on the same node")
    void precedesCompletedNode() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(
                TestParsers.piece(ParseKind.IDENT, "a"),
                TestParsers.piece(ParseKind.PLUS, "+"),
                TestParsers.piece(ParseKind.IDENT, "b")), ParseOptions.tree());
        final Marker expression = parser.open();
        parser.bump();
        final CompletedMarker left = expression.complete(TestParsers.kind(ParseKind.EXPR));
        final Marker binary = left.precede();
        assertContractViolation(left::precede);
        parser.bump();
        parser.bump();
        binary.complete(TestParsers.kind(ParseKind.BINARY));
        final ParseEvents events = parser.finish();

        assertThat(events.dump()).isEqualTo("""
                BINARY@0..3
                  EXPR@0..1
                    IDENT@0..1 "a"
                  PLUS@1..2 "+"
                  IDENT@2..3 "b"
                  EOF@3..3 ""
                """);
    }

    @Test
    @DisplayName("a four-link precede chain replays outermost first exactly once")
    void replaysLongPrecedeChain() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker inner = parser.open();
        parser.bump();
        CompletedMarker completed = inner.complete(TestParsers.kind(ParseKind.EXPR));
        completed = completed.precede().complete(TestParsers.kind(ParseKind.BINARY));
        completed = completed.precede().complete(TestParsers.kind(ParseKind.EXPR));
        completed.precede().complete(TestParsers.kind(ParseKind.ROOT));

        assertThat(parser.finish().dump()).isEqualTo("""
                ROOT@0..1
                  EXPR@0..1
                    BINARY@0..1
                      EXPR@0..1
                        IDENT@0..1 "a"
                  EOF@1..1 ""
                """);
    }

    @Test
    @DisplayName("abandoning a preceding parent keeps its tombstone and preserves the inner root")
    void keepsPrecedeTombstone() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker inner = parser.open();
        parser.bump();
        final CompletedMarker completed = inner.complete(TestParsers.kind(ParseKind.ROOT));
        final Marker parent = completed.precede();
        parent.abandon();

        assertThat(parser.finish().dump()).isEqualTo("""
                ROOT@0..1
                  IDENT@0..1 "a"
                  EOF@1..1 ""
                """);
    }

    @Test
    @DisplayName("a non-last abandoned start becomes a replay-invisible tombstone")
    void keepsNonLastTombstone() {
        final Parser parser = TestParsers.parser(
                TestParsers.buffer(TestParsers.piece(ParseKind.IDENT, "a")), ParseOptions.tree());
        final Marker root = parser.open();
        final Marker abandoned = parser.open();
        final Marker child = parser.open();
        abandoned.abandon();
        parser.bump();
        child.complete(TestParsers.kind(ParseKind.EXPR));
        root.complete(TestParsers.kind(ParseKind.ROOT));

        assertThat(parser.finish().dump()).isEqualTo("""
                ROOT@0..1
                  EXPR@0..1
                    IDENT@0..1 "a"
                  EOF@1..1 ""
                """);
    }

    @Test
    @DisplayName("debug tracking unlinks completed markers and retains only the currently open chain")
    void releasesCompletedDebugMarkers() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(),
                ParseOptions.forTests().withTreeMode(TreeMode.EVENTS));
        final Marker first = parser.open();
        final Marker completed = parser.open();
        final Marker abandoned = parser.open();
        completed.complete(TestParsers.kind(ParseKind.EXPR));
        abandoned.abandon();
        final Marker open = parser.open();

        assertAll(
                () -> assertThat(completed.debugPrevious).isNull(),
                () -> assertThat(completed.debugNext).isNull(),
                () -> assertThat(abandoned.debugPrevious).isNull(),
                () -> assertThat(abandoned.debugNext).isNull(),
                () -> assertThat(first.debugPrevious).isNull(),
                () -> assertThat(first.debugNext).isSameAs(open),
                () -> assertThat(open.debugPrevious).isSameAs(first),
                () -> assertThat(open.debugNext).isNull());
    }

    @Test
    @DisplayName("a popped marker remains stale when its event index is reused with another serial")
    void rejectsSerialReuse() {
        final Parser parser = TestParsers.parser(TestParsers.buffer(), ParseOptions.tree());
        final Marker first = parser.open();
        first.abandon();
        final Marker second = parser.open();

        assertAll(
                () -> assertContractViolation(() -> first.complete(TestParsers.kind(ParseKind.ROOT))),
                () -> assertThat(second.toString()).isEqualTo("Marker[event=0, open]"));
    }

    /**
     * Asserts that one marker misuse produces the parser contract code.
     *
     * @param action the marker operation expected to fail
     */
    private static void assertContractViolation(@NotNull final ThrowingCallable action) {
        assertThatThrownBy(action)
                .isInstanceOfSatisfying(GrammarException.class,
                        exception -> assertThat(exception.code()).isSameAs(ParseCodes.GRAMMAR_CONTRACT_VIOLATED));
    }
}

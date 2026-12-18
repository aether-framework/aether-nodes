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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.ContinuationState;
import de.splatgames.aether.nodes.kit.lines.IndentationContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.OffsetMap;
import de.splatgames.aether.nodes.kit.lines.PhysicalLine;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies logical text assembly, mapping, identity and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogicalTextTest {

    @Test
    @DisplayName("joins a backslash document and retains exact physical mappings")
    void joinsBackslashDocument() {
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalText logical = LogicalText.of(unit("app.conf", "a\\\nb\nc"), Continuation.backslash(),
                LineLimits.defaults(), diagnostics);

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("ab\nc"),
                () -> assertThat(logical.length()).isEqualTo(4),
                () -> assertThat(logical.lineCount()).isEqualTo(2),
                () -> assertThat(logical.lineStart(0)).isZero(),
                () -> assertThat(logical.lineStart(1)).isEqualTo(3),
                () -> assertThat(logical.hasJoins()).isTrue(),
                () -> assertThat(logical.isIdentity()).isFalse(),
                () -> assertThat(logical.offsets().segmentCount()).isEqualTo(3),
                () -> assertThat(logical.toSourceOffset(1)).isEqualTo(3),
                () -> assertThat(logical.toSourceSpan(0, 2)).isEqualTo(Span.of(0, 0, 4)),
                () -> assertThat(logical.toSourceSpan(0, 1)).isEqualTo(Span.of(0, 0, 1)),
                () -> assertThat(logical.toLogicalOffset(1)).isEqualTo(1),
                () -> assertThat(logical.toLogicalOffset(2)).isEqualTo(1),
                () -> assertThat(logical.toLogicalOffset(5)).isEqualTo(3),
                () -> assertThat(diagnostics.finish()).isEqualTo(DiagnosticList.empty()),
                () -> assertThat(logical.toString())
                        .isEqualTo("LogicalText[#0 app.conf, length=4, lines=2, joined]"));
    }

    @Test
    @DisplayName("maps removed source gaps before an inserted joiner")
    void mapsRemovedGapsBeforeInsertedJoiners() {
        final BackslashContinuation continuation = BackslashContinuation.builder().joiner(" ").build();
        final LogicalText logical = logical("a\\\nb", continuation);

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("a b"),
                () -> assertThat(logical.toLogicalOffset(1)).isEqualTo(1),
                () -> assertThat(logical.toLogicalOffset(2)).isEqualTo(1));
    }

    @Test
    @DisplayName("uses direct offsets when joiners recreate physical text")
    void mapsIdentityTextDirectly() {
        final BackslashContinuation backslash = BackslashContinuation.builder().joiner("\\\n").build();
        final IndentationContinuation indentation = IndentationContinuation.builder()
                .stripPieces(false)
                .joiner("\r\n")
                .build();
        final LogicalText backslashLogical = logical("a\\\nb", backslash);
        final LogicalText indentationLogical = logical("k = a\r\n  b", indentation);

        assertAll(
                () -> assertThat(backslashLogical.isIdentity()).isTrue(),
                () -> assertThat(backslashLogical.offsets()).isEqualTo(OffsetMap.identity(0, 4)),
                () -> assertThat(backslashLogical.toSourceOffset(2)).isEqualTo(2),
                () -> assertThat(backslashLogical.toSourceSpan(2, 3))
                        .isEqualTo(backslashLogical.physicalUnit().span(2, 3)),
                () -> assertThat(backslashLogical.register()).isSameAs(backslashLogical.physicalUnit()),
                () -> assertThat(indentationLogical.isIdentity()).isTrue(),
                () -> assertThat(indentationLogical.toSourceOffset(6)).isEqualTo(6));
    }

    @Test
    @DisplayName("recognizes identity text, empty input and the omitted virtual final line")
    void recognizesIdentityShapes() {
        final LogicalText none = logical("a\nb", Continuation.none());
        final LogicalText backslash = logical("a\nb", Continuation.backslash());
        final LogicalText empty = logical("", Continuation.backslash());
        final LogicalText terminated = logical("a\n", Continuation.backslash());
        final IndentationContinuation recreated = IndentationContinuation.builder()
                .stripPieces(false)
                .build();
        final LogicalText joinedIdentity = logical("k = a\n  b", recreated);

        assertAll(
                () -> assertThat(none.isIdentity()).isTrue(),
                () -> assertThat(none.hasJoins()).isFalse(),
                () -> assertThat(backslash.isIdentity()).isTrue(),
                () -> assertThat(empty.text()).isEmpty(),
                () -> assertThat(empty.lineCount()).isZero(),
                () -> assertThat(empty.offsets()).isEqualTo(OffsetMap.identity(0, 0)),
                () -> assertThat(terminated.text()).isEqualTo("a\n"),
                () -> assertThat(terminated.lineCount()).isEqualTo(1),
                () -> assertThat(joinedIdentity.text()).isEqualTo("k = a\n  b"),
                () -> assertThat(joinedIdentity.hasJoins()).isTrue(),
                () -> assertThat(joinedIdentity.isIdentity()).isTrue(),
                () -> assertThat(none.toString())
                        .isEqualTo("LogicalText[#0 app.conf, length=3, lines=2, identity]"));
    }

    @Test
    @DisplayName("reports dangling markers while retaining their final terminator")
    void handlesDanglingMarkers() {
        final Diagnostics withTerminatorDiagnostics = Diagnostics.create();
        final LogicalText withTerminator = LogicalText.of(unit("app.conf", "a\\\n"), Continuation.backslash(),
                LineLimits.defaults(), withTerminatorDiagnostics);
        final Diagnostics withoutTerminatorDiagnostics = Diagnostics.create();
        final LogicalText withoutTerminator = LogicalText.of(unit("app.conf", "a\\"), Continuation.backslash(),
                LineLimits.defaults(), withoutTerminatorDiagnostics);
        final DiagnosticList first = withTerminatorDiagnostics.finish();
        final DiagnosticList second = withoutTerminatorDiagnostics.finish();

        assertAll(
                () -> assertThat(withTerminator.text()).isEqualTo("a\n"),
                () -> assertThat(withTerminator.lineCount()).isEqualTo(1),
                () -> assertThat(first.codeIds()).containsExactly("AN1000"),
                () -> assertThat(first.get(0).anchorSpan()).isEqualTo(Span.of(0, 1, 2)),
                () -> assertThat(withoutTerminator.text()).isEqualTo("a"),
                () -> assertThat(withoutTerminator.hasJoins()).isFalse(),
                () -> assertThat(withoutTerminator.isIdentity()).isFalse(),
                () -> assertThat(withoutTerminator.toSourceOffset(1)).isEqualTo(1),
                () -> assertThat(second.codeIds()).containsExactly("AN1000"),
                () -> assertThat(second.get(0).anchorSpan()).isEqualTo(Span.of(0, 1, 2)));
    }

    @Test
    @DisplayName("copies a continuation marker restored when the following line ends the continuation")
    void copiesRestoredMarker() {
        final LogicalText logical = logical("a+\nb", new EndingContinuation());

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("a+\nb"),
                () -> assertThat(logical.isIdentity()).isTrue(),
                () -> assertThat(logical.toSourceSpan(0, logical.length()))
                        .isEqualTo(logical.physicalUnit().span()));
    }

    @Test
    @DisplayName("preserves mixed terminators and separates a refused continuation line")
    void preservesTerminatorsAndLimitBoundaries() {
        final LogicalText mixed = logical("a\\\r\nb\rc\r\n", Continuation.backslash());
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalText limited = LogicalText.of(unit("app.conf", "ab\\\ncd\n"), Continuation.backslash(),
                new LineLimits(3, 65_536), diagnostics);

        assertAll(
                () -> assertThat(mixed.text()).isEqualTo("ab\rc\r\n"),
                () -> assertThat(mixed.lineCount()).isEqualTo(2),
                () -> assertThat(mixed.lineStart(0)).isZero(),
                () -> assertThat(mixed.lineStart(1)).isEqualTo(3),
                () -> assertThat(limited.text()).isEqualTo("ab\ncd\n"),
                () -> assertThat(limited.lineCount()).isEqualTo(2),
                () -> assertThat(limited.lineStart(1)).isEqualTo(3),
                () -> assertThat(diagnostics.finish().codeIds()).containsExactly("AN1002"));
    }

    @Test
    @DisplayName("maps skipped comment lines and an inserted systemd-style joiner")
    void joinsSystemdStyleContinuation() {
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .joiner(" ")
                .skipCommentLines(CommentSyntax.lineComments("#", ";"))
                .stripLeadingWhitespace(true)
                .build();
        final LogicalText logical = logical("k=v 3\\\n# x\n; y\n    w\n", strategy);

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("k=v 3 w\n"),
                () -> assertThat(logical.lineCount()).isEqualTo(1),
                () -> assertThat(logical.toSourceSpan(4, 7)).isEqualTo(Span.of(0, 4, 20)),
                () -> assertThat(logical.toSourceOffset(5)).isEqualTo(5),
                () -> assertThat(logical.toSourceOffset(6)).isEqualTo(19));
    }

    @Test
    @DisplayName("joins indentation pieces and retains blank lines when followed")
    void joinsIndentationContinuation() {
        final IndentationContinuation strategy = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .headPredicate((@NotNull final String text, final int start, final int end) -> {
                    final int equals = text.indexOf('=', start);
                    return equals >= 0 && equals < end;
                })
                .build();
        final LogicalText logical = logical("k = a\n  b\n\n  c\nd = 1", strategy);

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("k = a\nb\n\nc\nd = 1"),
                () -> assertThat(logical.lineCount()).isEqualTo(2),
                () -> assertThat(logical.lineStart(0)).isZero(),
                () -> assertThat(logical.lineStart(1)).isEqualTo(11));
    }

    @Test
    @DisplayName("rejects invalid public arguments and indices")
    void rejectsInvalidArguments() {
        final SourceUnit unit = unit("app.conf", "a");
        final Diagnostics diagnostics = Diagnostics.create();
        final LogicalText logical = LogicalText.of(unit, Continuation.none(), LineLimits.defaults(), diagnostics);

        assertAll(
                () -> assertThatThrownBy(() -> LogicalText.of(null, Continuation.none(), LineLimits.defaults(),
                        Diagnostics.create())).isInstanceOf(NullPointerException.class).hasMessage("unit"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, null, LineLimits.defaults(), Diagnostics.create()))
                        .isInstanceOf(NullPointerException.class).hasMessage("continuation"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, Continuation.none(), null, Diagnostics.create()))
                        .isInstanceOf(NullPointerException.class).hasMessage("limits"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, Continuation.none(), LineLimits.defaults(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("diagnostics"),
                () -> assertThatThrownBy(() -> LogicalText.of(null, Continuation.none(), LineLimits.defaults(),
                        Diagnostics.create(), Cancellation.NONE)).isInstanceOf(NullPointerException.class)
                        .hasMessage("unit"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, null, LineLimits.defaults(),
                        Diagnostics.create(), Cancellation.NONE)).isInstanceOf(NullPointerException.class)
                        .hasMessage("continuation"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, Continuation.none(), null,
                        Diagnostics.create(), Cancellation.NONE)).isInstanceOf(NullPointerException.class)
                        .hasMessage("limits"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, Continuation.none(), LineLimits.defaults(),
                        null, Cancellation.NONE)).isInstanceOf(NullPointerException.class)
                        .hasMessage("diagnostics"),
                () -> assertThatThrownBy(() -> LogicalText.of(unit, Continuation.none(), LineLimits.defaults(),
                        Diagnostics.create(), null)).isInstanceOf(NullPointerException.class)
                        .hasMessage("cancellation"),
                () -> assertThatThrownBy(() -> logical.lineStart(-1)).isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> logical.lineStart(logical.lineCount()))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> logical.toSourceOffset(logical.length() + 1))
                        .isInstanceOf(IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> logical.toSourceSpan(2, 1))
                        .isInstanceOf(IndexOutOfBoundsException.class));
    }

    @Test
    @DisplayName("polls cancellation on the reader's 1024th physical-line visit")
    void observesCancellationAtReaderInterval() {
        try (CancellationSource source = CancellationSource.create()) {
            source.cancel();
            final LogicalText beforePoll = LogicalText.of(unit("app.conf", "a\n".repeat(1_023)),
                    Continuation.none(), LineLimits.defaults(), Diagnostics.create(), source.token());

            assertAll(
                    () -> assertThat(beforePoll.lineCount()).isEqualTo(1_023),
                    () -> assertThatThrownBy(() -> LogicalText.of(unit("app.conf", "a\n".repeat(1_024)),
                            Continuation.none(), LineLimits.defaults(), Diagnostics.create(), source.token()))
                            .isSameAs(CancelledException.shared()));
        }
    }

    @Test
    @DisplayName("propagates continuation protocol violations")
    void propagatesProtocolViolations() {
        assertThatThrownBy(() -> LogicalText.of(unit("app.conf", "a\\\nb"), new InvalidContinuation(),
                LineLimits.defaults(), Diagnostics.create()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("compares complete logical structure and hashes distinguishing text")
    void comparesAndHashesLogicalStructure() {
        final SourceUnit unit = unit("app.conf", "ab\\\ncd");
        final LogicalText first = LogicalText.of(unit, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final LogicalText equal = LogicalText.of(unit, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final BackslashContinuation spaced = BackslashContinuation.builder().joiner(" ").build();
        final LogicalText differentJoiner = LogicalText.of(unit, spaced, LineLimits.defaults(), Diagnostics.create());
        final LogicalText differentUnit = logical("ab\\\ncd", Continuation.backslash());
        final LogicalText differentText = logical("xy\\\nzw", Continuation.backslash());

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(differentJoiner),
                () -> assertThat(first).isNotEqualTo(differentUnit),
                () -> assertThat(first.hashCode()).isNotEqualTo(differentText.hashCode()),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("logical"));
    }

    /**
     * Creates one named root source unit.
     *
     * @param name the source name
     * @param text the physical text
     * @return the root source unit
     */
    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceMap.create().addRoot(SourceText.of(name, text));
    }

    /**
     * Joins one physical text with fresh diagnostics and the default line limits.
     *
     * @param text the physical text
     * @param continuation the continuation strategy
     * @return the logical text
     */
    @NotNull
    private static LogicalText logical(@NotNull final String text, @NotNull final Continuation continuation) {
        return LogicalText.of(unit("app.conf", text), continuation, LineLimits.defaults(), Diagnostics.create());
    }

    /**
     * Recognizes a plus marker and ends rather than joining the following line.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EndingContinuation implements Continuation {

        /**
         * Recognizes a trailing plus as a continuation marker.
         *
         * @param line the physical line
         * @return the plus offset, or {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            final int end = line.contentEnd();
            return end > line.start() && line.text().charAt(end - 1) == '+' ? end - 1 : NO_MARKER;
        }

        /**
         * Ends the continuation so the pending plus marker is restored.
         *
         * @param state the speculative continuation state
         * @param line the following physical line
         * @return {@link Verdict#END}
         */
        @Override
        @NotNull
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine line) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(line, "line");
            return Verdict.END;
        }

        /**
         * Returns the empty joiner.
         *
         * @return the empty string
         */
        @Override
        @NotNull
        public String joiner() {
            return "";
        }
    }

    /**
     * Returns an out-of-range piece start after accepting a continuation.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InvalidContinuation implements Continuation {

        /**
         * Marks the final content unit as a continuation marker.
         *
         * @param line the physical line
         * @return the final content offset
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            return line.contentEnd() - 1;
        }

        /**
         * Requests that every following line be joined.
         *
         * @param state the speculative continuation state
         * @param line the candidate physical line
         * @return {@link Verdict#JOIN}
         */
        @Override
        @NotNull
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine line) {
            return Verdict.JOIN;
        }

        /**
         * Deliberately violates the piece-start range contract.
         *
         * @param state the speculative continuation state
         * @param line the candidate physical line
         * @return one offset beyond the line end
         */
        @Override
        public int pieceStart(@NotNull final ContinuationState state, @NotNull final PhysicalLine line) {
            return line.end() + 1;
        }

        /**
         * Supplies an empty joiner for the invalid strategy.
         *
         * @return the empty string
         */
        @Override
        @NotNull
        public String joiner() {
            return "";
        }
    }
}

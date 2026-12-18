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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.IndentationContinuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceLimit;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies transformed source registration and physical diagnostic provenance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LogicalTextRegistrationTest {

    @Test
    @DisplayName("registers joined text with copied argument provenance and physical rendering")
    void registersJoinedText() throws IOException {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\\\nb\nc"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final SourceUnit joined = logical.register();
        final SourceOrigin.Expanded origin = (SourceOrigin.Expanded) joined.origin();

        assertAll(
                () -> assertThat(joined).isNotSameAs(physical),
                () -> assertThat(joined.text().asString()).isEqualTo("ab\nc"),
                () -> assertThat(joined.name()).isEqualTo("app.conf (joined)"),
                () -> assertThat(origin.callSite()).isEqualTo(physical.span()),
                () -> assertThat(origin.name()).isEqualTo("logical lines"),
                () -> assertThat(origin.kind()).isEqualTo(ExpansionKind.TEXT_TRANSFORM),
                () -> assertThat(origin.hygiene()).isEqualTo(HygieneMode.NONE),
                () -> assertThat(origin.layout()).isEqualTo(ExpansionLayout.TEXT),
                () -> assertThat(origin.detail()).isEqualTo(ProvenanceDetail.FULL),
                () -> assertThat(origin.definitionSite()).isNull(),
                () -> assertThat(joined.segments().asList()).extracting(segment -> segment.role())
                        .containsExactly(SegmentRole.ARGUMENT, SegmentRole.ARGUMENT),
                () -> assertThat(map.fileLocation(joined.span(1, 1)))
                        .isEqualTo(Span.empty(physical.id(), 3)),
                () -> assertThat(map.fileRange(joined.span(0, 2))).isEqualTo(physical.span(0, 4)),
                () -> assertThat(render(Diagnostic.error(joined.span(0, 2), "joined"), map)).isEqualTo("""
                        error: joined
                         --> app.conf:1:1
                          |
                        1 |   a\\
                          | /_
                        2 |   b
                          | |_^

                        """));
    }

    @Test
    @DisplayName("returns the physical unit for identity text without changing the source map")
    void skipsIdentityRegistration() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\nb"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final int size = map.size();

        assertAll(
                () -> assertThat(logical.register()).isSameAs(physical),
                () -> assertThat(map.size()).isEqualTo(size));
    }

    @Test
    @DisplayName("maps an empty final piece to the registered unit end")
    void mapsEmptyFinalPieceToRegisteredUnitEnd() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "\\\\\n\\"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final SourceUnit joined = logical.register();

        assertAll(
                () -> assertThat(logical.text()).isEqualTo("\\"),
                () -> assertThat(logical.toSourceOffset(logical.length())).isEqualTo(1),
                () -> assertThat(logical.toSourceSpan(logical.length(), logical.length()))
                        .isEqualTo(physical.span(1, 1)),
                () -> assertThat(map.fileLocation(joined.span(logical.length(), logical.length())))
                        .isEqualTo(physical.span(1, 1)));
    }

    @Test
    @DisplayName("interns repeated registration of equal joined content")
    void internsRepeatedRegistration() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\\\nb"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final SourceUnit first = logical.register();
        final int size = map.size();
        final SourceUnit second = logical.register();

        assertAll(
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(map.size()).isEqualTo(size));
    }

    @Test
    @DisplayName("anchors a synthesized joiner at the removed marker")
    void anchorsSynthesizedJoiner() throws IOException {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "k=v 3\\\n# x\n; y\n    w\n"));
        final BackslashContinuation strategy = BackslashContinuation.builder()
                .joiner(" ")
                .skipCommentLines(CommentSyntax.lineComments("#", ";"))
                .stripLeadingWhitespace(true)
                .build();
        final LogicalText logical = LogicalText.of(physical, strategy, LineLimits.defaults(), Diagnostics.create());
        final SourceUnit joined = logical.register();

        assertAll(
                () -> assertThat(joined.segments().size()).isEqualTo(3),
                () -> assertThat(joined.segments().start(0)).isZero(),
                () -> assertThat(joined.segments().segmentLength(0)).isEqualTo(5),
                () -> assertThat(joined.segments().role(0)).isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(joined.segments().start(1)).isEqualTo(5),
                () -> assertThat(joined.segments().segmentLength(1)).isEqualTo(1),
                () -> assertThat(joined.segments().role(1)).isEqualTo(SegmentRole.SYNTHESIZED),
                () -> assertThat(joined.segments().origin(1)).isEqualTo(Span.empty(physical.id(), 5)),
                () -> assertThat(joined.segments().start(2)).isEqualTo(6),
                () -> assertThat(joined.segments().segmentLength(2)).isEqualTo(2),
                () -> assertThat(joined.segments().origin(2)).isEqualTo(physical.span(19, 21)),
                () -> assertThat(map.fileRange(joined.span(5, 6))).isEqualTo(physical.span()),
                () -> assertThat(Provenance.resolve(joined.span(5, 6), map).display())
                        .isEqualTo(Span.empty(physical.id(), 5)),
                () -> assertThat(render(Diagnostic.error(joined.span(6, 7), "copied"), map))
                        .contains("--> app.conf:4:5"),
                () -> assertThat(render(Diagnostic.error(joined.span(5, 6), "joiner"), map))
                        .contains("--> app.conf:1:6"));
    }

    @Test
    @DisplayName("uses an empty anchor when joiner text differs from a CR terminator")
    void registersDifferentJoinerSpelling() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "k = a\r  b"));
        final IndentationContinuation strategy = IndentationContinuation.builder()
                .stripPieces(false)
                .build();
        final LogicalText logical = LogicalText.of(physical, strategy, LineLimits.defaults(), Diagnostics.create());
        final SourceUnit joined = logical.register();

        assertAll(
                () -> assertThat(joined.text().asString()).isEqualTo("k = a\n  b"),
                () -> assertThat(joined.segments().asList()).extracting(segment -> segment.role())
                        .containsExactly(SegmentRole.ARGUMENT, SegmentRole.SYNTHESIZED, SegmentRole.ARGUMENT),
                () -> assertThat(joined.segments().origin(1)).isEqualTo(Span.empty(physical.id(), 5)));
    }

    @Test
    @DisplayName("keeps consecutive synthesized joiners at their distinct physical anchors")
    void keepsConsecutiveJoinerAnchors() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "k\n   \n  b"));
        final IndentationContinuation strategy = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .build();
        final LogicalText logical = LogicalText.of(physical, strategy, LineLimits.defaults(), Diagnostics.create());
        final SourceUnit joined = logical.register();

        assertAll(
                () -> assertThat(joined.text().asString()).isEqualTo("k\n\nb"),
                () -> assertThat(joined.segments().asList()).extracting(segment -> segment.role())
                        .containsExactly(SegmentRole.ARGUMENT, SegmentRole.SYNTHESIZED,
                                SegmentRole.SYNTHESIZED, SegmentRole.ARGUMENT),
                () -> assertThat(joined.segments().origin(1)).isEqualTo(Span.empty(physical.id(), 1)),
                () -> assertThat(joined.segments().origin(2)).isEqualTo(Span.empty(physical.id(), 5)));
    }

    @Test
    @DisplayName("keeps prior registration versions live when joined content changes")
    void keepsDifferentRegistrationVersionsLive() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\\\nb"));
        final LogicalText compact = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final LogicalText spaced = LogicalText.of(physical, BackslashContinuation.builder().joiner(" ").build(),
                LineLimits.defaults(), Diagnostics.create());
        final SourceUnit first = compact.register();
        final SourceUnit second = spaced.register();

        assertAll(
                () -> assertThat(second).isNotSameAs(first),
                () -> assertThat(first.text().asString()).isEqualTo("ab"),
                () -> assertThat(second.text().asString()).isEqualTo("a b"),
                () -> assertThat(map.findUnit(first.id())).isSameAs(first));
    }

    @Test
    @DisplayName("leaves the map unchanged when joined text exceeds its unit-length limit")
    void enforcesSourceUnitLengthLimit() {
        final SourceLimits limits = SourceLimits.defaults().withMaxUnitLength(4);
        final SourceMap map = SourceMap.create(limits);
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\\\nb"));
        final LogicalText logical = LogicalText.of(physical, BackslashContinuation.builder().joiner("xyz").build(),
                LineLimits.defaults(), Diagnostics.create());
        final int size = map.size();

        assertThatThrownBy(logical::register)
                .isInstanceOfSatisfying(SourceLimitException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNIT_LENGTH));
        assertThat(map.size()).isEqualTo(size);
    }

    @Test
    @DisplayName("rejects registration after the physical unit has been swept")
    void rejectsRemovedPhysicalUnit() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\\\nb"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        map.sweep(unit -> false);

        assertThatThrownBy(logical::register).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("rejects registration from a source-map sweep predicate")
    void rejectsRegistrationDuringSweep() {
        final SourceMap map = SourceMap.create();
        final SourceUnit physical = map.addRoot(SourceText.of("app.conf", "a\\\nb"));
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());

        assertThatThrownBy(() -> map.sweep(unit -> {
            logical.register();
            return true;
        })).isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("maps copied joined positions through an already expanded physical unit to the root")
    void mapsNestedPhysicalUnitToRoot() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("app.conf", "a\\\nb"));
        final SourceUnit physical = map.beginExpansion(root.span(), "outer", ExpansionKind.TEXT_TRANSFORM)
                .unitName("outer")
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final LogicalText logical = LogicalText.of(physical, Continuation.backslash(), LineLimits.defaults(),
                Diagnostics.create());
        final SourceUnit joined = logical.register();

        assertThat(map.fileLocation(joined.span(1, 1))).isEqualTo(Span.empty(root.id(), 3));
    }

    /**
     * Renders one diagnostic with deterministic test settings.
     *
     * @param diagnostic the diagnostic to render
     * @param map the source map containing its unit
     * @return the rendered text
     * @throws IOException if the in-memory appendable rejects output
     */
    @NotNull
    private static String render(@NotNull final Diagnostic diagnostic,
                                 @NotNull final SourceMap map) throws IOException {
        final StringBuilder output = new StringBuilder();
        HumanRenderer.forTesting().render(diagnostic, map, output);
        return output.toString();
    }
}

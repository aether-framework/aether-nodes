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

package de.splatgames.aether.nodes.preprocess.ide;

import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.ScratchBuffer;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation, strict editable walks, rename decisions, expansion lookup, and materialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpansionNavigatorTest {

    @Test
    @DisplayName("factory and query parameters reject null with their parameter names")
    void rejectsNullParameters() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThatThrownBy(() -> ExpansionNavigator.of(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("sources"),
                () -> assertThatThrownBy(() -> navigator.expandedOccurrences((Span) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("spelled"),
                () -> assertThatThrownBy(() -> navigator.expandedOccurrences(null, root.id()))
                        .isInstanceOf(NullPointerException.class).hasMessage("spelled"),
                () -> assertThatThrownBy(() -> navigator.expandedOccurrences(root.span(), (SourceId) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("unit"),
                () -> assertThatThrownBy(() -> navigator.expandedOccurrences(root.span(), (ExpandedTokens) null))
                        .isInstanceOf(NullPointerException.class).hasMessage("output"),
                () -> assertThatThrownBy(() -> navigator.editableOrigin(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("expanded"),
                () -> assertThatThrownBy(() -> navigator.navigationTarget(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("expanded"),
                () -> assertThatThrownBy(() -> navigator.renameFeasibility(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("occurrences"),
                () -> assertThatThrownBy(() -> navigator.renameFeasibility(Arrays.asList(root.span(), null)))
                        .isInstanceOf(NullPointerException.class).hasMessage("occurrence"),
                () -> assertThatThrownBy(() -> navigator.expansionsAt(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("site"),
                () -> assertThatThrownBy(() -> navigator.materialize(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("expansion"),
                () -> assertThatThrownBy(() -> navigator.isInMacroBody(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("span"));
    }

    @Test
    @DisplayName("span queries reject unknown, removed, unsealed, and overlong units")
    void validatesEverySpanBeforeWalking() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        final Span unknown = Span.of(99, 0, 0);
        final ScratchBuffer scratch = sources.openScratch("pending", root.span(0, 0));
        final Span pending = Span.of(scratch.unit(), 0, 0);
        final Span overlong = Span.of(root.id(), 0, 4);

        assertAll(
                () -> assertInvalidInitialSpan(navigator, unknown, IllegalArgumentException.class),
                () -> assertInvalidInitialSpan(navigator, pending, IllegalArgumentException.class),
                () -> assertInvalidInitialSpan(navigator, overlong, IndexOutOfBoundsException.class),
                () -> assertThatThrownBy(() -> navigator.expandedOccurrences(root.span(), SourceId.of(99)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> navigator.materialize(SourceId.of(99)))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("rename validates every occurrence before a rejectable mapping")
    void validatesAllRenameOccurrencesBeforeWalking() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final SourceUnit definition = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 1), SegmentRole.DEFINITION)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        final Span overlong = Span.of(root.id(), 0, 4);

        assertThatThrownBy(() -> navigator.renameFeasibility(List.of(definition.span(), overlong)))
                .isInstanceOf(IndexOutOfBoundsException.class)
                .hasMessage("span #0:0..4 exceeds the length 3 of source unit #0");
    }

    @Test
    @DisplayName("span queries reject a unit removed by sweep")
    void rejectsRemovedUnits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final Span removed = root.span(0, 1);
        sources.sweep(candidate -> false);
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertInvalidInitialSpan(navigator, removed, IllegalArgumentException.class);
    }

    @Test
    @DisplayName("editable origins preserve root and included spans")
    void editableUnitsAreFixedPoints() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "include"));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 1), SourceText.of("inc.h", "value"), ResourceId.parse("mem:/inc.h"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        final Span rootSpan = root.span(1, 3);
        final Span includedSpan = included.span(2, 4);

        assertAll(
                () -> assertThat(navigator.editableOrigin(rootSpan)).isSameAs(rootSpan),
                () -> assertThat(navigator.editableOrigin(includedSpan)).isSameAs(includedSpan));
    }

    @Test
    @DisplayName("argument copies map exact subranges while other roles and synthetic units do not")
    void mapsOnlyArgumentCopies() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "0123456789abcdefghij"));
        final SourceUnit argument = sources.beginExpansion(root.span(0, 1), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(10, 15), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit definition = sources.beginExpansion(root.span(1, 2), "D", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(5, 6), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit synthesized = sources.beginExpansion(root.span(2, 3), "S", ExpansionKind.BUILTIN)
                .appendSynthesized("x")
                .finish();
        final SourceUnit generated = sources.addSynthetic(SourceText.of("generated", "x"), "generated", root.span());
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(argument.span(2, 4))).isEqualTo(root.span(12, 14)),
                () -> assertThat(navigator.editableOrigin(definition.span())).isNull(),
                () -> assertThat(navigator.editableOrigin(synthesized.span())).isNull(),
                () -> assertThat(navigator.editableOrigin(generated.span())).isNull());
    }

    @Test
    @DisplayName("crossing and empty expansions are not one-to-one")
    void rejectsCrossingAndEmptyExpansions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abcd"));
        final SourceUnit crossing = sources.beginExpansion(root.span(0, 1), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 1), SegmentRole.ARGUMENT)
                .appendCopied(root.span(1, 2), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit empty = sources.beginExpansion(root.span(1, 2), "E", ExpansionKind.OBJECT_MACRO)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(crossing.span())).isNull(),
                () -> assertThat(navigator.editableOrigin(empty.span())).isNull(),
                () -> assertThat(navigator.renameFeasibility(List.of(crossing.span())))
                        .isEqualTo(new RenameFeasibility.Rejected(
                                crossing.span(), "F", RejectReason.NOT_ONE_TO_ONE)),
                () -> assertThat(navigator.renameFeasibility(List.of(empty.span())))
                        .isEqualTo(new RenameFeasibility.Rejected(
                                empty.span(), "E", RejectReason.NOT_ONE_TO_ONE)));
    }

    @Test
    @DisplayName("empty spans follow the later segment at a boundary")
    void emptySpansUseLaterBoundarySegment() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ab"));
        final SourceUnit expanded = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 1), SegmentRole.ARGUMENT)
                .appendCopied(root.span(1, 2), SegmentRole.DEFINITION)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(expanded.span(0, 0))).isEqualTo(root.span(0, 0)),
                () -> assertThat(navigator.editableOrigin(expanded.span(1, 1))).isNull());
    }

    @Test
    @DisplayName("location mapping ignores resolved-at hygiene overrides")
    void ignoresResolvedAtOverrides() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abcd"));
        final SourceUnit expanded = sources.beginExpansion(root.span(0, 1), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(1, 2), SegmentRole.ARGUMENT, root.span(3, 4))
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(expanded.span())).isEqualTo(root.span(1, 2)),
                () -> assertThat(navigator.navigationTarget(expanded.span())).isEqualTo(root.span(1, 2)));
    }

    @Test
    @DisplayName("synthesized scratch spelling and pending ancestry are not editable")
    void rejectsPendingScratchProvenance() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "a"));
        final ScratchBuffer scratch = sources.openScratch("paste", root.span());
        final Span pasted = scratch.append("x");
        final SourceUnit expanded = sources.beginExpansion(root.span(), "P", ExpansionKind.FUNCTION_MACRO)
                .appendSpelled(pasted)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(expanded.span())).isNull(),
                () -> assertThat(navigator.renameFeasibility(List.of(expanded.span())))
                        .isEqualTo(new RenameFeasibility.Rejected(
                                expanded.span(), "P", RejectReason.SYNTHESIZED)));
    }

    @Test
    @DisplayName("empty and successful rename results are sorted independently of occurrence order")
    void sortsAndDeduplicatesAllowedEdits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abcd"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
        final RenameFeasibility first = navigator.renameFeasibility(
                List.of(root.span(2, 3), root.span(0, 1), root.span(2, 3)));
        final RenameFeasibility second = navigator.renameFeasibility(
                List.of(root.span(0, 1), root.span(2, 3)));

        assertAll(
                () -> assertThat(navigator.renameFeasibility(List.of()))
                        .isEqualTo(new RenameFeasibility.Allowed(List.of())),
                () -> assertThat(first).isEqualTo(new RenameFeasibility.Allowed(
                        List.of(root.span(0, 1), root.span(2, 3)))),
                () -> assertThat(second).isEqualTo(first));
    }

    @Test
    @DisplayName("overlapping edits reject the occurrence mapped to the later edit")
    void rejectsOverlappingEdits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abcd"));
        final SourceUnit first = sources.beginExpansion(root.span(0, 1), "A", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 2), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit second = sources.beginExpansion(root.span(1, 2), "B", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(1, 3), SegmentRole.ARGUMENT)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertThat(navigator.renameFeasibility(List.of(first.span(), second.span())))
                .isEqualTo(new RenameFeasibility.Rejected(
                        second.span(), null, RejectReason.NOT_ONE_TO_ONE));
    }

    @Test
    @DisplayName("the first failing occurrence determines a rejected result")
    void rejectsTheFirstFailureInIterationOrder() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abcd"));
        final SourceUnit definition = sources.beginExpansion(root.span(0, 1), "D", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(2, 3), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit synthesized = sources.beginExpansion(root.span(1, 2), "S", ExpansionKind.BUILTIN)
                .appendSynthesized("x")
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.renameFeasibility(List.of(definition.span(), synthesized.span())))
                        .isEqualTo(new RenameFeasibility.Rejected(
                                definition.span(), "D", RejectReason.IN_DEFINITION_BODY)),
                () -> assertThat(navigator.renameFeasibility(List.of(synthesized.span(), definition.span())))
                        .isEqualTo(new RenameFeasibility.Rejected(
                                synthesized.span(), "S", RejectReason.SYNTHESIZED)));
    }

    @Test
    @DisplayName("macro names are reported only when provenance identifies them safely")
    void appliesMacroNameRule() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abcdefgh"));
        final SourceUnit full = sources.beginExpansion(root.span(0, 1), "F", ExpansionKind.FUNCTION_MACRO)
                .definition(root.span(4, 6))
                .appendCopied(root.span(4, 5), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit assembly = sources.beginExpansion(root.span(), "output", ExpansionKind.PREPROCESSED_OUTPUT)
                .appendCopied(root.span(4, 5), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit transform = sources.beginExpansion(root.span(1, 2), "transform", ExpansionKind.TEXT_TRANSFORM)
                .appendCopied(root.span(4, 5), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit flattenedInside = sources.beginExpansion(
                        root.span(2, 3), "I", ExpansionKind.FUNCTION_MACRO)
                .definition(root.span(4, 6))
                .detail(ProvenanceDetail.FLATTENED)
                .appendCopied(root.span(5, 6), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit flattenedOutside = sources.beginExpansion(
                        root.span(3, 4), "O", ExpansionKind.FUNCTION_MACRO)
                .definition(root.span(4, 6))
                .detail(ProvenanceDetail.FLATTENED)
                .appendCopied(root.span(6, 7), SegmentRole.DEFINITION)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertRejectedName(navigator, full.span(), "F"),
                () -> assertRejectedName(navigator, assembly.span(), null),
                () -> assertRejectedName(navigator, transform.span(), null),
                () -> assertRejectedName(navigator, flattenedInside.span(), "I"),
                () -> assertRejectedName(navigator, flattenedOutside.span(), null));
    }

    @Test
    @DisplayName("equal repeated inclusions collapse to the lower source-unit index")
    void collapsesSameFileInclusions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ab"));
        final ResourceId resource = ResourceId.parse("mem:/inc.h");
        final SourceText firstText = SourceText.of("inc.h", "value");
        final SourceText secondText = SourceText.of("inc.h", new StringBuilder("value").toString());
        final SourceUnit first = sources.addIncluded(root.span(0, 0), firstText, resource);
        final SourceUnit second = sources.addIncluded(root.span(1, 1), secondText, resource);
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(secondText).isEqualTo(firstText).isNotSameAs(firstText),
                () -> assertThat(navigator.renameFeasibility(List.of(second.span(0, 1), first.span(0, 1))))
                        .isEqualTo(new RenameFeasibility.Allowed(List.of(first.span(0, 1)))));
    }

    @Test
    @DisplayName("overlapping edits in repeated inclusions of one file are rejected")
    void rejectsOverlapsAcrossSameFileInclusions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "ab"));
        final ResourceId resource = ResourceId.parse("mem:/inc.h");
        final SourceText text = SourceText.of("inc.h", "aaa");
        final SourceUnit first = sources.addIncluded(root.span(0, 0), text, resource);
        final SourceUnit second = sources.addIncluded(root.span(1, 1), text, resource);
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertThat(navigator.renameFeasibility(List.of(first.span(0, 2), second.span(1, 3))))
                .isEqualTo(new RenameFeasibility.Rejected(
                        second.span(1, 3), null, RejectReason.NOT_ONE_TO_ONE));
    }

    @Test
    @DisplayName("different file text and unresourced roots are not collapsed")
    void retainsDistinctFilesAndUnresourcedRoots() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit host = sources.addRoot(SourceText.of("host.c", "ab"));
        final ResourceId resource = ResourceId.parse("mem:/inc.h");
        final SourceUnit first = sources.addIncluded(
                host.span(0, 0), SourceText.of("inc.h", "a"), resource);
        final SourceUnit second = sources.addIncluded(
                host.span(1, 1), SourceText.of("inc.h", "b"), resource);
        final SourceUnit rootA = sources.addRoot(SourceText.of("a.c", "x"));
        final SourceUnit rootB = sources.addRoot(SourceText.of("b.c", "x"));
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.renameFeasibility(List.of(first.span(), second.span())))
                        .isEqualTo(new RenameFeasibility.Allowed(List.of(first.span(), second.span()))),
                () -> assertThat(navigator.renameFeasibility(List.of(rootB.span(), rootA.span())))
                        .isEqualTo(new RenameFeasibility.Allowed(List.of(rootA.span(), rootB.span()))));
    }

    @Test
    @DisplayName("expansion lookup orders nested calls innermost first and omits assembly")
    void findsExpansionsAtInvocationSites() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "F(G(a))x"));
        final SourceUnit outer = sources.beginExpansion(
                        root.span(0, 7), "F", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final SourceUnit inner = sources.beginExpansion(
                        root.span(2, 6), "G", ExpansionKind.FUNCTION_MACRO)
                .finish();
        sources.beginExpansion(root.span(), "output", ExpansionKind.PREPROCESSED_OUTPUT).finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.expansionsAt(root.span(3, 4)))
                        .extracting(frame -> frame.unit())
                        .containsExactly(inner.id(), outer.id()),
                () -> assertThat(navigator.expansionsAt(root.span(7, 8))).isEmpty(),
                () -> assertThat(navigator.expansionsAt(root.span(7, 7)))
                        .extracting(frame -> frame.unit())
                        .containsExactly(outer.id()));
    }

    @Test
    @DisplayName("expansion lookup retains non-assembly operations")
    void retainsNonAssemblyExpansionOperations() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        sources.beginExpansion(root.span(), "transform", ExpansionKind.TEXT_TRANSFORM).finish();
        sources.beginExpansion(root.span(), "directive", ExpansionKind.DIRECTIVE).finish();
        sources.beginExpansion(root.span(), "output", ExpansionKind.PREPROCESSED_OUTPUT).finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertThat(navigator.expansionsAt(root.span(1, 2)))
                .extracting(frame -> frame.kind())
                .containsExactly(ExpansionKind.TEXT_TRANSFORM, ExpansionKind.DIRECTIVE);
    }

    @Test
    @DisplayName("materialization accepts expansions and rejects ordinary units")
    void materializesOnlyExpansions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final SourceUnit expanded = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.materialize(expanded.id())).isSameAs(expanded.text()),
                () -> assertThatThrownBy(() -> navigator.materialize(root.id()))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("source unit #0 is not an expansion"));
    }

    @Test
    @DisplayName("macro-body classification delegates every segment role to the source map")
    void classifiesMacroBodyRoles() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final SourceUnit expanded = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 1), SegmentRole.ARGUMENT)
                .appendCopied(root.span(1, 2), SegmentRole.DEFINITION)
                .appendSynthesized("x")
                .finish();
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.isInMacroBody(expanded.span(0, 1)))
                        .isEqualTo(sources.isInDefinitionBody(expanded.span(0, 1))).isFalse(),
                () -> assertThat(navigator.isInMacroBody(expanded.span(1, 2)))
                        .isEqualTo(sources.isInDefinitionBody(expanded.span(1, 2))).isTrue(),
                () -> assertThat(navigator.isInMacroBody(expanded.span(2, 3)))
                        .isEqualTo(sources.isInDefinitionBody(expanded.span(2, 3))).isTrue());
    }

    @Test
    @DisplayName("navigator summary reports the allocated unit count")
    void rendersBoundedSummary() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "a"));
        sources.beginExpansion(root.span(), "F", ExpansionKind.OBJECT_MACRO).finish();

        assertThat(ExpansionNavigator.of(sources)).hasToString("ExpansionNavigator[units=2]");
    }

    /**
     * Applies every public span query to one invalid initial span.
     *
     * @param navigator navigator under test
     * @param span invalid initial span
     * @param failure expected exception type
     */
    private static void assertInvalidInitialSpan(@NotNull final ExpansionNavigator navigator,
            @NotNull final Span span,
            @NotNull final Class<? extends Throwable> failure) {
        assertAll(
                () -> assertThatThrownBy(() -> navigator.expandedOccurrences(span)).isInstanceOf(failure),
                () -> assertThatThrownBy(() -> navigator.editableOrigin(span)).isInstanceOf(failure),
                () -> assertThatThrownBy(() -> navigator.navigationTarget(span)).isInstanceOf(failure),
                () -> assertThatThrownBy(() -> navigator.renameFeasibility(List.of(span))).isInstanceOf(failure),
                () -> assertThatThrownBy(() -> navigator.expansionsAt(span)).isInstanceOf(failure),
                () -> assertThatThrownBy(() -> navigator.isInMacroBody(span)).isInstanceOf(failure));
    }

    /**
     * Asserts the macro name selected for one definition-body rejection.
     *
     * @param navigator navigator under test
     * @param occurrence blocked occurrence
     * @param name expected name, or {@code null}
     */
    private static void assertRejectedName(@NotNull final ExpansionNavigator navigator,
            @NotNull final Span occurrence,
            @Nullable final String name) {
        assertThat(navigator.renameFeasibility(List.of(occurrence)))
                .isEqualTo(new RenameFeasibility.Rejected(
                        occurrence, name, RejectReason.IN_DEFINITION_BODY));
    }
}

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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expansion ancestry and file-location query semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapQueryTest {

    @Test
    @DisplayName("argument text maps to its spelling while definition text maps to the complete call site")
    void distinguishesArgumentAndDefinitionBody() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "F(a)B"));
        final SourceUnit expanded = map.beginExpansion(root.span(0, 4), "F", ExpansionKind.FUNCTION_MACRO)
                .definition(root.span(4, 5))
                .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT)
                .appendCopied(root.span(4, 5), SegmentRole.DEFINITION)
                .finish();
        final Span argument = expanded.span(0, 1);
        final Span body = expanded.span(1, 2);

        assertAll(
                () -> assertThat(map.immediateSpelling(argument)).isEqualTo(root.span(2, 3)),
                () -> assertThat(map.spelling(argument)).isEqualTo(root.span(2, 3)),
                () -> assertThat(map.fileLocation(argument)).isEqualTo(root.span(2, 3)),
                () -> assertThat(map.fileLocation(body)).isEqualTo(root.span(0, 4)),
                () -> assertThat(map.immediateCaller(argument)).isEqualTo(root.span(2, 3)),
                () -> assertThat(map.immediateCaller(body)).isEqualTo(root.span(0, 4)),
                () -> assertThat(map.expansion(body)).isEqualTo(root.span(0, 4)),
                () -> assertThat(map.isInDefinitionBody(argument)).isFalse(),
                () -> assertThat(map.isInDefinitionBody(body)).isTrue());
    }

    @Test
    @DisplayName("top caller follows nested argument pass-through to the original file token")
    void followsNestedArguments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "G(b)"));
        final SourceUnit inner = map.beginExpansion(root.span(), "G", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit outer = map.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(inner.span(), SegmentRole.ARGUMENT)
                .finish();

        assertAll(
                () -> assertThat(map.topCaller(outer.span())).isEqualTo(root.span(2, 3)),
                () -> assertThat(map.fileLocation(outer.span())).isEqualTo(root.span(2, 3)),
                () -> assertThat(map.spelling(outer.span())).isEqualTo(root.span(2, 3)));
    }

    @Test
    @DisplayName("empty expanded output falls back to the call-site start conservatively")
    void handlesEmptySegmentTable() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "call"));
        final SourceUnit empty = map.beginExpansion(root.span(), "EMPTY", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .finish();
        final Span position = empty.span();
        final Span expected = Span.empty(root.id(), 0);

        assertAll(
                () -> assertThat(map.immediateSpelling(position)).isEqualTo(expected),
                () -> assertThat(map.fileLocation(position)).isEqualTo(root.span()),
                () -> assertThat(map.immediateCaller(position)).isEqualTo(root.span()),
                () -> assertThat(map.isInDefinitionBody(position)).isTrue(),
                () -> assertThat(map.expansionStack(position)).containsExactly(
                        new ExpansionFrame(empty.id(), "EMPTY", ExpansionKind.OTHER, root.span(), null)));
    }

    @Test
    @DisplayName("crossing one-to-one segments collapses immediate spelling but covering origin spans both")
    void collapsesBoundaryCrossingSpelling() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "ab"));
        final SourceUnit expanded = map.beginExpansion(root.span(), "SPLIT", ExpansionKind.OTHER)
                .appendCopied(root.span(0, 1), SegmentRole.DEFINITION)
                .appendCopied(root.span(1, 2), SegmentRole.ARGUMENT)
                .finish();

        assertAll(
                () -> assertThat(map.immediateSpelling(expanded.span()))
                        .isEqualTo(Span.empty(root.id(), 0)),
                () -> assertThat(expanded.segments().coveringOrigin(0, 2)).isEqualTo(root.span()));
    }

    @Test
    @DisplayName("file ranges reject different units and reversed endpoints and clamp the file end")
    void validatesFileRangeEndpoints() {
        final SourceMap map = SourceMap.create();
        final SourceUnit first = map.addRoot(SourceText.of("first", "ab"));
        final SourceUnit second = map.addRoot(SourceText.of("second", "xy"));
        final SourceUnit different = map.beginExpansion(first.span(), "DIFFERENT", ExpansionKind.OTHER)
                .appendCopied(first.span(0, 1), SegmentRole.ARGUMENT)
                .appendCopied(second.span(0, 1), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit reversed = map.beginExpansion(first.span(), "REVERSED", ExpansionKind.OTHER)
                .appendCopied(first.span(1, 2), SegmentRole.ARGUMENT)
                .appendCopied(first.span(0, 1), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit last = map.beginExpansion(first.span(), "LAST", ExpansionKind.OTHER)
                .appendCopied(first.span(1, 2), SegmentRole.ARGUMENT)
                .finish();

        assertAll(
                () -> assertThat(map.fileRange(different.span())).isNull(),
                () -> assertThat(map.fileRange(reversed.span())).isNull(),
                () -> assertThat(map.fileRange(last.span())).isEqualTo(first.span(1, 2)),
                () -> assertThat(map.fileRange(last.span(1, 1)))
                        .isEqualTo(Span.empty(first.id(), 2)));
    }

    @Test
    @DisplayName("file ranges retain complete call sites reached by both definition endpoints")
    void retainsCompleteCallSiteForDefinitionFileRanges() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "CALLSITE body"));
        final Span callSite = root.span(0, 8);
        final SourceUnit expanded = map.beginExpansion(callSite, "CALL", ExpansionKind.OTHER)
                .appendCopied(root.span(9, 13), SegmentRole.DEFINITION)
                .finish();

        assertAll(
                () -> assertThat(map.fileLocation(expanded.span())).isEqualTo(callSite),
                () -> assertThat(map.fileRange(expanded.span())).isEqualTo(callSite));
    }

    @Test
    @DisplayName("extracting virtual text through the map materializes its owning unit")
    void extractsVirtualTextWithMaterialization() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "ab"));
        final SourceUnit virtual = map.beginExpansion(root.span(), "VIRTUAL", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(virtual.isMaterialized()).isFalse();
        assertAll(
                () -> assertThat(map.text(virtual.span())).isEqualTo("ab"),
                () -> assertThat(virtual.isMaterialized()).isTrue());
    }

    @Test
    @DisplayName("expansion stacks skip preprocessing assembly frames but retain their ancestry")
    void skipsPreprocessedOutputFrames() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit macro = map.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit assembly = map.beginExpansion(macro.span(), "preprocess", ExpansionKind.PREPROCESSED_OUTPUT)
                .appendCopied(macro.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(map.expansionStack(assembly.span())).containsExactly(
                new ExpansionFrame(macro.id(), "F", ExpansionKind.FUNCTION_MACRO, root.span(), null));
    }

    @Test
    @DisplayName("non-expanded units are fixed points and synthetic causes map outward")
    void handlesNonExpandedAndSyntheticUnits() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abc"));
        final SourceUnit unanchored = map.addSynthetic(SourceText.of("generated", "x"), "generated", null);
        final SourceUnit anchored = map.addSynthetic(
                SourceText.of("generated", "y"), "anchored", root.span(1, 2));
        final Span rootSpan = root.span(1, 2);
        final Span generated = unanchored.span();

        assertAll(
                () -> assertThat(map.immediateSpelling(rootSpan)).isEqualTo(rootSpan),
                () -> assertThat(map.spelling(rootSpan)).isEqualTo(rootSpan),
                () -> assertThat(map.expansion(rootSpan)).isEqualTo(rootSpan),
                () -> assertThat(map.fileLocation(rootSpan)).isEqualTo(rootSpan),
                () -> assertThat(map.immediateCaller(generated)).isEqualTo(generated),
                () -> assertThat(map.topCaller(generated)).isEqualTo(generated),
                () -> assertThat(map.isInDefinitionBody(generated)).isFalse(),
                () -> assertThat(map.expansionStack(generated)).isEmpty(),
                () -> assertThat(map.fileLocation(anchored.span())).isEqualTo(root.span(1, 2)));
    }

    @Test
    @DisplayName("queries stop at an unsealed scratch reached through expansion ancestry")
    void stopsQueriesAtUnsealedScratchAncestry() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "call"));
        final ScratchBuffer scratch = map.openScratch("pasted", root.span());
        final Span spelling = scratch.append("joined");
        final SourceUnit spelled = map.beginExpansion(root.span(), "SPELL", ExpansionKind.FUNCTION_MACRO)
                .appendSpelled(spelling)
                .finish();
        final SourceUnit copied = map.beginExpansion(root.span(), "COPY", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(spelling, SegmentRole.ARGUMENT)
                .finish();
        final Span expected = Span.of(scratch.unit(), 0, 3);

        assertAll(
                () -> assertThat(map.spelling(spelled.span(0, 3))).isEqualTo(expected),
                () -> assertThat(map.fileLocation(copied.span(0, 3))).isEqualTo(expected),
                () -> assertThat(map.fileRange(copied.span(0, 3))).isEqualTo(expected),
                () -> assertThat(map.topCaller(copied.span(0, 3))).isEqualTo(expected),
                () -> assertThat(map.isInDefinitionBody(copied.span(0, 3))).isFalse());
    }

    @Test
    @DisplayName("all span queries distinguish null unknown removed unsealed and out-of-bounds inputs")
    void validatesQueryInputs() {
        final SourceMap map = SourceMap.create();
        final ResourceId resource = ResourceId.virtual("root");
        final SourceUnit removed = map.addRoot(SourceText.of("root", "x"), resource);
        map.addRoot(SourceText.of("root", "y"), resource);
        map.sweep((final SourceUnit ignored) -> true);
        final SourceUnit live = map.findRoot(resource);
        final ScratchBuffer scratch = map.openScratch("scratch", null);
        scratch.append("x");

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> map.spelling(null))
                        .withMessage("span"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.fileLocation(Span.empty(SourceId.of(99), 0)))
                        .withMessageContaining("unknown source unit"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.immediateCaller(Span.empty(removed.id(), 0)))
                        .withMessageContaining("removed source unit"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.expansion(Span.empty(scratch.unit(), 0)))
                        .withMessageContaining("unsealed scratch source unit"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> map.isInDefinitionBody(Span.of(live.id(), 0, 2)))
                        .withMessageContaining("exceeds the length"));
    }
}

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

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies expansion recording, merging, confinement, pooling, limits and lifecycle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpansionBuilderTest {

    @Test
    @DisplayName("copies across expanded origin boundaries split and never merge across them")
    void confinesCopiesToOriginSegments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdefghij"));
        final SourceUnit origin = map.beginExpansion(root.span(), "ORIGIN", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(0, 4), SegmentRole.DEFINITION)
                .appendCopied(root.span(4, 10), SegmentRole.ARGUMENT)
                .finish();

        final ExpansionBuilder builder = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .appendCopied(origin.span(), SegmentRole.ARGUMENT);
        final SourceUnit copied = builder.finish();
        final SegmentMap segments = copied.segments();

        assertAll(
                () -> assertThat(segments.size()).isEqualTo(2),
                () -> assertThat(segments.role(0)).isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(segments.role(1)).isEqualTo(SegmentRole.ARGUMENT),
                () -> assertThat(segments.origin(0)).isEqualTo(origin.span(0, 4)),
                () -> assertThat(segments.origin(1)).isEqualTo(origin.span(4, 10)),
                () -> assertThat(copied.text().asString()).isEqualTo("abcdefghij"));
    }

    @Test
    @DisplayName("resolved-at overrides apply to every copied piece split at origin boundaries")
    void appliesResolvedAtToEveryConfinedCopiedPiece() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdef"));
        final SourceUnit origin = map.beginExpansion(root.span(), "ORIGIN", ExpansionKind.OTHER)
                .appendCopied(root.span(0, 3), SegmentRole.DEFINITION)
                .appendCopied(root.span(3, 6), SegmentRole.ARGUMENT)
                .finish();
        final Span resolvedAt = root.span(0, 1);

        final SourceUnit copied = map.beginExpansion(root.span(), "COPY", ExpansionKind.OTHER)
                .appendCopied(origin.span(), SegmentRole.ARGUMENT, resolvedAt)
                .finish();

        assertAll(
                () -> assertThat(copied.segments().size()).isEqualTo(2),
                () -> assertThat(copied.segments().origin(0)).isEqualTo(origin.span(0, 3)),
                () -> assertThat(copied.segments().origin(1)).isEqualTo(origin.span(3, 6)),
                () -> assertThat(copied.segments().resolvedAt(0)).isEqualTo(resolvedAt),
                () -> assertThat(copied.segments().resolvedAt(1)).isEqualTo(resolvedAt));
    }

    @Test
    @DisplayName("contiguous root copies merge while resolved-at overrides block both adjacent merges")
    void mergesOnlyCompatibleCopiedSegments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdef"));
        final ExpansionBuilder merged = map.beginExpansion(root.span(), "MERGED", ExpansionKind.OTHER)
                .appendCopied(root.span(0, 2), SegmentRole.ARGUMENT)
                .appendCopied(root.span(2, 4), SegmentRole.ARGUMENT);
        final SourceUnit mergedUnit = merged.finish();
        final SourceUnit split = map.beginExpansion(root.span(), "SPLIT", ExpansionKind.OTHER)
                .appendCopied(root.span(0, 2), SegmentRole.ARGUMENT)
                .appendCopied(root.span(2, 4), SegmentRole.ARGUMENT, root.span(0, 1))
                .appendCopied(root.span(4, 6), SegmentRole.ARGUMENT)
                .finish();

        assertAll(
                () -> assertThat(mergedUnit.segments().size()).isOne(),
                () -> assertThat(mergedUnit.segments().origin(0)).isEqualTo(root.span(0, 4)),
                () -> assertThat(split.segments().size()).isEqualTo(3),
                () -> assertThat(split.segments().resolvedAt(0)).isNull(),
                () -> assertThat(split.segments().resolvedAt(1)).isEqualTo(root.span(0, 1)),
                () -> assertThat(split.segments().resolvedAt(2)).isNull());
    }

    @Test
    @DisplayName("empty appends neither create segments nor lock configuration")
    void ignoresEmptyAppends() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final ScratchBuffer scratch = map.openScratch("scratch", null);
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "EMPTY", ExpansionKind.OTHER)
                .appendCopied(root.span(0, 0), SegmentRole.ARGUMENT)
                .appendSynthesized("")
                .appendSynthesized("", root.span(0, 0))
                .appendSpelled(Span.empty(scratch.unit(), 0))
                .layout(ExpansionLayout.VIRTUAL)
                .detail(ProvenanceDetail.FLATTENED)
                .hygiene(HygieneMode.CALL_SITE)
                .unitName("empty");

        assertAll(
                () -> assertThat(builder.length()).isZero(),
                () -> assertThat(builder.segmentCount()).isZero());
        final SourceUnit unit = builder.finish();
        assertAll(
                () -> assertThat(unit.length()).isZero(),
                () -> assertThat(unit.segments().size()).isZero(),
                () -> assertThat(unit.isMaterialized()).isFalse(),
                () -> assertThat(unit.text().asString()).isEmpty());
    }

    @Test
    @DisplayName("configuration locks after the first non-empty append")
    void locksConfigurationAfterContent() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "LOCKED", ExpansionKind.OTHER)
                .appendSynthesized("x");

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.layout(ExpansionLayout.VIRTUAL))
                        .withMessage("expansion content has already been appended"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.definition(root.span()))
                        .withMessage("expansion content has already been appended"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.hygiene(HygieneMode.NONE))
                        .withMessage("expansion content has already been appended"));
    }

    @Test
    @DisplayName("equal-length synthesized anchors require equal characters")
    void validatesEqualLengthSynthesizedAnchors() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abxy"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> map.beginExpansion(root.span(), "BAD", ExpansionKind.OTHER)
                        .appendSynthesized("ab", root.span(2, 4)))
                .withMessageContaining("characters differ")
                .withMessageContaining("appendSpelled");

        final SourceUnit exact = map.beginExpansion(root.span(), "EXACT", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendSynthesized("ab", root.span(0, 2))
                .finish();
        final SourceUnit anchored = map.beginExpansion(root.span(), "ANCHOR", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendSynthesized("ab", root.span(2, 2))
                .finish();

        assertAll(
                () -> assertThat(exact.text().asString()).isEqualTo("ab"),
                () -> assertThat(exact.segments().synthesizedText(0)).isNull(),
                () -> assertThat(anchored.text().asString()).isEqualTo("ab"),
                () -> assertThat(anchored.segments().synthesizedText(0)).isEqualTo("ab"));
    }

    @Test
    @DisplayName("anchored synthesized appends retain their text when their merged length reaches anchor length")
    void retainsSynthesizedTextWhenMergedAnchorLengthMatches() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "XYZ"));
        final Span anchor = root.span();
        final SourceUnit virtual = map.beginExpansion(root.span(), "VIRTUAL", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendSynthesized("a", anchor)
                .appendSynthesized("bc", anchor)
                .finish();
        final SourceUnit text = map.beginExpansion(root.span(), "TEXT", ExpansionKind.OTHER)
                .appendSynthesized("a", anchor)
                .appendSynthesized("bc", anchor)
                .finish();

        assertAll(
                () -> assertThat(virtual.segments().size()).isEqualTo(2),
                () -> assertThat(virtual.segments().synthesizedText(0)).isEqualTo("a"),
                () -> assertThat(virtual.segments().synthesizedText(1)).isEqualTo("bc"),
                () -> assertThat(virtual.text().asString()).isEqualTo("abc"),
                () -> assertThat(map.immediateSpelling(virtual.span())).isEqualTo(virtual.span()),
                () -> assertThat(text.segments().size()).isEqualTo(2),
                () -> assertThat(text.text().asString()).isEqualTo("abc"),
                () -> assertThat(map.immediateSpelling(text.span())).isEqualTo(text.span()));
    }

    @Test
    @DisplayName("merging synthesized text assembles the final pool after merge decisions")
    void poolsMergedSynthesizedText() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "a"));
        final Span anchor = root.span(0, 1);

        final SourceUnit unit = map.beginExpansion(root.span(), "POOL", ExpansionKind.OTHER)
                .layout(ExpansionLayout.VIRTUAL)
                .appendSynthesized("a", anchor)
                .appendSynthesized("bc", anchor)
                .finish();

        assertAll(
                () -> assertThat(unit.segments().size()).isOne(),
                () -> assertThat(unit.segments().origin(0)).isEqualTo(anchor),
                () -> assertThat(unit.segments().synthesizedText(0)).isEqualTo("abc"),
                () -> assertThat(unit.text().asString()).isEqualTo("abc"));
    }

    @Test
    @DisplayName("spelled and synthesized segments remain distinct even with equal anchors")
    void keepsSpelledAndSynthesizedSegmentsDistinct() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "call"));
        final ScratchBuffer scratch = map.openScratch("scratch", null);
        final Span spelling = scratch.append("x");

        final SourceUnit unit = map.beginExpansion(root.span(), "DISTINCT", ExpansionKind.OTHER)
                .appendSpelled(spelling)
                .appendSynthesized("x", spelling)
                .finish();

        assertAll(
                () -> assertThat(unit.segments().size()).isEqualTo(2),
                () -> assertThat(unit.text().asString()).isEqualTo("xx"));
    }

    @Test
    @DisplayName("defaults and explicit configuration are retained in the expanded origin")
    void retainsDefaultsAndConfiguration() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "call definition"));
        final SourceUnit defaults = map.beginExpansion(root.span(0, 4), "FOO", ExpansionKind.FUNCTION_MACRO)
                .appendSynthesized("x")
                .finish();
        final SourceUnit configured = map.beginExpansion(root.span(0, 4), "BAR", ExpansionKind.OBJECT_MACRO)
                .definition(root.span(5, 15))
                .hygiene(HygieneMode.DEF_SITE)
                .detail(ProvenanceDetail.FLATTENED)
                .unitName("bar output")
                .appendSynthesized("y")
                .finish();
        final SourceOrigin.Expanded defaultOrigin = expanded(defaults);
        final SourceOrigin.Expanded configuredOrigin = expanded(configured);

        assertAll(
                () -> assertThat(defaults.name()).isEqualTo("<FOO expansion>"),
                () -> assertThat(defaultOrigin.definitionSite()).isNull(),
                () -> assertThat(defaultOrigin.hygiene()).isEqualTo(HygieneMode.NONE),
                () -> assertThat(defaultOrigin.layout()).isEqualTo(ExpansionLayout.TEXT),
                () -> assertThat(defaultOrigin.detail()).isEqualTo(ProvenanceDetail.FULL),
                () -> assertThat(configured.name()).isEqualTo("bar output"),
                () -> assertThat(configuredOrigin.definitionSite()).isEqualTo(root.span(5, 15)),
                () -> assertThat(configuredOrigin.hygiene()).isEqualTo(HygieneMode.DEF_SITE),
                () -> assertThat(configuredOrigin.detail()).isEqualTo(ProvenanceDetail.FLATTENED));
    }

    @Test
    @DisplayName("successful finish makes the builder single-use")
    void rejectsEveryOperationAfterFinish() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "ONCE", ExpansionKind.OTHER)
                .appendSynthesized("x");
        builder.finish();

        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(builder::finish)
                        .withMessage("expansion is finished"),
                () -> assertThatIllegalStateException().isThrownBy(() -> builder.appendSynthesized("y"))
                        .withMessage("expansion is finished"),
                () -> assertThatIllegalStateException().isThrownBy(builder::length)
                        .withMessage("expansion is finished"),
                () -> assertThatIllegalStateException().isThrownBy(builder::toString)
                        .withMessage("expansion is finished"));
    }

    @Test
    @DisplayName("equal segment tables intern while changed content supersedes the prior version")
    void internsAndVersionsExpansions() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit first = expansionOf(map, root, "a");
        final SourceUnit equal = expansionOf(map, root, "a");
        final SourceUnit changed = expansionOf(map, root, "b");

        assertAll(
                () -> assertThat(equal).isSameAs(first),
                () -> assertThat(changed).isNotSameAs(first),
                () -> assertThat(map.isSuperseded(first.id())).isTrue(),
                () -> assertThat(map.isSuperseded(changed.id())).isFalse());
    }

    @Test
    @DisplayName("unit-length failures leave output state unchanged")
    void checksLengthBeforeMutation() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxUnitLength(2));
        final SourceUnit root = map.addRoot(SourceText.of("root", "ab"));
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "LIMIT", ExpansionKind.OTHER)
                .appendSynthesized("ab");

        assertThatThrownBy(() -> builder.appendSynthesized("c"))
                .isInstanceOfSatisfying(SourceLimitException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNIT_LENGTH));
        assertAll(
                () -> assertThat(builder.length()).isEqualTo(2),
                () -> assertThat(builder.segmentCount()).isOne());
    }

    @Test
    @DisplayName("copied and spelled unit-length failures leave output state unchanged")
    void checksCopiedAndSpelledLengthBeforeMutation() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxUnitLength(2));
        final SourceUnit root = map.addRoot(SourceText.of("root", "ab"));
        final ScratchBuffer scratch = map.openScratch("spelling", null);
        final Span spelling = scratch.append("x");
        final ExpansionBuilder copied = map.beginExpansion(root.span(), "COPIED", ExpansionKind.OTHER)
                .appendSynthesized("ab");
        final ExpansionBuilder spelled = map.beginExpansion(root.span(), "SPELLED", ExpansionKind.OTHER)
                .appendSynthesized("ab");

        assertAll(
                () -> assertThatThrownBy(() -> copied.appendCopied(root.span(0, 1), SegmentRole.ARGUMENT))
                        .isInstanceOfSatisfying(SourceLimitException.class,
                                exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNIT_LENGTH)),
                () -> assertThat(copied.length()).isEqualTo(2),
                () -> assertThat(copied.segmentCount()).isOne(),
                () -> assertThatThrownBy(() -> spelled.appendSpelled(spelling))
                        .isInstanceOfSatisfying(SourceLimitException.class,
                                exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.UNIT_LENGTH)),
                () -> assertThat(spelled.length()).isEqualTo(2),
                () -> assertThat(spelled.segmentCount()).isOne());
    }

    @Test
    @DisplayName("explicit synthetic text is accepted as a spelled segment origin")
    void acceptsExplicitSyntheticSourcesForSpelledSegments() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "call"));
        final SourceUnit synthetic = map.addSynthetic(
                SourceText.of("generated", "spell"), "generated", root.span());

        final SourceUnit expanded = map.beginExpansion(root.span(), "SPELL", ExpansionKind.OTHER)
                .appendSpelled(synthetic.span(1, 4))
                .finish();

        assertAll(
                () -> assertThat(expanded.segments().origin(0)).isEqualTo(synthetic.span(1, 4)),
                () -> assertThat(expanded.text().asString()).isEqualTo("pel"));
    }

    @Test
    @DisplayName("a failed finish leaves the builder and next allocation id unchanged for retry")
    void retriesAfterFailedFinish() {
        final SourceLimits limits = SourceLimits.defaults().withMaxTotalLength(3);
        final SourceMap map = SourceMap.create(limits);
        final SourceUnit root = map.addRoot(SourceText.of("keep", "x"));
        map.addRoot(SourceText.of("drop", "y"));
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "RETRY", ExpansionKind.OTHER)
                .appendSynthesized("zz");

        assertThatThrownBy(builder::finish)
                .isInstanceOfSatisfying(SourceLimitException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(SourceLimit.TOTAL_LENGTH));
        assertAll(
                () -> assertThat(map.size()).isEqualTo(2),
                () -> assertThat(builder.length()).isEqualTo(2));

        map.sweep((final SourceUnit candidate) -> candidate == root);
        final SourceUnit finished = builder.finish();
        assertAll(
                () -> assertThat(finished.id()).isEqualTo(SourceId.of(2)),
                () -> assertThat(finished.text().asString()).isEqualTo("zz"));
    }

    @Test
    @DisplayName("begin expansion rejects one level beyond the configured depth before appending")
    void checksExpansionDepthAtBegin() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxExpansionDepth(1));
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit first = map.beginExpansion(root.span(), "FIRST", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThatThrownBy(() -> map.beginExpansion(first.span(), "SECOND", ExpansionKind.OTHER))
                .isInstanceOfSatisfying(SourceLimitException.class, exception -> assertAll(
                        () -> assertThat(exception.limit()).isEqualTo(SourceLimit.EXPANSION_DEPTH),
                        () -> assertThat(exception.maximum()).isEqualTo(1),
                        () -> assertThat(exception.actual()).isEqualTo(2),
                        () -> assertThat(exception.site()).isEqualTo(first.span())));
    }

    @Test
    @DisplayName("copied roles and spelled source kinds are validated")
    void validatesAppendKinds() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final ExpansionBuilder builder = map.beginExpansion(root.span(), "VALIDATE", ExpansionKind.OTHER);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.appendCopied(root.span(), SegmentRole.SYNTHESIZED))
                        .withMessage("copied segments must be DEFINITION or ARGUMENT"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> builder.appendSpelled(root.span()))
                        .withMessageContaining("require a scratch or synthetic source unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.layout(null))
                        .withMessage("layout"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> builder.appendSynthesized(null))
                        .withMessage("synthesized"));
    }

    /**
     * Returns the expanded origin of a unit built by this test.
     *
     * @param unit the expanded unit
     * @return its expanded origin
     */
    @NotNull
    private static SourceOrigin.Expanded expanded(@NotNull final SourceUnit unit) {
        return (SourceOrigin.Expanded) unit.origin();
    }

    /**
     * Builds one same-key synthesized expansion for interning assertions.
     *
     * @param map the receiving lineage
     * @param root the call-site unit
     * @param text the synthesized content
     * @return the completed unit
     */
    @NotNull
    private static SourceUnit expansionOf(@NotNull final SourceMap map, @NotNull final SourceUnit root,
                                          @NotNull final String text) {
        return map.beginExpansion(root.span(), "SAME", ExpansionKind.OTHER)
                .appendSynthesized(text)
                .finish();
    }
}

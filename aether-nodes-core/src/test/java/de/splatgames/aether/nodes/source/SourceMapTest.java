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
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-lineage additions, interning, access, limits and expansion validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapTest {

    @Test
    @DisplayName("root interning versions and reversion preserve stable ids")
    void internsAndRevertsRootVersions() {
        final SourceMap map = SourceMap.create();
        final ResourceId resource = ResourceId.parse("file:///p/a.cfg");
        final SourceUnit first = map.addRoot(text("a.cfg", "x=1"), resource);
        final SourceUnit same = map.addRoot(text("a.cfg", "x=1"), resource);
        final SourceUnit second = map.addRoot(text("a.cfg", "x=2"), resource);

        assertAll(
                () -> assertThat(first.id()).isEqualTo(SourceId.of(0)),
                () -> assertThat(same).isSameAs(first),
                () -> assertThat(second.id()).isEqualTo(SourceId.of(1)),
                () -> assertThat(map.isSuperseded(first.id())).isTrue(),
                () -> assertThat(map.isSuperseded(second.id())).isFalse());

        final SourceUnit reverted = map.addRoot(text("a.cfg", "x=1"), resource);
        assertAll(
                () -> assertThat(reverted).isSameAs(first),
                () -> assertThat(map.isSuperseded(first.id())).isFalse(),
                () -> assertThat(map.isSuperseded(second.id())).isTrue(),
                () -> assertThat(map.findRoot(resource)).isSameAs(first),
                () -> assertThat(map.sweep((final SourceUnit root) -> true)).isOne(),
                () -> assertThat(map.findUnit(second.id())).isNull(),
                () -> assertThat(map.size()).isEqualTo(2));
    }

    @Test
    @DisplayName("root resource presence is part of content under the derived virtual key")
    void distinguishesGivenRootResource() {
        final SourceMap map = SourceMap.create();
        final SourceText text = text("in", "1");
        final SourceUnit unresourced = map.addRoot(text);
        final SourceUnit resourced = map.addRoot(text, ResourceId.virtual("in"));

        assertAll(
                () -> assertThat(unresourced.id()).isEqualTo(SourceId.of(0)),
                () -> assertThat(resourced.id()).isEqualTo(SourceId.of(1)),
                () -> assertThat(map.isSuperseded(unresourced.id())).isTrue(),
                () -> assertThat(map.findRoot(ResourceId.virtual("in"))).isSameAs(resourced),
                () -> assertThat(resourced.resource()).isEqualTo(ResourceId.virtual("in")));
    }

    @Test
    @DisplayName("include keys use directive starts and retain the first matching span")
    void internsIncludedOccurrencesBySite() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(text("a.cfg", "abcdef"));
        final SourceText includedText = text("b.cfg", "b");
        final ResourceId resource = ResourceId.parse("file:///p/b.cfg");
        final SourceUnit first = map.addIncluded(root.span(0, 3), includedText, resource);
        final SourceUnit same = map.addIncluded(root.span(0, 5), includedText, resource);
        final SourceUnit second = map.addIncluded(root.span(4, 5), includedText, resource);

        assertAll(
                () -> assertThat(same).isSameAs(first),
                () -> assertThat(second).isNotSameAs(first),
                () -> assertThat(map.includeStack(first.id())).containsExactly(
                        new IncludeFrame(first.id(), root.span(0, 3), resource)),
                () -> assertThat(map.includeStack(second.id())).containsExactly(
                        new IncludeFrame(second.id(), root.span(4, 5), resource)));
    }

    @Test
    @DisplayName("synthetic content equality includes the text name under a cause and description key")
    void versionsSyntheticTextByCompleteContent() {
        final SourceMap map = SourceMap.create();
        final SourceUnit first = map.addSynthetic(text("<a>", "x"), "generated", null);
        final SourceUnit changedName = map.addSynthetic(text("<b>", "x"), "generated", null);

        assertAll(
                () -> assertThat(changedName).isNotSameAs(first),
                () -> assertThat(map.isSuperseded(first.id())).isTrue(),
                () -> assertThat(map.sweep((final SourceUnit root) -> true)).isOne(),
                () -> assertThat(map.findUnit(first.id())).isNull(),
                () -> assertThat(map.findUnit(changedName.id())).isSameAs(changedName));
    }

    @Test
    @DisplayName("access methods distinguish unknown removed and out-of-bounds spans")
    void validatesAccessAndSpanReferences() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(text("a", "abc"));
        map.addRoot(text("other", "x"));

        assertAll(
                () -> assertThat(map.text(root.span(1, 3))).isEqualTo("bc"),
                () -> assertThat(map.isEditable(root.id())).isTrue(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.unit(SourceId.of(5)))
                        .withMessage("unknown source unit #5"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.unit(-1))
                        .withMessage("unknown source unit index -1"),
                () -> assertThat(map.findUnit(SourceId.of(5))).isNull(),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> map.text(Span.of(0, 2, 99)))
                        .withMessage("Range [2, 99) out of bounds for length 3"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.findUnit(null))
                        .withMessage("id"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> map.text(null))
                        .withMessage("span"));

        map.sweep((final SourceUnit candidate) -> candidate != root);
        assertAll(
                () -> assertThat(map.findUnit(root.id())).isNull(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.unit(root.id()))
                        .withMessage("removed source unit #0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addIncluded(
                                root.span(0, 1), text("b", "b"), ResourceId.virtual("b")))
                        .withMessage("span #0:0..1 refers to removed source unit #0"));
    }

    @Test
    @DisplayName("addition span validation reports unknown and excessive bounds literally")
    void validatesAdditionSpans() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(text("a", "abc"));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addIncluded(
                                Span.of(7, 0, 0), text("b", "b"), ResourceId.virtual("b")))
                        .withMessage("span #7:0..0 refers to unknown source unit #7"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addIncluded(
                                Span.of(0, 0, 99), text("b", "b"), ResourceId.virtual("b")))
                        .withMessage("span #0:0..99 exceeds the length 3 of source unit #0"));

        map.addRoot(text("a", "changed"));
        assertThat(map.addSynthetic(text("generated", "x"), "generated", root.span(0, 1)).parent())
                .isSameAs(root);
    }

    @Test
    @DisplayName("units returns an ordered immutable snapshot independent of later additions")
    void snapshotsUnitsInIdOrder() {
        final SourceMap map = SourceMap.create();
        final SourceUnit first = map.addRoot(text("a", "a"));
        final List<SourceUnit> snapshot = map.units();
        final SourceUnit second = map.addRoot(text("b", "b"));

        assertAll(
                () -> assertThat(snapshot).containsExactly(first),
                () -> assertThat(map.units()).containsExactly(first, second),
                () -> assertThatThrownBy(() -> snapshot.add(second))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(map.toString()).isEqualTo("SourceMap[ids=2, live=2]"));
    }

    @Test
    @DisplayName("live-unit and allocation limits leave the map unchanged and consume no id")
    void enforcesUnitAndAllocationLimits() {
        final SourceMap liveLimited = SourceMap.create(SourceLimits.defaults().withMaxUnits(2));
        liveLimited.addRoot(text("a", "a"));
        liveLimited.addRoot(text("b", "b"));
        final SourceLimitException units = catchLimit(() -> liveLimited.addRoot(text("c", "c")));

        assertAll(
                () -> assertThat(units.limit()).isEqualTo(SourceLimit.UNITS),
                () -> assertThat(units.maximum()).isEqualTo(2),
                () -> assertThat(units.actual()).isEqualTo(3),
                () -> assertThat(units.site()).isNull(),
                () -> assertThat(liveLimited.size()).isEqualTo(2));
        liveLimited.sweep((final SourceUnit root) -> !root.name().equals("a"));
        assertThat(liveLimited.addRoot(text("c", "c")).id()).isEqualTo(SourceId.of(2));

        final SourceMap allocationLimited = SourceMap.create(
                SourceLimits.defaults().withMaxAllocatedIds(3));
        final SourceUnit first = allocationLimited.addRoot(text("a", "a"));
        allocationLimited.addRoot(text("b", "b"));
        allocationLimited.addRoot(text("c", "c"));
        assertThat(allocationLimited.addRoot(text("a", "a"))).isSameAs(first);
        allocationLimited.sweep((final SourceUnit root) -> false);
        final SourceLimitException allocated = catchLimit(
                () -> allocationLimited.addRoot(text("d", "d")));
        assertAll(
                () -> assertThat(allocated.limit()).isEqualTo(SourceLimit.ALLOCATED_IDS),
                () -> assertThat(allocated.maximum()).isEqualTo(3),
                () -> assertThat(allocated.actual()).isEqualTo(4),
                () -> assertThat(allocationLimited.units()).isEmpty());
    }

    @Test
    @DisplayName("unit and total length limits accept boundaries and reject one over")
    void enforcesLengthLimits() {
        final SourceMap unitLimited = SourceMap.create(
                SourceLimits.defaults().withMaxUnitLength(5));
        final SourceLimitException unitLength = catchLimit(
                () -> unitLimited.addRoot(text("x", "123456")));
        final SourceUnit atLimit = unitLimited.addRoot(text("y", "12345"));

        final SourceMap totalLimited = SourceMap.create(
                SourceLimits.defaults().withMaxTotalLength(8));
        totalLimited.addRoot(text("a", "12345"));
        final SourceLimitException total = catchLimit(
                () -> totalLimited.addRoot(text("b", "1234")));
        final SourceUnit empty = totalLimited.addRoot(text("empty", ""));

        assertAll(
                () -> assertThat(unitLength.limit()).isEqualTo(SourceLimit.UNIT_LENGTH),
                () -> assertThat(unitLength.maximum()).isEqualTo(5),
                () -> assertThat(unitLength.actual()).isEqualTo(6),
                () -> assertThat(atLimit.id()).isEqualTo(SourceId.of(0)),
                () -> assertThat(total.limit()).isEqualTo(SourceLimit.TOTAL_LENGTH),
                () -> assertThat(total.maximum()).isEqualTo(8),
                () -> assertThat(total.actual()).isEqualTo(9),
                () -> assertThat(empty.length()).isZero());
    }

    @Test
    @DisplayName("replacement limit failures preserve the current root version")
    void preservesCurrentVersionsWhenReplacementFailsALimit() {
        final ResourceId unitResource = ResourceId.virtual("unit");
        final SourceMap unitLimited = SourceMap.create(
                SourceLimits.defaults().withMaxUnitLength(5));
        final SourceUnit unitCurrent = unitLimited.addRoot(text("unit", "old"), unitResource);
        final SourceLimitException unitLength = catchLimit(
                () -> unitLimited.addRoot(text("unit", "123456"), unitResource));

        final ResourceId totalResource = ResourceId.virtual("total");
        final SourceMap totalLimited = SourceMap.create(
                SourceLimits.defaults().withMaxTotalLength(4));
        final SourceUnit totalCurrent = totalLimited.addRoot(text("total", "old"), totalResource);
        final SourceLimitException totalLength = catchLimit(
                () -> totalLimited.addRoot(text("total", "next"), totalResource));

        assertAll(
                () -> assertThat(unitLength.limit()).isEqualTo(SourceLimit.UNIT_LENGTH),
                () -> assertThat(unitLimited.isSuperseded(unitCurrent.id())).isFalse(),
                () -> assertThat(unitLimited.findRoot(unitResource)).isSameAs(unitCurrent),
                () -> assertThat(unitLimited.findUnit(unitCurrent.id())).isSameAs(unitCurrent),
                () -> assertThat(totalLength.limit()).isEqualTo(SourceLimit.TOTAL_LENGTH),
                () -> assertThat(totalLimited.isSuperseded(totalCurrent.id())).isFalse(),
                () -> assertThat(totalLimited.findRoot(totalResource)).isSameAs(totalCurrent),
                () -> assertThat(totalLimited.findUnit(totalCurrent.id())).isSameAs(totalCurrent));
    }

    @Test
    @DisplayName("include depth limit reports the rejected directive site")
    void enforcesIncludeDepth() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxIncludeDepth(2));
        final SourceUnit root = map.addRoot(text("r", "r"));
        final SourceUnit first = map.addIncluded(
                root.span(), text("i1", "1"), ResourceId.virtual("i1"));
        final SourceUnit second = map.addIncluded(
                first.span(), text("i2", "2"), ResourceId.virtual("i2"));
        final Span site = second.span();
        final SourceLimitException failure = catchLimit(
                () -> map.addIncluded(site, text("i3", "3"), ResourceId.virtual("i3")));

        assertAll(
                () -> assertThat(first.includeDepth()).isOne(),
                () -> assertThat(second.includeDepth()).isEqualTo(2),
                () -> assertThat(failure.limit()).isEqualTo(SourceLimit.INCLUDE_DEPTH),
                () -> assertThat(failure.maximum()).isEqualTo(2),
                () -> assertThat(failure.actual()).isEqualTo(3),
                () -> assertThat(failure.site()).isEqualTo(site),
                () -> assertThat(failure.getMessage())
                        .endsWith(" at #2:0..1"));
    }

    @Test
    @DisplayName("expansion depth and declaration-order limit priority are enforced")
    void enforcesExpansionDepthAndPriority() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxExpansionDepth(2));
        final SourceUnit root = map.addRoot(text("r", "r"));
        final SourceUnit first = addExpansion(map, root.span(), root.span(), "e1", "x");
        final SourceUnit second = addExpansion(map, first.span(), first.span(), "e2", "x");
        final SourceLimitException depth = catchLimit(
                () -> addExpansion(map, second.span(), second.span(), "e3", "x"));

        final SourceLimits limits = SourceLimits.defaults().withMaxUnits(1).withMaxUnitLength(1);
        final SourceMap priority = SourceMap.create(limits);
        priority.addRoot(text("a", "a"));
        final SourceLimitException firstLimit = catchLimit(
                () -> priority.addRoot(text("b", "too long")));

        assertAll(
                () -> assertThat(depth.limit()).isEqualTo(SourceLimit.EXPANSION_DEPTH),
                () -> assertThat(depth.maximum()).isEqualTo(2),
                () -> assertThat(depth.actual()).isEqualTo(3),
                () -> assertThat(depth.site()).isEqualTo(second.span()),
                () -> assertThat(firstLimit.limit()).isEqualTo(SourceLimit.UNITS));
    }

    @Test
    @DisplayName("expanded additions validate layout length and every provenance span")
    void validatesExpandedUnits() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(text("root", "ab"));
        final SegmentMap textSegments = copiedSegments(root.span());
        final SourceOrigin.Expanded textOrigin = origin(root.span(), "macro", ExpansionLayout.TEXT, textSegments);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(textOrigin, text("wrong", "x")))
                        .withMessage("text length 1 differs from segment length 2"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(
                                origin(root.span(), "text-pool", ExpansionLayout.TEXT, syntheticSegments("ab")),
                                text("text-pool", "ab")))
                        .withMessage("TEXT expansion must not have a synthesized text pool"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(
                                origin(root.span(), "virtual", ExpansionLayout.VIRTUAL, syntheticSegments(null)),
                                text("virtual", "ab")))
                        .withMessage("VIRTUAL expansion requires a synthesized text pool"));

        final SourceUnit expanded = map.addExpanded(textOrigin, text("macro", "ab"));
        assertAll(
                () -> assertThat(expanded.isEditable()).isFalse(),
                () -> assertThat(expanded.segments()).isEqualTo(textSegments),
                () -> assertThat(map.addExpanded(textOrigin, text("macro", "ab"))).isSameAs(expanded));
    }

    @Test
    @DisplayName("definition sites are validated and distinguish otherwise equal expansions")
    void validatesAndKeysExpandedDefinitionSites() {
        final SourceMap map = SourceMap.create();
        final SourceUnit callSite = map.addRoot(text("call", "ab"));
        final SourceUnit definition = map.addRoot(text("definition", "d"));
        final SegmentMap segments = copiedSegments(callSite.span());
        final SourceOrigin.Expanded unknown = origin(
                callSite.span(), Span.of(7, 0, 0), "macro", ExpansionLayout.TEXT, segments);
        final SourceOrigin.Expanded outOfBounds = origin(
                callSite.span(), Span.of(definition.id(), 0, 2), "macro", ExpansionLayout.TEXT, segments);
        final SourceUnit first = map.addExpanded(
                origin(callSite.span(), definition.span(), "macro", ExpansionLayout.TEXT, segments),
                text("macro", "ab"));
        final SourceUnit differentDefinition = map.addExpanded(
                origin(callSite.span(), callSite.span(), "macro", ExpansionLayout.TEXT, segments),
                text("macro", "ab"));

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(unknown, text("macro", "ab")))
                        .withMessage("span #7:0..0 refers to unknown source unit #7"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(outOfBounds, text("macro", "ab")))
                        .withMessage("span #1:0..2 exceeds the length 1 of source unit #1"),
                () -> assertThat(differentDefinition).isNotSameAs(first),
                () -> assertThat(map.isSuperseded(first.id())).isFalse());
    }

    @Test
    @DisplayName("virtual expansion interning retains the first text and text name for equal segment data")
    void retainsFirstVirtualExpansionText() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(text("root", "ab"));
        final SegmentMap segments = syntheticSegments("ab");
        final SourceOrigin.Expanded origin = origin(root.span(), "virtual", ExpansionLayout.VIRTUAL, segments);
        final SourceUnit first = map.addExpanded(origin, text("M", "ab"));
        final SourceUnit repeated = map.addExpanded(origin, text("other", "zz"));

        assertAll(
                () -> assertThat(repeated).isSameAs(first),
                () -> assertThat(repeated.name()).isEqualTo("M"),
                () -> assertThat(repeated.text()).isEqualTo(text("M", "ab")));
    }

    @Test
    @DisplayName("expanded interning survives unrelated sweeps and versions changed segment data")
    void internsExpandedContent() {
        final SourceMap map = SourceMap.create();
        final SourceUnit kept = map.addRoot(text("kept", "ab"));
        final SourceUnit removed = map.addRoot(text("removed", "z"));
        final SourceOrigin.Expanded firstOrigin = origin(
                kept.span(), "macro", ExpansionLayout.TEXT, copiedSegments(kept.span()));
        final SourceUnit first = map.addExpanded(firstOrigin, text("macro", "ab"));

        map.sweep((final SourceUnit root) -> root != removed);
        final SourceUnit same = map.addExpanded(firstOrigin, text("macro", "ab"));
        final SegmentMap split = SegmentMap.of(
                new int[]{1, 1}, new byte[]{1, 1}, new int[]{kept.index(), kept.index()},
                new int[]{0, 1}, new int[]{1, 1}, new int[0], new Span[0], null);
        final SourceUnit changed = map.addExpanded(
                origin(kept.span(), "macro", ExpansionLayout.TEXT, split), text("macro", "ab"));

        assertAll(
                () -> assertThat(same).isSameAs(first),
                () -> assertThat(changed).isNotSameAs(first),
                () -> assertThat(map.isSuperseded(first.id())).isTrue());
    }

    @Test
    @DisplayName("expanded additions reject segment and override references to removed units")
    void rejectsRemovedExpandedReferences() {
        final SourceMap map = SourceMap.create();
        final SourceUnit kept = map.addRoot(text("kept", "a"));
        final SourceUnit removed = map.addRoot(text("removed", "b"));
        map.sweep((final SourceUnit root) -> root == kept);

        final SegmentMap originRemoved = copiedSegments(removed.span());
        final SegmentMap overrideRemoved = SegmentMap.of(
                new int[]{1}, new byte[]{1}, new int[]{kept.index()}, new int[]{0}, new int[]{1},
                new int[]{0}, new Span[]{removed.span()}, null);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(
                                origin(kept.span(), "origin", ExpansionLayout.TEXT, originRemoved),
                                text("origin", "b")))
                        .withMessageContaining("refers to removed source unit #1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(
                                origin(kept.span(), "override", ExpansionLayout.TEXT, overrideRemoved),
                                text("override", "a")))
                        .withMessageContaining("refers to removed source unit #1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> map.addExpanded(
                                origin(kept.span(), removed.span(), "definition", ExpansionLayout.TEXT,
                                        copiedSegments(kept.span())),
                                text("definition", "a")))
                        .withMessageContaining("refers to removed source unit #1"));
    }

    @Test
    @DisplayName("include stack is innermost first and stops at expansion boundaries")
    void buildsIncludeStacks() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(text("root", "r"));
        final ResourceId firstResource = ResourceId.virtual("first");
        final ResourceId secondResource = ResourceId.virtual("second");
        final SourceUnit first = map.addIncluded(root.span(), text("first", "1"), firstResource);
        final SourceUnit second = map.addIncluded(first.span(), text("second", "2"), secondResource);
        final SourceUnit expanded = addExpansion(map, second.span(), second.span(), "expanded", "2");
        final SourceUnit throughExpansion = map.addIncluded(
                expanded.span(), text("third", "3"), ResourceId.virtual("third"));

        assertAll(
                () -> assertThat(map.includeStack(second.id())).containsExactly(
                        new IncludeFrame(second.id(), first.span(), secondResource),
                        new IncludeFrame(first.id(), root.span(), firstResource)),
                () -> assertThat(map.includeStack(root.id())).isEmpty(),
                () -> assertThat(map.includeStack(expanded.id())).isEmpty(),
                () -> assertThat(map.includeStack(throughExpansion.id())).containsExactly(
                        new IncludeFrame(throughExpansion.id(), expanded.span(), ResourceId.virtual("third"))));
    }

    @Test
    @DisplayName("lineage and limit usage produce the documented literal results")
    void supportsDocumentedUsage() {
        final SourceMap sources = SourceMap.create();
        final ResourceId app = ResourceId.parse("file:///project/app.cfg");
        final SourceUnit first = sources.addRoot(
                text("app.cfg", "@include \"net.cfg\"\n"), app);
        final SourceUnit again = sources.addRoot(
                text("app.cfg", "@include \"net.cfg\"\n"), app);
        final SourceUnit net = sources.addIncluded(
                first.span(0, 18), text("net.cfg", "port = 80\n"),
                Objects.requireNonNull(app.resolve("net.cfg")));
        final String result = first.id() + " " + again.id() + " " + net + " "
                + sources.includeStack(net.id()).size();

        assertThat(result).isEqualTo("#0 #0 #1 included net.cfg (10 chars) 1");
    }

    /**
     * Creates source text with a short literal name and content.
     *
     * @param name the display name
     * @param value the exact contents
     * @return a new source-text value
     */
    @NotNull
    private static SourceText text(@NotNull final String name, @NotNull final String value) {
        return SourceText.of(name, value);
    }

    /**
     * Captures the required source-limit exception from an operation.
     *
     * @param operation the operation expected to exceed a source limit
     * @return the thrown source-limit exception
     */
    @NotNull
    private static SourceLimitException catchLimit(@NotNull final Runnable operation) {
        final Throwable thrown = org.assertj.core.api.Assertions.catchThrowable(operation::run);
        assertThat(thrown).isInstanceOf(SourceLimitException.class);
        return (SourceLimitException) thrown;
    }

    /**
     * Creates one argument segment covering the supplied spelling.
     *
     * @param spelling the copied origin span
     * @return a text-layout-compatible segment table
     */
    @NotNull
    private static SegmentMap copiedSegments(@NotNull final Span spelling) {
        return SegmentMap.of(
                new int[]{spelling.length()}, new byte[]{1}, new int[]{spelling.unit().index()},
                new int[]{spelling.start()}, new int[]{spelling.length()}, new int[0], new Span[0], null);
    }

    /**
     * Creates one synthesized segment with optional virtual text storage.
     *
     * @param pool synthesized text, or {@code null} for no pool
     * @return a one-segment table
     */
    @NotNull
    private static SegmentMap syntheticSegments(@Nullable final String pool) {
        return SegmentMap.of(
                new int[]{2}, new byte[]{2}, new int[]{-1}, new int[]{0}, new int[]{0},
                new int[0], new Span[0], pool);
    }

    /**
     * Creates standard expansion metadata around a supplied table.
     *
     * @param callSite the invocation span
     * @param name the stable expansion name
     * @param layout the expansion layout
     * @param segments the output provenance table
     * @return a complete expanded origin
     */
    @NotNull
    private static SourceOrigin.Expanded origin(@NotNull final Span callSite, @NotNull final String name,
                                                @NotNull final ExpansionLayout layout,
                                                @NotNull final SegmentMap segments) {
        return origin(callSite, null, name, layout, segments);
    }

    /**
     * Creates standard expansion metadata with an optional definition site.
     *
     * @param callSite the invocation span
     * @param definitionSite the optional definition span
     * @param name the stable expansion name
     * @param layout the expansion layout
     * @param segments the output provenance table
     * @return a complete expanded origin
     */
    @NotNull
    private static SourceOrigin.Expanded origin(@NotNull final Span callSite, @Nullable final Span definitionSite,
                                                @NotNull final String name, @NotNull final ExpansionLayout layout,
                                                @NotNull final SegmentMap segments) {
        return new SourceOrigin.Expanded(
                callSite, definitionSite, name, ExpansionKind.OTHER, HygieneMode.NONE,
                layout, ProvenanceDetail.FULL, segments);
    }

    /**
     * Adds one text-layout expansion with the supplied call site, spelling and output.
     *
     * @param map the target lineage
     * @param callSite the invocation span
     * @param spelling the copied output spelling
     * @param name the stable expansion name
     * @param output the materialized output text
     * @return the expanded source unit
     */
    @NotNull
    private static SourceUnit addExpansion(@NotNull final SourceMap map, @NotNull final Span callSite,
                                           @NotNull final Span spelling, @NotNull final String name,
                                           @NotNull final String output) {
        return map.addExpanded(
                origin(callSite, name, ExpansionLayout.TEXT, copiedSegments(spelling)),
                text(name, output));
    }
}

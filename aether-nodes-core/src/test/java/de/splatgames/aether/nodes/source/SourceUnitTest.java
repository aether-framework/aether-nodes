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
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source-unit accessors, origin-derived properties and bounded spans.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceUnitTest {

    @Test
    @DisplayName("standalone creates one editable materialized root unit")
    void createsStandaloneRoot() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));

        assertAll(
                () -> assertThat(unit.id()).isEqualTo(SourceId.of(0)),
                () -> assertThat(unit.index()).isZero(),
                () -> assertThat(unit.map().size()).isOne(),
                () -> assertThat(unit.name()).isEqualTo("input.calc"),
                () -> assertThat(unit.resource()).isNull(),
                () -> assertThat(unit.origin()).isInstanceOf(SourceOrigin.Root.class),
                () -> assertThat(unit.text()).isEqualTo(SourceText.of("input.calc", "1 + * 2")),
                () -> assertThat(unit.length()).isEqualTo(7),
                () -> assertThat(unit.isMaterialized()).isTrue(),
                () -> assertThat(unit.parent()).isNull(),
                () -> assertThat(unit.includeDepth()).isZero(),
                () -> assertThat(unit.expansionDepth()).isZero(),
                () -> assertThat(unit.isEditable()).isTrue(),
                () -> assertThat(unit.segments()).isNull(),
                () -> assertThat(unit.span()).isEqualTo(Span.of(0, 0, 7)),
                () -> assertThat(unit.span(4, 5)).isEqualTo(Span.of(0, 4, 5)),
                () -> assertThat(unit.toString()).isEqualTo("#0 root input.calc (7 chars)"));
    }

    @Test
    @DisplayName("unit spans use the source-text bounds message")
    void boundsChecksSpans() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("input.calc", "1 + * 2"));

        assertAll(
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> unit.span(5, 4))
                        .withMessage("Range [5, 4) out of bounds for length 7"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> unit.span(0, 8))
                        .withMessage("Range [0, 8) out of bounds for length 7"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> SourceUnit.standalone(null))
                        .withMessage("text"));
    }

    @Test
    @DisplayName("included and synthetic units derive parent depth editability and resource")
    void derivesIncludedAndSyntheticProperties() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("a.cfg", "abc"), ResourceId.virtual("a"));
        final SourceUnit included = map.addIncluded(
                root.span(0, 1), SourceText.of("b.cfg", "b"), ResourceId.virtual("b"));
        final SourceUnit synthetic = map.addSynthetic(
                SourceText.of("<gen>", "z"), "generated", included.span());

        assertAll(
                () -> assertThat(included.parent()).isSameAs(root),
                () -> assertThat(included.includeDepth()).isOne(),
                () -> assertThat(included.expansionDepth()).isZero(),
                () -> assertThat(included.resource()).isEqualTo(ResourceId.virtual("b")),
                () -> assertThat(included.isEditable()).isTrue(),
                () -> assertThat(synthetic.parent()).isSameAs(included),
                () -> assertThat(synthetic.includeDepth()).isOne(),
                () -> assertThat(synthetic.expansionDepth()).isZero(),
                () -> assertThat(synthetic.resource()).isNull(),
                () -> assertThat(synthetic.isEditable()).isFalse(),
                () -> assertThat(synthetic.toString()).isEqualTo("#2 synthetic <gen> (1 chars)"));
    }

    @Test
    @DisplayName("expanded units carry segments and consecutive expansion depth")
    void derivesExpandedProperties() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "ab"));
        final SourceUnit first = addExpansion(map, root.span(0, 1), root.span(0, 1), "first");
        final SourceUnit second = addExpansion(map, first.span(), first.span(), "second");
        final SourceUnit included = map.addIncluded(
                first.span(), SourceText.of("inc", "i"), ResourceId.virtual("inc"));

        assertAll(
                () -> assertThat(first.parent()).isSameAs(root),
                () -> assertThat(first.includeDepth()).isZero(),
                () -> assertThat(first.expansionDepth()).isOne(),
                () -> assertThat(first.isEditable()).isFalse(),
                () -> assertThat(first.segments()).isNotNull(),
                () -> assertThat(second.parent()).isSameAs(first),
                () -> assertThat(second.expansionDepth()).isEqualTo(2),
                () -> assertThat(included.includeDepth()).isOne(),
                () -> assertThat(included.expansionDepth()).isZero());
    }

    @Test
    @DisplayName("removed unit objects remain immutable and usable")
    void retainedObjectSurvivesSweep() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("old", "abc"));

        map.sweep((final SourceUnit ignored) -> false);

        assertAll(
                () -> assertThat(map.findUnit(root.id())).isNull(),
                () -> assertThat(root.map()).isSameAs(map),
                () -> assertThat(root.text().asString()).isEqualTo("abc"),
                () -> assertThat(root.span()).isEqualTo(Span.of(0, 0, 3)));
    }

    /**
     * Adds one text-layout expansion with one equal-length argument segment.
     *
     * @param map the lineage receiving the expansion
     * @param callSite the expansion call site
     * @param spelling the copied argument spelling
     * @param name the output text name
     * @return the new or interned expanded unit
     */
    @NotNull
    private static SourceUnit addExpansion(@NotNull final SourceMap map, @NotNull final Span callSite,
                                           @NotNull final Span spelling, @NotNull final String name) {
        final SegmentMap segments = SegmentMap.of(
                new int[]{spelling.length()},
                new byte[]{1},
                new int[]{spelling.unit().index()},
                new int[]{spelling.start()},
                new int[]{spelling.length()},
                new int[0],
                new Span[0],
                null);
        final SourceOrigin.Expanded origin = new SourceOrigin.Expanded(
                callSite, null, name, ExpansionKind.OTHER, HygieneMode.NONE,
                ExpansionLayout.TEXT, ProvenanceDetail.FULL, segments);
        return map.addExpanded(origin, SourceText.of(name, "x".repeat(spelling.length())));
    }
}

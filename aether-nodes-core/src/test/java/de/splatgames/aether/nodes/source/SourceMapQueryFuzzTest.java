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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.HashSet;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

/**
 * Fuzzes bounded location queries against a fixed mixed-role expansion lineage.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapQueryFuzzTest {

    @FuzzTest
    @DisplayName("random in-bounds spans yield live distinct bounded query results")
    void queryInvariants(@NotNull final FuzzedDataProvider data) {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abcdef"));
        final SourceUnit first = map.beginExpansion(root.span(0, 2), "FIRST", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(2, 4), SegmentRole.ARGUMENT)
                .appendSynthesized("+")
                .appendCopied(root.span(4, 6), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit nested = map.beginExpansion(root.span(0, 2), "NESTED", ExpansionKind.FUNCTION_MACRO)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(first.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit second = map.beginExpansion(root.span(0, 2), "SECOND", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(2, 4), SegmentRole.ARGUMENT)
                .appendSynthesized("+")
                .appendCopied(root.span(4, 6), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit selected = switch (data.consumeInt(0, 2)) {
            case 0 -> first;
            case 1 -> nested;
            default -> second;
        };
        final int firstOffset = data.consumeInt(0, selected.length());
        final int secondOffset = data.consumeInt(0, selected.length());
        final Span span = selected.span(Math.min(firstOffset, secondOffset), Math.max(firstOffset, secondOffset));

        assertLive(map, map.immediateSpelling(span));
        assertLive(map, map.spelling(span));
        assertLive(map, map.expansion(span));
        assertLive(map, map.fileLocation(span));
        assertLive(map, map.immediateCaller(span));
        assertLive(map, map.topCaller(span));
        map.isInDefinitionBody(span);
        map.expansionStack(span);
        final Span range = map.fileRange(span);
        if (range != null) {
            assertLive(map, range);
            if (range.start() > range.end()) {
                throw new AssertionError("file range reversed its endpoints");
            }
        }
        final List<Span> down = map.mapDown(map.fileLocation(span));
        if (down.size() > 65_536) {
            throw new AssertionError("map-down result exceeded its hard cap");
        }
        for (final Span result : down) {
            assertLive(map, result);
        }
        if (new HashSet<>(down).size() != down.size()) {
            throw new AssertionError("map-down results are not distinct");
        }
        assertBreadthFirstLevelOrder(map.mapDown(root.span(2, 4)), first, second, nested);
    }

    /**
     * Checks that a query result identifies a live unit and remains in bounds.
     *
     * @param map the source lineage
     * @param span the query result
     */
    private static void assertLive(@NotNull final SourceMap map, @NotNull final Span span) {
        final SourceUnit unit = map.findUnit(span.unit());
        if (unit == null || span.end() > unit.length()) {
            throw new AssertionError("query produced an unknown or out-of-bounds span");
        }
    }

    /**
     * Verifies the known lineage's sorted order within each breadth-first map-down level.
     *
     * @param spans the ranges returned for the root argument spelling
     * @param first the first-level expansion with the lower id
     * @param second the first-level expansion with the higher id
     * @param nested the second-level expansion whose id lies between the first-level ids
     */
    private static void assertBreadthFirstLevelOrder(@NotNull final List<Span> spans,
                                                      @NotNull final SourceUnit first,
                                                      @NotNull final SourceUnit second,
                                                      @NotNull final SourceUnit nested) {
        final List<Span> expected = List.of(first.span(0, 2), second.span(0, 2), nested.span(0, 2));
        if (!spans.equals(expected)) {
            throw new AssertionError("map-down results are not breadth-first with sorted levels");
        }
    }
}

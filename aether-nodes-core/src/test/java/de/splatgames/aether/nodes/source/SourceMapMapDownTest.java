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
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic reverse provenance indexing and traversal bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapMapDownTest {

    @Test
    @DisplayName("one spelling copied twice maps to both destination segments in start order")
    void returnsDuplicateCopiesInOneExpansion() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit twice = map.beginExpansion(root.span(), "TWICE", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .appendSynthesized(" ")
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(map.mapDown(root.span())).containsExactly(
                twice.span(0, 1), twice.span(2, 3));
    }

    @Test
    @DisplayName("copies in distinct expansion units are sorted by unit id")
    void sortsAcrossExpansionUnits() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit first = map.beginExpansion(root.span(), "FIRST", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit second = map.beginExpansion(root.span(), "SECOND", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.DEFINITION)
                .finish();

        assertThat(map.mapDown(root.span())).containsExactly(first.span(), second.span());
    }

    @Test
    @DisplayName("breadth-first levels precede later lower-numbered expansion units")
    void keepsBreadthFirstLevelsAheadOfGlobalUnitOrder() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit first = map.beginExpansion(root.span(), "FIRST", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit nested = map.beginExpansion(root.span(), "NESTED", ExpansionKind.OTHER)
                .appendCopied(first.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit second = map.beginExpansion(root.span(), "SECOND", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(map.mapDown(root.span())).containsExactly(first.span(), second.span(), nested.span());
    }

    @Test
    @DisplayName("argument-only file-location round trips are discoverable through map down")
    void roundTripsArgumentPath() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "abc"));
        final SourceUnit first = map.beginExpansion(root.span(), "FIRST", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(1, 2), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit second = map.beginExpansion(root.span(), "SECOND", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(first.span(), SegmentRole.ARGUMENT)
                .finish();

        final Span file = map.fileLocation(second.span());
        assertAll(
                () -> assertThat(file).isEqualTo(root.span(1, 2)),
                () -> assertThat(map.mapDown(file)).contains(first.span(), second.span()));
    }

    @Test
    @DisplayName("a cached index extends when later units copy the same origin")
    void extendsCachedIndex() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit first = map.beginExpansion(root.span(), "FIRST", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(map.mapDown(root.span())).containsExactly(first.span());

        final SourceUnit second = map.beginExpansion(root.span(), "SECOND", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(map.mapDown(root.span())).containsExactly(first.span(), second.span());
    }

    @Test
    @DisplayName("sweeping invalidates cached rows for removed expansion units")
    void removesSweptRows() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit old = map.beginExpansion(root.span(), "SAME", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        assertThat(map.mapDown(root.span())).containsExactly(old.span());
        final SourceUnit current = map.beginExpansion(root.span(), "SAME", ExpansionKind.OTHER)
                .appendSynthesized("_")
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        final int removed = map.sweep((final SourceUnit ignored) -> true);

        assertAll(
                () -> assertThat(removed).isOne(),
                () -> assertThat(map.mapDown(root.span())).containsExactly(current.span(1, 2)),
                () -> assertThat(map.findUnit(old.id())).isNull());
    }

    @Test
    @DisplayName("reverse traversal stops at the configured expansion-depth level")
    void capsTraversalDepth() {
        final SourceMap map = SourceMap.create(SourceLimits.defaults().withMaxExpansionDepth(2));
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        final SourceUnit first = map.beginExpansion(root.span(), "FIRST", ExpansionKind.OTHER)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit second = map.beginExpansion(first.span(), "SECOND", ExpansionKind.OTHER)
                .appendCopied(first.span(), SegmentRole.ARGUMENT)
                .finish();

        assertThat(map.mapDown(root.span())).containsExactly(first.span(), second.span());
    }

    @Test
    @DisplayName("more than 65536 sibling matches are truncated deterministically")
    void capsResultCount() {
        final SourceMap map = SourceMap.create();
        final SourceUnit root = map.addRoot(SourceText.of("root", "x"));
        SourceUnit lastIncluded = null;
        SourceUnit firstExcluded = null;
        for (int index = 0; index < 65_537; index++) {
            final SourceUnit unit = map.beginExpansion(root.span(), "E" + index, ExpansionKind.OTHER)
                    .appendCopied(root.span(), SegmentRole.ARGUMENT)
                    .finish();
            if (index == 65_535) {
                lastIncluded = unit;
            } else if (index == 65_536) {
                firstExcluded = unit;
            }
        }

        final List<Span> mapped = map.mapDown(root.span());
        final SourceUnit included = lastIncluded;
        final SourceUnit excluded = firstExcluded;

        assertAll(
                () -> assertThat(mapped).hasSize(65_536),
                () -> assertThat(mapped.getLast()).isEqualTo(included.span()),
                () -> assertThat(mapped).doesNotContain(excluded.span()));
    }
}

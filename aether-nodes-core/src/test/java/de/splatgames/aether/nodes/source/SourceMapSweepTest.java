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
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies atomic source-map sweeping, derived removal and chunk release.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceMapSweepTest {

    @Test
    @DisplayName("rejected roots and their dependants are removed in ascending topological order")
    void removesRejectedRootsAndDependants() {
        final SourceMap map = SourceMap.create();
        final SourceUnit a = map.addRoot(SourceText.of("a.cfg", "a"));
        final SourceUnit b = map.addRoot(SourceText.of("b.cfg", "b"));
        final SourceUnit included = map.addIncluded(
                b.span(), SourceText.of("inc.cfg", "i"), ResourceId.virtual("inc"));
        final List<SourceId> seen = new ArrayList<>();

        final int removed = map.sweep((final SourceUnit root) -> {
            seen.add(root.id());
            return !root.name().equals("b.cfg");
        });

        assertAll(
                () -> assertThat(removed).isEqualTo(2),
                () -> assertThat(seen).containsExactly(a.id(), b.id()),
                () -> assertThat(map.units()).containsExactly(a),
                () -> assertThat(map.findUnit(b.id())).isNull(),
                () -> assertThat(map.findUnit(included.id())).isNull());
    }

    @Test
    @DisplayName("superseded roots are removed without predicate evaluation")
    void skipsSupersededRootsInPredicate() {
        final SourceMap map = SourceMap.create();
        final ResourceId resource = ResourceId.virtual("a");
        final SourceUnit old = map.addRoot(SourceText.of("a", "old"), resource);
        final SourceUnit current = map.addRoot(SourceText.of("a", "current"), resource);
        final List<SourceId> seen = new ArrayList<>();

        final int removed = map.sweep((final SourceUnit root) -> {
            seen.add(root.id());
            return true;
        });

        assertAll(
                () -> assertThat(removed).isOne(),
                () -> assertThat(seen).containsExactly(current.id()),
                () -> assertThat(map.findUnit(old.id())).isNull(),
                () -> assertThat(map.findUnit(current.id())).isSameAs(current),
                () -> assertThat(map.isSuperseded(current.id())).isFalse());
    }

    @Test
    @DisplayName("predicate failure propagates before any sweep mutation")
    void leavesMapUnchangedWhenPredicateThrows() {
        final SourceMap map = SourceMap.create();
        final ResourceId firstResource = ResourceId.virtual("a");
        final SourceUnit superseded = map.addRoot(SourceText.of("a", "old"), firstResource);
        final SourceUnit first = map.addRoot(SourceText.of("a", "current"), firstResource);
        final SourceUnit second = map.addRoot(SourceText.of("b", "b"));
        final List<SourceUnit> before = map.units();

        assertThatThrownBy(() -> map.sweep((final SourceUnit root) -> {
            if (root == second) {
                throw new RuntimeException("boom");
            }
            return true;
        })).isInstanceOf(RuntimeException.class).hasMessage("boom");

        assertAll(
                () -> assertThat(map.size()).isEqualTo(3),
                () -> assertThat(map.units()).containsExactlyElementsOf(before),
                () -> assertThat(map.findUnit(superseded.id())).isSameAs(superseded),
                () -> assertThat(map.findUnit(first.id())).isSameAs(first),
                () -> assertThat(map.findUnit(second.id())).isSameAs(second),
                () -> assertThat(map.isSuperseded(superseded.id())).isTrue(),
                () -> assertThat(map.isSuperseded(first.id())).isFalse(),
                () -> assertThat(map.sweep((final SourceUnit root) -> true)).isOne());
    }

    @Test
    @DisplayName("predicate reads work while additions and nested sweeps are rejected")
    void controlsPredicateReentrancy() {
        final SourceMap readable = SourceMap.create();
        final ResourceId resource = ResourceId.virtual("a");
        final SourceUnit root = readable.addRoot(SourceText.of("a", "a"), resource);

        assertThat(readable.sweep((final SourceUnit candidate) -> {
            assertThat(readable.findRoot(resource)).isSameAs(root);
            assertThat(readable.units()).containsExactly(root);
            return true;
        })).isZero();

        final SourceMap adding = SourceMap.create();
        adding.addRoot(SourceText.of("a", "a"));
        assertThatIllegalStateException()
                .isThrownBy(() -> adding.sweep((final SourceUnit ignored) -> {
                    adding.addRoot(SourceText.of("b", "b"));
                    return true;
                }))
                .withMessage("source map is being swept");
        assertThat(adding.units()).hasSize(1);

        final SourceMap nesting = SourceMap.create();
        nesting.addRoot(SourceText.of("a", "a"));
        assertThatIllegalStateException()
                .isThrownBy(() -> nesting.sweep((final SourceUnit ignored) -> {
                    nesting.sweep((final SourceUnit nested) -> true);
                    return true;
                }))
                .withMessage("source map is being swept");
    }

    @Test
    @DisplayName("superseded root removal cascades through include and synthetic references")
    void removesDerivedUnits() {
        final SourceMap map = SourceMap.create();
        final ResourceId resource = ResourceId.virtual("a");
        final SourceUnit old = map.addRoot(SourceText.of("a", "x=1\ny"), resource);
        final SourceUnit included = map.addIncluded(
                old.span(0, 3), SourceText.of("b", "b"), ResourceId.virtual("b"));
        final SourceUnit synthetic = map.addSynthetic(
                SourceText.of("generated", "z"), "generated", included.span());
        final SourceUnit current = map.addRoot(SourceText.of("a", "x=2\ny"), resource);

        final int removed = map.sweep((final SourceUnit root) -> true);
        final SourceUnit next = map.addRoot(SourceText.of("next", "n"));

        assertAll(
                () -> assertThat(removed).isEqualTo(3),
                () -> assertThat(map.findUnit(old.id())).isNull(),
                () -> assertThat(map.findUnit(included.id())).isNull(),
                () -> assertThat(map.findUnit(synthetic.id())).isNull(),
                () -> assertThat(map.units()).containsExactly(current, next),
                () -> assertThat(next.id()).isEqualTo(SourceId.of(4)));
    }

    @Test
    @DisplayName("expansions are removed when segment or resolved-at units disappear")
    void removesExpansionsWithRemovedReferences() {
        final SourceMap map = SourceMap.create();
        final SourceUnit callSite = map.addRoot(SourceText.of("call", "c"));
        final ResourceId resource = ResourceId.virtual("origin");
        final SourceUnit oldOrigin = map.addRoot(SourceText.of("origin", "o"), resource);
        final SourceUnit segmentExpansion = addExpansion(
                map, callSite.span(), oldOrigin.span(), null, "segment");
        final SourceUnit overrideExpansion = addExpansion(
                map, callSite.span(), callSite.span(), oldOrigin.span(), "override");
        final SourceUnit definitionExpansion = addExpansion(
                map, callSite.span(), callSite.span(), null, oldOrigin.span(), "definition");
        map.addRoot(SourceText.of("origin", "changed"), resource);

        final int removed = map.sweep((final SourceUnit root) -> true);

        assertAll(
                () -> assertThat(removed).isEqualTo(4),
                () -> assertThat(map.findUnit(oldOrigin.id())).isNull(),
                () -> assertThat(map.findUnit(segmentExpansion.id())).isNull(),
                () -> assertThat(map.findUnit(overrideExpansion.id())).isNull(),
                () -> assertThat(map.findUnit(definitionExpansion.id())).isNull());
    }

    @Test
    @DisplayName("fully removed chunks are released while current-version chunks remain")
    void releasesFullyRemovedChunks() {
        final SourceMap map = SourceMap.create();
        for (int index = 0; index < 2_048; index++) {
            map.addRoot(SourceText.of("r" + index, "old"), ResourceId.virtual("r" + index));
        }
        for (int index = 0; index < 2_048; index++) {
            map.addRoot(SourceText.of("r" + index, "new"), ResourceId.virtual("r" + index));
        }

        assertThat(map.retainedChunkCount()).isEqualTo(4);
        final int removed = map.sweep((final SourceUnit root) -> true);

        assertAll(
                () -> assertThat(removed).isEqualTo(2_048),
                () -> assertThat(map.retainedChunkCount()).isEqualTo(2),
                () -> assertThat(map.findUnit(SourceId.of(5))).isNull(),
                () -> assertThat(map.units()).hasSize(2_048),
                () -> assertThat(map.units().getFirst().id()).isEqualTo(SourceId.of(2_048)));
    }

    @Test
    @DisplayName("a partially allocated empty tail chunk remains available for the next id")
    void retainsPartialTailChunk() {
        final SourceMap map = SourceMap.create();
        map.addRoot(SourceText.of("a", "a"));
        map.addRoot(SourceText.of("b", "b"));

        assertThat(map.sweep((final SourceUnit root) -> false)).isEqualTo(2);
        final SourceUnit next = map.addRoot(SourceText.of("c", "c"));

        assertAll(
                () -> assertThat(map.retainedChunkCount()).isOne(),
                () -> assertThat(next.id()).isEqualTo(SourceId.of(2)),
                () -> assertThat(map.findUnit(SourceId.of(2))).isSameAs(next));
    }

    @Test
    @DisplayName("ten thousand edit revisions keep only current chunks and preserve monotone ids")
    void boundsLongSessionStorage() {
        final SourceMap map = SourceMap.create();
        final ResourceId rootResource = ResourceId.virtual("root");
        for (int revision = 0; revision < 10_000; revision++) {
            final SourceUnit root = map.addRoot(
                    SourceText.of("root", "revision-" + revision), rootResource);
            for (int include = 0; include < 100; include++) {
                map.addIncluded(
                        root.span(0, 0),
                        SourceText.of("i" + include, "x"),
                        ResourceId.virtual("i" + include));
            }
            final int removed = map.sweep((final SourceUnit current) -> true);
            assertThat(removed).isEqualTo(revision == 0 ? 0 : 101);
            assertThat(map.retainedChunkCount()).isLessThanOrEqualTo(2);
        }

        assertAll(
                () -> assertThat(map.size()).isEqualTo(1_010_000),
                () -> assertThat(map.units()).hasSize(101));
    }

    @Test
    @Tag("long-running")
    @DisplayName("full million-revision lineage requires the explicit long-running property")
    void supportsFullDesignSessionWhenOptedIn() {
        assumeTrue(Boolean.getBoolean("aether.test.longRunning"),
                "requires -Daether.test.longRunning=true");
        final SourceMap map = SourceMap.create(
                SourceLimits.defaults().withMaxAllocatedIds(Integer.MAX_VALUE));
        final ResourceId resource = ResourceId.virtual("root");
        for (int revision = 0; revision < 1_000_000; revision++) {
            final SourceUnit root = map.addRoot(
                    SourceText.of("root", "revision-" + revision), resource);
            for (int include = 0; include < 1_000; include++) {
                map.addIncluded(
                        root.span(0, 0), SourceText.of("i" + include, "x"),
                        ResourceId.virtual("i" + include));
            }
            map.sweep((final SourceUnit current) -> true);
        }
        assertThat(map.units()).hasSize(1_001);
    }

    @Test
    @DisplayName("the documented sweep removes one superseded and one rejected root")
    void supportsDocumentedSweep() {
        final SourceMap sources = SourceMap.create();
        final ResourceId a = ResourceId.parse("file:///p/a.cfg");
        final ResourceId b = ResourceId.parse("file:///p/b.cfg");
        sources.addRoot(SourceText.of("a.cfg", "one"), a);
        sources.addRoot(SourceText.of("b.cfg", "two"), b);
        sources.addRoot(SourceText.of("a.cfg", "changed"), a);

        assertThat(sources.sweep((final SourceUnit root) -> !root.name().equals("b.cfg"))).isEqualTo(2);
    }

    /**
     * Adds one expansion whose copied segment and optional override can reference independent units.
     *
     * @param map the lineage receiving the unit
     * @param callSite the live invocation span
     * @param spelling the equal-length segment origin
     * @param resolvedAt the optional hygiene override
     * @param name the expansion name
     * @return the expanded unit
     */
    @NotNull
    private static SourceUnit addExpansion(@NotNull final SourceMap map, @NotNull final Span callSite,
                                           @NotNull final Span spelling, @Nullable final Span resolvedAt,
                                           @NotNull final String name) {
        return addExpansion(map, callSite, spelling, resolvedAt, null, name);
    }

    /**
     * Adds one expansion whose definition, copied segment and optional override can reference independent units.
     *
     * @param map the lineage receiving the unit
     * @param callSite the live invocation span
     * @param spelling the equal-length segment origin
     * @param resolvedAt the optional hygiene override
     * @param definitionSite the optional macro definition span
     * @param name the expansion name
     * @return the expanded unit
     */
    @NotNull
    private static SourceUnit addExpansion(@NotNull final SourceMap map, @NotNull final Span callSite,
                                           @NotNull final Span spelling, @Nullable final Span resolvedAt,
                                           @Nullable final Span definitionSite, @NotNull final String name) {
        final int[] overrideSegments = resolvedAt == null ? new int[0] : new int[]{0};
        final Span[] overrides = resolvedAt == null ? new Span[0] : new Span[]{resolvedAt};
        final SegmentMap segments = SegmentMap.of(
                new int[]{spelling.length()}, new byte[]{1}, new int[]{spelling.unit().index()},
                new int[]{spelling.start()}, new int[]{spelling.length()}, overrideSegments, overrides, null);
        final SourceOrigin.Expanded origin = new SourceOrigin.Expanded(
                callSite, definitionSite, name, ExpansionKind.OTHER, HygieneMode.NONE,
                ExpansionLayout.TEXT, ProvenanceDetail.FULL, segments);
        return map.addExpanded(origin, SourceText.of(name, "x".repeat(spelling.length())));
    }
}

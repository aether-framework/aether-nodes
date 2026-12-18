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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Differentially checks random source maps against a list-based hygiene model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneTablePropertyTest {

    /**
     * Stable seed spelling the test's domain in hexadecimal.
     */
    private static final long SEED = 0x5EED_4879_6769_656EL;

    /**
     * Number of deterministic generated maps.
     */
    private static final int CASES = 10_000;

    @Test
    @Timeout(60)
    @DisplayName("random maps match the list model and preserve canonical normalizations in every query order")
    void randomMapsMatchReferenceModel() {
        final SplittableRandom random = new SplittableRandom(SEED);
        for (int testCase = 0; testCase < CASES; testCase++) {
            verifyCase(random, testCase);
        }
    }

    /**
     * Builds and verifies one generated map.
     *
     * @param random the deterministic random stream
     * @param testCase the case index used to keep expansion names distinct
     */
    private static void verifyCase(@NotNull final SplittableRandom random, final int testCase) {
        final List<SourceUnit> units = generate(random, testCase);
        final SourceMap sources = units.getFirst().map();
        final ReferenceHygiene reference = new ReferenceHygiene(sources);
        final HygieneTable table = HygieneTable.create(sources);
        final ArrayList<Location> locations = new ArrayList<>();
        final Map<List<HygieneTable.Mark>, Integer> contextByMarks = new HashMap<>();
        final Map<Integer, List<HygieneTable.Mark>> marksByContext = new HashMap<>();

        for (final SourceUnit unit : units) {
            for (int offset = 0; offset <= unit.length(); offset++) {
                final List<HygieneTable.Mark> expected = reference.contextOf(unit, offset);
                final int context = table.contextOf(unit.id(), offset);
                assertThat(table.marks(context))
                        .as("case %s unit %s offset %s", testCase, unit.id(), offset)
                        .isEqualTo(expected);
                final Integer existingContext = contextByMarks.putIfAbsent(expected, context);
                if (existingContext != null) {
                    assertThat(context).isEqualTo(existingContext);
                }
                final List<HygieneTable.Mark> existingMarks = marksByContext.putIfAbsent(context, expected);
                if (existingMarks != null) {
                    assertThat(expected).isEqualTo(existingMarks);
                }
                locations.add(new Location(unit, offset, expected));
            }
        }

        verifyRows(table);

        final HygieneTable reverse = HygieneTable.create(sources);
        for (int index = locations.size() - 1; index >= 0; index--) {
            final Location location = locations.get(index);
            assertThat(reverse.marks(reverse.contextOf(location.unit().id(), location.offset())))
                    .as("reverse case %s unit %s offset %s", testCase, location.unit().id(), location.offset())
                    .isEqualTo(location.expected());
        }
    }

    /**
     * Checks every allocated row's parent and cached normalization invariants.
     *
     * @param table the fully queried table
     */
    private static void verifyRows(@NotNull final HygieneTable table) {
        final int size = table.size();
        for (int context = 0; context < size; context++) {
            final int opaque = table.normalizeToOpaque(context);
            final int semiOpaque = table.normalizeToSemiOpaque(context);
            assertThat(table.normalizeToOpaque(opaque)).isEqualTo(opaque);
            assertThat(table.normalizeToSemiOpaque(semiOpaque)).isEqualTo(semiOpaque);
            assertThat(table.normalizeToOpaque(semiOpaque)).isEqualTo(opaque);
            assertThat(table.marks(opaque)).isEqualTo(ReferenceHygiene.normalizeOpaque(table.marks(context)));
            assertThat(table.marks(semiOpaque))
                    .isEqualTo(ReferenceHygiene.normalizeSemiOpaque(table.marks(context)));
            if (context != SyntaxContext.ROOT) {
                final List<HygieneTable.Mark> marks = table.marks(context);
                final ArrayList<HygieneTable.Mark> expected = new ArrayList<>(table.marks(table.parent(context)));
                expected.add(marks.getLast());
                assertThat(marks).isEqualTo(expected);
            }
        }
    }

    /**
     * Generates one bounded map with copied, synthesized, anchored, and overridden segments.
     *
     * @param random the deterministic random stream
     * @param testCase the case index
     * @return live units in allocation order
     */
    @NotNull
    private static List<SourceUnit> generate(@NotNull final SplittableRandom random, final int testCase) {
        final SourceMap sources = SourceMap.create();
        final ArrayList<SourceUnit> units = new ArrayList<>();
        units.add(sources.addRoot(SourceText.of("case-" + testCase, "abcdefghijklmnop")));
        units.add(sources.addSynthetic(SourceText.of("<body>", "qrstuvwx"), "body", null));
        final int expansionCount = random.nextInt(1, 11);
        final HygieneMode[] modes = HygieneMode.values();
        for (int expansionIndex = 0; expansionIndex < expansionCount; expansionIndex++) {
            final SourceUnit callUnit = units.get(random.nextInt(units.size()));
            final int callStart = random.nextInt(callUnit.length() + 1);
            final int callEnd = Math.min(callUnit.length(), callStart + 1);
            final ExpansionBuilder builder = sources.beginExpansion(
                            callUnit.span(callStart, callEnd),
                            "random-" + testCase + '-' + expansionIndex,
                            ExpansionKind.FUNCTION_MACRO)
                    .hygiene(modes[random.nextInt(modes.length)]);
            final int segmentCount = random.nextInt(1, 6);
            for (int segment = 0; segment < segmentCount; segment++) {
                final int choice = random.nextInt(4);
                if (choice < 2) {
                    final SourceUnit origin = units.get(random.nextInt(units.size()));
                    final Span copied = nonEmptyRange(random, origin);
                    final SegmentRole role = choice == 0 ? SegmentRole.DEFINITION : SegmentRole.ARGUMENT;
                    if (random.nextInt(8) == 0) {
                        final SourceUnit overrideUnit = units.get(random.nextInt(units.size()));
                        builder.appendCopied(copied, role, nonEmptyRange(random, overrideUnit));
                    } else {
                        builder.appendCopied(copied, role);
                    }
                } else {
                    final String text = choice == 2 ? "s" : "tt";
                    if (random.nextBoolean()) {
                        final SourceUnit anchorUnit = units.get(random.nextInt(units.size()));
                        final int anchor = random.nextInt(anchorUnit.length() + 1);
                        builder.appendSynthesized(text, anchorUnit.span(anchor, anchor));
                    } else {
                        builder.appendSynthesized(text);
                    }
                }
            }
            units.add(builder.finish());
        }
        return List.copyOf(units);
    }

    /**
     * Selects a one-to-three-character range from a non-empty generated unit.
     *
     * @param random the deterministic random stream
     * @param unit the source unit
     * @return a valid non-empty span
     */
    @NotNull
    private static Span nonEmptyRange(@NotNull final SplittableRandom random, @NotNull final SourceUnit unit) {
        final int start = random.nextInt(unit.length());
        final int length = Math.min(unit.length() - start, random.nextInt(1, 4));
        return unit.span(start, start + length);
    }

    /**
     * Retains a location and its independent expected mark list for reverse-order queries.
     *
     * @param unit the queried unit
     * @param offset the queried offset
     * @param expected the list-model marks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Location(@NotNull SourceUnit unit,
            int offset,
            @NotNull List<HygieneTable.Mark> expected) {
    }
}

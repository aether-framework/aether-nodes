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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded syntax-context derivation and replays named structural seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneTableFuzzTest {

    /**
     * Directory containing named hygiene-map seeds.
     */
    @NotNull
    private static final Path SEED_DIRECTORY = Path.of(
            "src/test/resources/de/splatgames/aether/nodes/preprocess/hygiene/"
                    + "HygieneTableFuzzTestInputs/derivesBounded");

    @FuzzTest
    @DisplayName("arbitrary bounded source maps derive contexts without violating row invariants")
    void derivesBounded(@NotNull final FuzzedDataProvider data) {
        verify(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("named nested transplant override and empty-expansion seeds replay")
    void replaysNamedSeeds() throws IOException {
        for (final String name : List.of("nested-macro", "transplant", "resolved-at", "empty-expansion")) {
            final byte[] bytes = Files.readAllBytes(SEED_DIRECTORY.resolve(name));
            assertThat(bytes).as(name).isNotEmpty();
            verify(bytes);
        }
    }

    /**
     * Builds a bounded valid map and verifies every allocated row.
     *
     * @param bytes arbitrary generator decisions
     */
    private static void verify(@NotNull final byte @NotNull [] bytes) {
        final ByteCursor cursor = new ByteCursor(bytes);
        final SourceMap sources = SourceMap.create();
        final ArrayList<SourceUnit> units = new ArrayList<>();
        units.add(sources.addRoot(SourceText.of("fuzz.c", "abcdefghijklmnop")));
        units.add(sources.addSynthetic(SourceText.of("<body>", "qrstuvwx"), "body", null));
        final HygieneMode[] modes = HygieneMode.values();
        final int expansions = cursor.next(17);
        for (int expansion = 0; expansion < expansions; expansion++) {
            final SourceUnit callUnit = units.get(cursor.next(units.size()));
            final int callOffset = cursor.next(callUnit.length() + 1);
            final ExpansionBuilder builder = sources.beginExpansion(
                            callUnit.span(callOffset, callOffset),
                            "fuzz-" + expansion,
                            ExpansionKind.FUNCTION_MACRO)
                    .hygiene(modes[cursor.next(modes.length)]);
            final int segments = cursor.next(6);
            for (int segment = 0; segment < segments; segment++) {
                final int choice = cursor.next(4);
                if (choice < 2) {
                    final SourceUnit origin = nonEmptyUnit(units, cursor);
                    final int start = cursor.next(origin.length());
                    final int end = Math.min(origin.length(), start + 1 + cursor.next(3));
                    final SegmentRole role = choice == 0 ? SegmentRole.DEFINITION : SegmentRole.ARGUMENT;
                    if (cursor.next(8) == 0) {
                        final SourceUnit override = nonEmptyUnit(units, cursor);
                        final int overrideStart = cursor.next(override.length());
                        builder.appendCopied(
                                origin.span(start, end),
                                role,
                                override.span(overrideStart, overrideStart + 1));
                    } else {
                        builder.appendCopied(origin.span(start, end), role);
                    }
                } else if (cursor.next(2) == 0) {
                    builder.appendSynthesized(choice == 2 ? "s" : "tt");
                } else {
                    final SourceUnit anchorUnit = units.get(cursor.next(units.size()));
                    final int anchor = cursor.next(anchorUnit.length() + 1);
                    builder.appendSynthesized(choice == 2 ? "s" : "tt", anchorUnit.span(anchor, anchor));
                }
            }
            units.add(builder.finish());
        }

        final HygieneTable table = HygieneTable.create(sources);
        for (final SourceUnit unit : units) {
            for (int offset = 0; offset <= unit.length(); offset++) {
                table.contextOf(unit.id(), offset);
            }
        }
        verifyRows(table);
    }

    /**
     * Selects a generated unit with at least one character.
     *
     * @param units all earlier units
     * @param cursor the decision cursor
     * @return a non-empty unit, falling back to the root
     */
    @NotNull
    private static SourceUnit nonEmptyUnit(@NotNull final List<SourceUnit> units,
            @NotNull final ByteCursor cursor) {
        final SourceUnit selected = units.get(cursor.next(units.size()));
        return selected.length() == 0 ? units.getFirst() : selected;
    }

    /**
     * Checks parent and normalization invariants for every context row.
     *
     * @param table the fully derived table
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
                final ArrayList<HygieneTable.Mark> expected = new ArrayList<>(table.marks(table.parent(context)));
                expected.add(table.marks(context).getLast());
                assertThat(table.marks(context)).isEqualTo(expected);
            }
        }
    }

    /**
     * Converts arbitrary bytes into bounded non-negative choices without rejection loops.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteCursor {

        /**
         * Input bytes retained for deterministic reads.
         */
        private final byte @NotNull [] bytes;

        /**
         * Next unread byte index.
         */
        private int index;

        /**
         * Creates a cursor over one fuzz input.
         *
         * @param bytes arbitrary bytes
         */
        private ByteCursor(@NotNull final byte @NotNull [] bytes) {
            this.bytes = bytes;
        }

        /**
         * Returns the next choice or zero after input exhaustion.
         *
         * @param bound positive exclusive bound
         * @return a value in {@code [0, bound)}
         */
        private int next(final int bound) {
            if (this.index >= this.bytes.length) {
                return 0;
            }
            return (this.bytes[this.index++] & 0xff) % bound;
        }
    }
}

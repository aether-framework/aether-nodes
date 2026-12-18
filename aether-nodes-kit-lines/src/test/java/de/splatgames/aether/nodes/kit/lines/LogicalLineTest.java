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

package de.splatgames.aether.nodes.kit.lines;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies logical-line values, source mapping, equality, hashing and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LogicalLineTest {

    @Test
    @DisplayName("single and multi-piece lines expose their source and physical metadata")
    void exposesAccessors() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a\\\nb\nlast"));
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, Continuation.backslash(), LineLimits.defaults(), Diagnostics.create());
        final LogicalLine joined = Objects.requireNonNull(reader.next(), "joined");
        final LogicalLine single = Objects.requireNonNull(reader.next(), "single");

        assertAll(
                () -> assertThat(joined.unit()).isSameAs(unit),
                () -> assertThat(joined.index()).isZero(),
                () -> assertThat(joined.firstPhysicalLine()).isZero(),
                () -> assertThat(joined.lastPhysicalLine()).isEqualTo(1),
                () -> assertThat(joined.skippedLineCount()).isZero(),
                () -> assertThat(joined.length()).isEqualTo(2),
                () -> assertThat(joined.text()).isEqualTo("ab"),
                () -> assertThat(joined.isSinglePiece()).isFalse(),
                () -> assertThat(joined.pieceCount()).isEqualTo(2),
                () -> assertThat(joined.piece(0)).isEqualTo(TextRange.of(0, 1)),
                () -> assertThat(joined.piece(1)).isEqualTo(TextRange.of(3, 4)),
                () -> assertThat(joined.sourceStart()).isZero(),
                () -> assertThat(joined.sourceEnd()).isEqualTo(4),
                () -> assertThat(joined.consumedEnd()).isEqualTo(5),
                () -> assertThat(joined.offsets().segmentCount()).isEqualTo(3),
                () -> assertThat(single.index()).isEqualTo(1),
                () -> assertThat(single.isSinglePiece()).isTrue(),
                () -> assertThat(single.pieceCount()).isEqualTo(1),
                () -> assertThat(single.text()).isEqualTo("last"));
    }

    @Test
    @DisplayName("piece lookup and logical spans reject offsets outside the logical text")
    void rejectsInvalidIndexesAndRanges() {
        final LogicalLine line = firstLine("a\\\nb", Continuation.backslash());

        assertAll(
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.piece(-1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.piece(line.pieceCount())),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.toSourceSpan(-1, 0)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.toSourceSpan(2, 1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> line.toSourceSpan(0, 3)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> line.toSourceSpan((TextRange) null))
                        .withMessage("logicalRange"));
    }

    @Test
    @DisplayName("packed logical ranges map exactly like their integer boundaries")
    void mapsPackedRange() {
        final LogicalLine line = firstLine("a\\\nb", Continuation.backslash());

        assertThat(line.toSourceSpan(TextRange.of(0, 2))).isEqualTo(line.toSourceSpan(0, 2));
    }

    @Test
    @DisplayName("logical text is cached as the same immutable String instance")
    void cachesTextInstance() {
        final LogicalLine line = firstLine("a\\\nb", Continuation.backslash());
        final String first = line.text();
        final String second = line.text();

        assertThat(second).isSameAs(first);
    }

    @Test
    @DisplayName("two reads of one unit compare equal while source identity remains significant")
    void comparesBySourceIdentityAndResultState() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a\\\nb"));
        final LogicalLine first = firstLine(unit, Continuation.backslash());
        final LogicalLine second = firstLine(unit, Continuation.backslash());
        final LogicalLine otherUnit = firstLine(
                SourceUnit.standalone(SourceText.of("app.conf", "a\\\nb")), Continuation.backslash());

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(second).isEqualTo(first),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).isNotEqualTo(otherUnit),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("ab"));
    }

    @Test
    @DisplayName("joiner content and skipped count participate in equality")
    void distinguishesJoinerAndSkippedCount() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.conf", "a\nb"));
        final LogicalLine bar = firstLine(unit, new JoiningContinuation("|"));
        final LogicalLine colon = firstLine(unit, new JoiningContinuation(":"));
        final LogicalLine withSkip = new LogicalLine(
                bar.unit(),
                unit.text().asString(),
                bar.index(),
                bar.firstPhysicalLine(),
                bar.lastPhysicalLine(),
                1,
                bar.consumedEnd(),
                bar.offsets(),
                "|");

        assertAll(
                () -> assertThat(bar.offsets()).isEqualTo(colon.offsets()),
                () -> assertThat(bar).isNotEqualTo(colon),
                () -> assertThat(bar).isNotEqualTo(withSkip));
    }

    @Test
    @DisplayName("hashing is deterministic and distributes identical text across source units")
    void hashesDeterministicallyAndApartAcrossUnits() {
        final LogicalLine literal = firstLine("a", Continuation.none());
        final SourceMap sources = SourceMap.create();
        final Set<Integer> hashes = new HashSet<>();
        for (int index = 0; index < 2_000; index++) {
            final SourceUnit unit = sources.addRoot(SourceText.of("unit-" + index, "a"));
            hashes.add(firstLine(unit, Continuation.none()).hashCode());
        }

        assertAll(
                () -> assertThat(literal.hashCode()).isEqualTo(-1_114_307_884),
                () -> assertThat(hashes).hasSize(2_000));
    }

    @Test
    @DisplayName("bounded summaries show line ranges, escaped joiners and surrogate-safe truncation")
    void rendersBoundedSummaries() {
        final LogicalLine single = firstLine("a", Continuation.none());
        final LogicalLine joined = firstLine("a\\\nb\\\nc", Continuation.backslash());
        final LogicalLine escapedJoiner = firstLine("a\n  b", Continuation.indentation());
        final String pairAtBoundary = "a".repeat(59) + "😀" + "z";
        final LogicalLine surrogate = firstLine(pairAtBoundary, Continuation.none());
        final LogicalLine large = firstLine("x".repeat(1_000_000), Continuation.none());
        final String largeSummary = large.toString();

        assertAll(
                () -> assertThat(single.toString()).isEqualTo("LogicalLine[1 line 1..1 \"a\"]"),
                () -> assertThat(joined.toString()).isEqualTo("LogicalLine[3 lines 1..3 \"abc\"]"),
                () -> assertThat(escapedJoiner.toString())
                        .isEqualTo("LogicalLine[2 lines 1..2 \"a\\nb\"]"),
                () -> assertThat(surrogate.toString())
                        .isEqualTo("LogicalLine[1 line 1..1 \"" + "a".repeat(59) + "...\"]"),
                () -> assertThat(largeSummary).startsWith("LogicalLine[1 line 1..1 \"")
                        .endsWith("...\"]")
                        .hasSizeLessThanOrEqualTo(100),
                () -> assertThat(large.text()).hasSize(1_000_000));
    }

    /**
     * Returns the first line read from a standalone source.
     */
    @NotNull
    private static LogicalLine firstLine(@NotNull final String text, @NotNull final Continuation continuation) {
        return firstLine(SourceUnit.standalone(SourceText.of("app.conf", text)), continuation);
    }

    /**
     * Returns the first line read from a supplied source unit.
     */
    @NotNull
    private static LogicalLine firstLine(@NotNull final SourceUnit unit,
            @NotNull final Continuation continuation
    ) {
        final LogicalLineReader reader = LogicalLineReader.open(
                unit, continuation, LineLimits.defaults(), Diagnostics.create());
        return Objects.requireNonNull(reader.next(), "first logical line");
    }

    /**
     * Joins every following line with one configured one-unit joiner.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class JoiningContinuation implements Continuation {

        /**
         * Visible one-unit joiner.
         */
        @NotNull
        private final String joiner;

        /**
         * Creates the strategy.
         *
         * @param joiner the visible joiner
         */
        private JoiningContinuation(@NotNull final String joiner) {
            this.joiner = Objects.requireNonNull(joiner, "joiner");
        }

        /**
         * Reports no marker.
         *
         * @param line the physical line
         * @return {@link #NO_MARKER}
         */
        @Override
        public int markerStart(@NotNull final PhysicalLine line) {
            Objects.requireNonNull(line, "line");
            return NO_MARKER;
        }

        /**
         * Joins each following line.
         *
         * @param state the logical state
         * @param next the next physical line
         * @return {@link Verdict#JOIN}
         */
        @NotNull
        @Override
        public Verdict follow(@NotNull final ContinuationState state, @NotNull final PhysicalLine next) {
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(next, "next");
            return Verdict.JOIN;
        }

        /**
         * Returns the configured joiner.
         *
         * @return the one-unit joiner
         */
        @NotNull
        @Override
        public String joiner() {
            return this.joiner;
        }
    }
}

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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kit.lines.Continuation;
import de.splatgames.aether.nodes.kit.lines.LineLimits;
import de.splatgames.aether.nodes.kit.lines.LogicalLine;
import de.splatgames.aether.nodes.kit.lines.LogicalLineReader;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies logical text slicing, physical span mapping, shape queries and hash distribution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassifiedLineTest {

    @Test
    @DisplayName("text and span map a two-piece logical range back to physical source")
    void mapsLogicalRanges() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "a\\\nb"));
        final LogicalLine line = LogicalLineReader.open(
                unit,
                Continuation.backslash(),
                LineLimits.defaults(),
                Diagnostics.create()).next();
        final ClassifiedLine classified = new ClassifiedLine(line, new LineShape.Blank());

        assertAll(
                () -> assertThat(classified.text(TextRange.of(0, 2))).isEqualTo("ab"),
                () -> assertThat(classified.text(TextRange.of(0, 1))).isEqualTo("a"),
                () -> assertThat(classified.span(TextRange.of(0, 2)))
                        .isEqualTo(Span.of(unit.id(), 0, 4)),
                () -> assertThat(classified.span(TextRange.of(0, 1)))
                        .isEqualTo(Span.of(unit.id(), 0, 1)));
    }

    @Test
    @DisplayName("text and span reject null and out-of-range logical ranges")
    void rejectsInvalidRanges() {
        final LogicalLine line = LogicalLineReader.open(
                SourceUnit.standalone(SourceText.of("x.conf", "a")),
                Continuation.none(),
                LineLimits.defaults(),
                Diagnostics.create()).next();
        final ClassifiedLine classified = new ClassifiedLine(line, new LineShape.Blank());

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> classified.text(null))
                        .withMessage("logicalRange"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> classified.span(null))
                        .withMessage("logicalRange"),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> classified.text(TextRange.of(0, 2))),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> classified.span(TextRange.of(0, 2))));
    }

    @Test
    @DisplayName("constructor and shape queries expose the exact paired shape")
    void validatesAndQueriesShape() {
        final LogicalLine line = LogicalLineReader.open(
                SourceUnit.standalone(SourceText.of("x.conf", "k=v")),
                Continuation.none(),
                LineLimits.defaults(),
                Diagnostics.create()).next();
        final ClassifiedLine entry = new ClassifiedLine(line, new LineShape.Entry(
                TextRange.of(0, 1), TextRange.of(1, 2), TextRange.of(2, 3), null));
        final ClassifiedLine section = new ClassifiedLine(line, new LineShape.Section(
                TextRange.of(0, 3), TextRange.of(1, 2), null, true, null));
        final ClassifiedLine blank = new ClassifiedLine(line, new LineShape.Blank());

        assertAll(
                () -> assertThat(entry.isEntry()).isTrue(),
                () -> assertThat(entry.isSection()).isFalse(),
                () -> assertThat(section.isSection()).isTrue(),
                () -> assertThat(section.isEntry()).isFalse(),
                () -> assertThat(blank.isEntry()).isFalse(),
                () -> assertThat(blank.isSection()).isFalse(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ClassifiedLine(null, new LineShape.Blank()))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new ClassifiedLine(line, null))
                        .withMessage("shape"));
    }

    @Test
    @DisplayName("ten thousand blank lines from one source unit retain distinct hashes")
    void distributesHashesAcrossBlankLines() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("x.conf", "\n".repeat(10_000)));
        final LogicalLineReader reader = LogicalLineReader.open(
                unit,
                Continuation.none(),
                LineLimits.defaults(),
                Diagnostics.create());
        final Set<Integer> hashes = new HashSet<>();
        while (true) {
            final LogicalLine line = reader.next();
            if (line == null) {
                break;
            }
            hashes.add(new ClassifiedLine(line, new LineShape.Blank()).hashCode());
        }

        assertThat(hashes).hasSize(10_000);
    }
}

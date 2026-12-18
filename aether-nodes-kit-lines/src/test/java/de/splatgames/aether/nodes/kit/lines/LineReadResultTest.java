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
import de.splatgames.aether.nodes.kit.lines.shape.ClassifiedLine;
import de.splatgames.aether.nodes.kit.lines.shape.LineShape;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cancellable read-result copying, identity and bounded summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineReadResultTest {

    @Test
    @DisplayName("factory copies completed lines and exposes an unmodifiable list")
    void copiesLines() {
        final LogicalLine line = LogicalLineReader.open(
                SourceUnit.standalone(SourceText.of("x.conf", "a")),
                Continuation.none(),
                LineLimits.defaults(),
                Diagnostics.create()).next();
        final ClassifiedLine classified = new ClassifiedLine(line, new LineShape.Blank());
        final List<ClassifiedLine> source = new ArrayList<>();
        source.add(classified);
        final LineReadResult result = LineReadResult.of(source, true);
        source.clear();

        assertAll(
                () -> assertThat(result.lines()).containsExactly(classified),
                () -> assertThat(result.isComplete()).isTrue(),
                () -> assertThatThrownBy(() -> result.lines().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(result.toString()).isEqualTo("LineReadResult[lines=1, complete=true]"));
    }

    @Test
    @DisplayName("results retain identity equality and incomplete state")
    void retainsIdentityAndCompletion() {
        final LineReadResult first = LineReadResult.of(List.of(), false);
        final LineReadResult second = LineReadResult.of(List.of(), false);

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(first.isComplete()).isFalse(),
                () -> assertThat(first.toString()).isEqualTo("LineReadResult[lines=0, complete=false]"));
    }

    @Test
    @DisplayName("factory rejects null lists and elements")
    void rejectsNullLines() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineReadResult.of(null, true))
                        .withMessage("lines"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LineReadResult.of(java.util.Arrays.asList((ClassifiedLine) null), true)));
    }
}

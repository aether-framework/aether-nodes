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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.source.Span;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies directive-occurrence containment and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DirectiveOccurrenceTest {

    @Test
    @DisplayName("a name may be empty when its span remains inside the directive line")
    void allowsEmptyName() {
        final DirectiveOccurrence occurrence = new DirectiveOccurrence("", Span.of(0, 1, 4), Span.of(0, 2, 2), false);

        assertAll(
                () -> assertThat(occurrence.name()).isEmpty(),
                () -> assertThat(occurrence.executed()).isFalse());
    }

    @Test
    @DisplayName("name spans from another unit or outside the line are rejected")
    void rejectsNameOutsideLine() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DirectiveOccurrence("x", Span.of(0, 1, 4), Span.of(1, 2, 3), true))
                        .withMessage("nameSpan #1:2..3 is not inside line #0:1..4"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new DirectiveOccurrence("x", Span.of(0, 1, 4), Span.of(0, 3, 5), true))
                        .withMessage("nameSpan #0:3..5 is not inside line #0:1..4"));
    }

    @Test
    @DisplayName("all reference components reject null by component name")
    void rejectsNullComponents() {
        final Span line = Span.of(0, 1, 4);
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOccurrence(null, line, line, true))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOccurrence("x", null, line, true))
                        .withMessage("line"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new DirectiveOccurrence("x", line, null, true))
                        .withMessage("nameSpan"));
    }

    @Test
    @DisplayName("equal names on different lines hash apart")
    void hashesDifferentLinesApart() {
        final DirectiveOccurrence first = new DirectiveOccurrence("x", Span.of(0, 0, 2), Span.of(0, 1, 2), true);
        final DirectiveOccurrence second = new DirectiveOccurrence("x", Span.of(0, 2, 4), Span.of(0, 3, 4), true);

        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }
}

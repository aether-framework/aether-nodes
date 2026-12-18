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

package de.splatgames.aether.nodes.source.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-column validation and record value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineColumnTest {

    @Test
    @DisplayName("zero and maximum line-column values are accepted")
    void acceptsNonNegativeValues() {
        assertAll(
                () -> assertThat(new LineColumn(0, 0)).isEqualTo(new LineColumn(0, 0)),
                () -> assertThat(new LineColumn(Integer.MAX_VALUE, Integer.MAX_VALUE))
                        .isEqualTo(new LineColumn(Integer.MAX_VALUE, Integer.MAX_VALUE)));
    }

    @Test
    @DisplayName("a negative line is rejected before the column is inspected")
    void rejectsNegativeLine() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LineColumn(-1, -2))
                .withMessage("line must not be negative: -1");
    }

    @Test
    @DisplayName("a negative column is rejected with its value")
    void rejectsNegativeColumn() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LineColumn(0, -2))
                .withMessage("column must not be negative: -2");
    }

    @Test
    @DisplayName("record equality, hash code and text expose both components")
    void hasRecordValueSemantics() {
        final LineColumn position = new LineColumn(1, 2);

        assertAll(
                () -> assertThat(position).isEqualTo(new LineColumn(1, 2)),
                () -> assertThat(position.hashCode()).isEqualTo(new LineColumn(1, 2).hashCode()),
                () -> assertThat(position).isNotEqualTo(new LineColumn(1, 3)),
                () -> assertThat(position.toString()).isEqualTo("LineColumn[line=1, column=2]"));
    }
}

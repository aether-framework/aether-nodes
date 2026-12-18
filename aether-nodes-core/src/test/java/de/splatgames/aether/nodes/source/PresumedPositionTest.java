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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies presumed-position one-based validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PresumedPositionTest {

    @Test
    @DisplayName("positive one-based components have structural equality")
    void retainsComponentsAndEquality() {
        final PresumedPosition position = new PresumedPosition("virtual.cfg", 102, 9);

        assertAll(
                () -> assertThat(position).isEqualTo(new PresumedPosition("virtual.cfg", 102, 9)),
                () -> assertThat(position.hashCode())
                        .isEqualTo(new PresumedPosition("virtual.cfg", 102, 9).hashCode()),
                () -> assertThat(position.toString())
                        .isEqualTo("PresumedPosition[name=virtual.cfg, line=102, column=9]"));
    }

    @Test
    @DisplayName("null names and non-positive one-based coordinates are rejected")
    void rejectsInvalidComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new PresumedPosition(null, 1, 1))
                        .withMessage("name"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PresumedPosition("name", 0, 1))
                        .withMessage("line must be positive: 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new PresumedPosition("name", 1, 0))
                        .withMessage("column must be positive: 0"));
    }
}

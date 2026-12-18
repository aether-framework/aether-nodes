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

package de.splatgames.aether.nodes.testkit.fixture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies cursor position validation and record semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FixturePositionTest {

    @Test
    @DisplayName("positions compare by path and UTF-16 offset")
    void hasRecordSemantics() {
        final FixturePosition position = new FixturePosition("/main", 3);

        assertAll(
                () -> assertThat(position).isEqualTo(new FixturePosition("/main", 3)),
                () -> assertThat(position.hashCode()).isEqualTo(new FixturePosition("/main", 3).hashCode()),
                () -> assertThat(position.toString()).isEqualTo("FixturePosition[path=/main, offset=3]"));
    }

    @Test
    @DisplayName("positions reject a null path and negative offset")
    void validatesComponents() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new FixturePosition(null, 0))
                        .withMessage("path"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> new FixturePosition("/main", -1))
                        .withMessageContaining("-1"));
    }
}

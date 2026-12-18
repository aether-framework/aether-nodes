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
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-remap validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineRemapTest {

    @Test
    @DisplayName("a null presented name is retained as the keep-name sentinel")
    void retainsNullableNameAndEquality() {
        final LineRemap remap = new LineRemap(4, 100, null);

        assertAll(
                () -> assertThat(remap).isEqualTo(new LineRemap(4, 100, null)),
                () -> assertThat(remap.hashCode()).isEqualTo(new LineRemap(4, 100, null).hashCode()),
                () -> assertThat(remap.presentedName()).isNull());
    }

    @Test
    @DisplayName("negative offsets and non-positive presented lines are rejected")
    void rejectsInvalidCoordinates() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LineRemap(-1, 1, null))
                        .withMessage("offset must not be negative: -1"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LineRemap(0, 0, null))
                        .withMessage("presentedLine must be positive: 0"));
    }
}

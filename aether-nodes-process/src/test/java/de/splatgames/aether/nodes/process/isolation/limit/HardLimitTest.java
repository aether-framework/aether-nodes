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

package de.splatgames.aether.nodes.process.isolation.limit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies hard-limit declaration order and labels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HardLimitTest {

    @Test
    @DisplayName("hard limits keep their public order and stable diagnostic labels")
    void keepsOrderAndLabels() {
        assertThat(HardLimit.values()).containsExactly(
                HardLimit.WALL_TIME,
                HardLimit.HEAP,
                HardLimit.METASPACE,
                HardLimit.FRAME_SIZE,
                HardLimit.SOURCE_SIZE);
        assertThat(HardLimit.values()).extracting(HardLimit::label).containsExactly(
                "wall-clock time", "heap", "metaspace", "message size", "source size");
    }
}

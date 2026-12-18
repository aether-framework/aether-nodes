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

package de.splatgames.aether.nodes.parse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the frozen parser tree-mode set.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeModeTest {

    @Test
    @DisplayName("event and value modes are frozen in declaration order")
    void hasFrozenConstants() {
        assertThat(TreeMode.values()).containsExactly(TreeMode.EVENTS, TreeMode.NONE);
        assertThat(TreeMode.valueOf("EVENTS")).isSameAs(TreeMode.EVENTS);
        assertThat(TreeMode.valueOf("NONE")).isSameAs(TreeMode.NONE);
    }
}

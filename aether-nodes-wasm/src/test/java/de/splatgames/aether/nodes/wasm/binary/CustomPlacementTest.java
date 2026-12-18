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

package de.splatgames.aether.nodes.wasm.binary;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the stable custom-section placement order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CustomPlacementTest {

    @Test
    @DisplayName("declares every placement in module order")
    void declaresModuleOrder() {
        assertThat(CustomPlacement.values()).extracting(Enum::name).containsExactly(
                "FIRST",
                "AFTER_TYPE",
                "AFTER_IMPORT",
                "AFTER_FUNCTION",
                "AFTER_TABLE",
                "AFTER_MEMORY",
                "AFTER_TAG",
                "AFTER_GLOBAL",
                "AFTER_EXPORT",
                "AFTER_START",
                "AFTER_ELEMENT",
                "AFTER_DATA_COUNT",
                "AFTER_CODE",
                "LAST");
    }
}

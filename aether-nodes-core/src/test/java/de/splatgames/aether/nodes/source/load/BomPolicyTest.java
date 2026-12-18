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

package de.splatgames.aether.nodes.source.load;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the frozen byte-order-mark policy constants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BomPolicyTest {

    @Test
    @DisplayName("byte-order-mark policies have their frozen declaration order")
    void constantsAreFrozen() {
        assertThat(BomPolicy.values()).containsExactly(
                BomPolicy.STRIP_MATCHING,
                BomPolicy.DETECT,
                BomPolicy.KEEP);
    }

    @Test
    @DisplayName("every byte-order-mark policy round-trips through valueOf")
    void constantsRoundTripByName() {
        for (final BomPolicy policy : BomPolicy.values()) {
            assertThat(BomPolicy.valueOf(policy.name())).isSameAs(policy);
        }
    }
}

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

package de.splatgames.aether.nodes.driver.cache;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies action-key validation and bounded text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ActionKeyTest {

    @Test
    @DisplayName("toString contains the unqualified canonical digest hex")
    void formatsCanonicalText() {
        final Digest digest = Digest.parseHex("01".repeat(32));
        assertThat(new ActionKey(digest).toString()).isEqualTo("ActionKey[" + "01".repeat(32) + "]");
    }

    @Test
    @DisplayName("a null digest is rejected")
    void rejectsNullDigest() {
        assertThatNullPointerException().isThrownBy(() -> new ActionKey(null)).withMessage("digest");
    }
}

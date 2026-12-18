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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies feature-use range invariants and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FeatureUseTest {

    @Test
    @DisplayName("valid feature uses retain structural value semantics")
    void retainsValue() {
        final FeatureUse first = new FeatureUse(SignatureFeature.ANNOTATIONS, 2, 8);
        final FeatureUse same = new FeatureUse(SignatureFeature.ANNOTATIONS, 2, 8);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(first.toString()).isEqualTo("FeatureUse[ANNOTATIONS@2..8]");
    }

    @Test
    @DisplayName("null features and invalid ranges are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new FeatureUse(null, 0, 0))
                .withMessageContaining("feature");
        assertThatIllegalArgumentException().isThrownBy(
                () -> new FeatureUse(SignatureFeature.ANNOTATIONS, -1, 0));
        assertThatIllegalArgumentException().isThrownBy(
                () -> new FeatureUse(SignatureFeature.ANNOTATIONS, 2, 1));
    }
}

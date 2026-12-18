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

package de.splatgames.aether.nodes.kit.jvmsig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the stable feature vocabulary and diagnostic display names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureFeatureTest {

    @Test
    @DisplayName("the feature set and display names are stable")
    void exposesStableFeatureSet() {
        assertThat(List.of(SignatureFeature.values())).containsExactly(
                SignatureFeature.ANNOTATIONS,
                SignatureFeature.MODIFIERS,
                SignatureFeature.PARAMETER_NAMES,
                SignatureFeature.METHOD_NAME,
                SignatureFeature.THROWS,
                SignatureFeature.RECEIVER_PARAMETER,
                SignatureFeature.C_STYLE_ARRAYS);
        assertThat(List.of(SignatureFeature.values()).stream().map(SignatureFeature::displayName)).containsExactly(
                "annotations",
                "modifiers",
                "parameter names",
                "a method name",
                "a throws clause",
                "a receiver parameter",
                "C-style array brackets");
    }

    @Test
    @DisplayName("every display name is non-null and has no trailing period")
    void displayNamesFollowMessageStyle() {
        for (final SignatureFeature feature : SignatureFeature.values()) {
            assertThat(feature.displayName()).isNotNull().isNotEmpty().doesNotEndWith(".");
        }
    }
}

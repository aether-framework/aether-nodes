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

package de.splatgames.aether.nodes.pipeline;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies artifact-key naming and identity semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArtifactKeyTest {

    @Test
    @DisplayName("keys preserve names and render without values")
    void preservesNameAndRenders() {
        final ArtifactKey<String> key = ArtifactKey.of("ast");

        assertAll(
                () -> assertThat(key.name()).isEqualTo("ast"),
                () -> assertThat(key.toString()).isEqualTo("ArtifactKey[name=ast]"));
    }

    @Test
    @DisplayName("keys reject null and Unicode blank names but accept a non-breaking space")
    void validatesNames() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> ArtifactKey.of(null)).withMessage("name"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ArtifactKey.of(" \t\n"))
                        .withMessage("artifact key name must not be blank"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> ArtifactKey.of("　"))
                        .withMessage("artifact key name must not be blank"),
                () -> assertThat(ArtifactKey.of(" ").name()).isEqualTo(" "));
    }

    @Test
    @DisplayName("equal names remain distinct map keys by identity")
    void usesIdentityEquality() {
        final ArtifactKey<String> first = ArtifactKey.of("ast");
        final ArtifactKey<String> second = ArtifactKey.of("ast");
        final Map<ArtifactKey<String>, String> hashed = new HashMap<>();
        final Map<ArtifactKey<String>, String> ordered = new LinkedHashMap<>();
        hashed.put(first, "first");
        hashed.put(second, "second");
        ordered.put(first, "first");
        ordered.put(second, "second");

        assertAll(
                () -> assertThat(first).isNotEqualTo(second),
                () -> assertThat(hashed).hasSize(2),
                () -> assertThat(ordered.values()).containsExactly("first", "second"));
    }
}

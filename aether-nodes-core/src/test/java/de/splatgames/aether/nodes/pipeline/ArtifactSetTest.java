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

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies typed artifact reads, identity lookup and deterministic key rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArtifactSetTest {

    @Test
    @DisplayName("reads values by identity and preserves insertion order")
    void readsOrderedValues() {
        final ArtifactKey<String> options = ArtifactKey.of("options");
        final ArtifactKey<Integer> ast = ArtifactKey.of("ast");
        final Map<ArtifactKey<?>, Object> values = new LinkedHashMap<>();
        values.put(options, "strict");
        values.put(ast, 42);
        final ArtifactSet artifacts = new ArtifactSet(values);

        values.clear();

        assertAll(
                () -> assertThat(artifacts.get(options)).isEqualTo("strict"),
                () -> assertThat(artifacts.find(ast)).isEqualTo(42),
                () -> assertThat(artifacts.keys()).containsExactly(options, ast),
                () -> assertThat(artifacts.size()).isEqualTo(2),
                () -> assertThat(artifacts.toString()).isEqualTo("ArtifactSet[keys=[options, ast]]"),
                () -> assertThatThrownBy(() -> artifacts.keys().clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("an equal display name does not substitute for key identity")
    void usesIdentityKeys() {
        final ArtifactKey<String> stored = ArtifactKey.of("ast");
        final ArtifactKey<String> separate = ArtifactKey.of("ast");
        final ArtifactSet artifacts = new ArtifactSet(Map.of(stored, "tree"));

        assertAll(
                () -> assertThat(artifacts.find(separate)).isNull(),
                () -> assertThatExceptionOfType(java.util.NoSuchElementException.class)
                        .isThrownBy(() -> artifacts.get(separate))
                        .withMessage("no artifact is associated with \"ast\""));
    }

    @Test
    @DisplayName("get and find reject a null key before lookup")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullKeys() {
        final ArtifactSet artifacts = new ArtifactSet(Map.of());

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> artifacts.get(null)).withMessage("key"),
                () -> assertThatNullPointerException().isThrownBy(() -> artifacts.find(null)).withMessage("key"));
    }
}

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

package de.splatgames.aether.nodes.kit.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies layer constants, construction, and record equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LayerTest {

    @Test
    @DisplayName("standard layers expose their specified names and ranks")
    void exposesStandardLayers() {
        assertAll(
                () -> assertThat(Layer.SCHEMA_DEFAULTS.name()).isEqualTo("schema defaults"),
                () -> assertThat(Layer.SCHEMA_DEFAULTS.rank()).isEqualTo(Integer.MIN_VALUE),
                () -> assertThat(Layer.DEFAULT).isEqualTo(new Layer("default", 0)));
    }

    @Test
    @DisplayName("factory permits empty names and retains record equality")
    void createsLayers() {
        final Layer first = Layer.of("", 12);
        final Layer second = new Layer("", 12);

        assertAll(
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(first.hashCode()).isEqualTo(second.hashCode()),
                () -> assertThat(first).hasToString("Layer[name=, rank=12]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Layer.of(null, 0))
                        .withMessage("name"));
    }
}

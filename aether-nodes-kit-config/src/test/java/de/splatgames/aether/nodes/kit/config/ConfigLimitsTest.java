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
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies configuration resolution limit ranges and copy operations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfigLimitsTest {

    @Test
    @DisplayName("defaults expose the documented literal limits through one shared instance")
    void exposesDefaults() {
        final ConfigLimits limits = ConfigLimits.defaults();

        assertAll(
                () -> assertThat(limits).isSameAs(ConfigLimits.defaults()),
                () -> assertThat(limits).isEqualTo(new ConfigLimits(1_000_000, 64, 256, 128, 1_000_000)));
    }

    @Test
    @DisplayName("every component accepts its inclusive bounds")
    void acceptsInclusiveBounds() {
        assertAll(
                () -> assertThat(new ConfigLimits(1, 1, 1, 1, 1).maxDefinitions()).isEqualTo(1),
                () -> assertThat(new ConfigLimits(
                        Integer.MAX_VALUE, 1024, 65_536, 4096, Integer.MAX_VALUE).maxPathDepth()).isEqualTo(1024));
    }

    @Test
    @DisplayName("every component rejects a value below its lower bound")
    void rejectsValuesBelowBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(0, 1, 1, 1, 1))
                        .withMessageContaining("maxDefinitions").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 0, 1, 1, 1))
                        .withMessageContaining("maxPathDepth").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 1, 0, 1, 1))
                        .withMessageContaining("maxValueNesting").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 1, 1, 0, 1))
                        .withMessageContaining("maxForceDepth").withMessageContaining("0"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 1, 1, 1, 0))
                        .withMessageContaining("maxListElements").withMessageContaining("0"));
    }

    @Test
    @DisplayName("bounded components reject one above their upper bound")
    void rejectsValuesAboveBounds() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 1025, 1, 1, 1)).withMessageContaining("maxPathDepth"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 1, 65_537, 1, 1)).withMessageContaining("maxValueNesting"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> new ConfigLimits(1, 1, 1, 4097, 1)).withMessageContaining("maxForceDepth"));
    }

    @Test
    @DisplayName("with methods replace exactly one component")
    void copiesWithOneChangedComponent() {
        final ConfigLimits original = new ConfigLimits(2, 3, 4, 5, 6);

        assertAll(
                () -> assertThat(original.withMaxDefinitions(7)).isEqualTo(new ConfigLimits(7, 3, 4, 5, 6)),
                () -> assertThat(original.withMaxPathDepth(7)).isEqualTo(new ConfigLimits(2, 7, 4, 5, 6)),
                () -> assertThat(original.withMaxValueNesting(7)).isEqualTo(new ConfigLimits(2, 3, 7, 5, 6)),
                () -> assertThat(original.withMaxForceDepth(7)).isEqualTo(new ConfigLimits(2, 3, 4, 7, 6)),
                () -> assertThat(original.withMaxListElements(7)).isEqualTo(new ConfigLimits(2, 3, 4, 5, 7)));
    }
}

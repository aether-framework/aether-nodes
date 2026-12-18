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

package de.splatgames.aether.nodes.wasm.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable WAT rendering options.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatOptionsTest {

    @Test
    @DisplayName("defaults use names and omit offsets")
    void defaultsUseNamesWithoutOffsets() {
        final WatOptions options = WatOptions.defaults();

        assertAll(
                () -> assertThat(options.names()).isTrue(),
                () -> assertThat(options.offsets()).isFalse(),
                () -> assertThat(options).hasToString("WatOptions[names=true, offsets=false]"));
    }

    @Test
    @DisplayName("withers return new structural values")
    void withersReturnStructuralValues() {
        final WatOptions original = WatOptions.defaults();
        final WatOptions changed = original.withNames(false).withOffsets(true);
        final WatOptions equal = WatOptions.defaults().withNames(false).withOffsets(true);

        assertAll(
                () -> assertThat(original.withNames(true)).isNotSameAs(original),
                () -> assertThat(original.withOffsets(false)).isNotSameAs(original),
                () -> assertThat(changed.names()).isFalse(),
                () -> assertThat(changed.offsets()).isTrue(),
                () -> assertThat(changed).isEqualTo(equal),
                () -> assertThat(changed).hasSameHashCodeAs(equal),
                () -> assertThat(changed).isNotEqualTo(original),
                () -> assertThat(changed).hasToString("WatOptions[names=false, offsets=true]"));
    }
}

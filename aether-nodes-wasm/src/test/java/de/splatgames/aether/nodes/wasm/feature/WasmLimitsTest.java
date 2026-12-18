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

package de.splatgames.aether.nodes.wasm.feature;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the exact JavaScript-interface implementation-limit profile.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WasmLimitsTest {

    @Test
    @DisplayName("the JavaScript-interface profile exposes every exact bound")
    void exposesExactJsApiLimits() {
        final WasmLimits limits = WasmLimits.jsApi();

        assertAll(
                () -> assertThat(limits.maxModuleBytes()).isEqualTo(1_073_741_824L),
                () -> assertThat(limits.maxTypes()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxRecGroups()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxRecGroupSize()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxSubtypeDepth()).isEqualTo(63),
                () -> assertThat(limits.maxFunctions()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxImports()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxExports()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxGlobals()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxTags()).isEqualTo(1_000_000),
                () -> assertThat(limits.maxDataSegments()).isEqualTo(100_000),
                () -> assertThat(limits.maxTables()).isEqualTo(100_000),
                () -> assertThat(limits.maxTableSize()).isEqualTo(10_000_000L),
                () -> assertThat(limits.maxTableInitEntries()).isEqualTo(10_000_000L),
                () -> assertThat(limits.maxMemories()).isEqualTo(100),
                () -> assertThat(limits.maxMemoryPages32()).isEqualTo(65_536L),
                () -> assertThat(limits.maxMemoryPages64()).isEqualTo(137_438_953_471L),
                () -> assertThat(limits.maxParams()).isEqualTo(1_000),
                () -> assertThat(limits.maxResults()).isEqualTo(1_000),
                () -> assertThat(limits.maxFunctionBodyBytes()).isEqualTo(7_654_321),
                () -> assertThat(limits.maxLocals()).isEqualTo(50_000),
                () -> assertThat(limits.maxStructFields()).isEqualTo(10_000),
                () -> assertThat(limits.maxArrayNewFixed()).isEqualTo(10_000));
    }

    @Test
    @DisplayName("the JavaScript-interface profile is shared with stable value semantics")
    void sharesProfileInstance() {
        final WasmLimits first = WasmLimits.jsApi();
        final WasmLimits second = WasmLimits.jsApi();

        assertAll(
                () -> assertThat(first).isSameAs(second).isEqualTo(second).hasSameHashCodeAs(second),
                () -> assertThat(first).isNotEqualTo(null).isNotEqualTo("js-api"),
                () -> assertThat(first.toString()).isEqualTo("WasmLimits[js-api]"));
    }
}

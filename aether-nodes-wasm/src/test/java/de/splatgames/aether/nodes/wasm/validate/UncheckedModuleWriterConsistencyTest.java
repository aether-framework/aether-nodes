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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.wasm.testing.UncheckedModuleWriter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Pins the published unchecked writer to the validator's earlier binary fixture helper.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class UncheckedModuleWriterConsistencyTest {

    @Test
    @DisplayName("both unchecked helpers frame type, function and code sections identically")
    void framesEquivalentModulesAndValidationProblems() {
        final byte[] type = UncheckedModuleWriter.fragment().u32(1).u8(0x60).u32(0).u32(0).toBytes();
        final byte[] function = UncheckedModuleWriter.fragment().u32(1).u32(7).toBytes();
        final byte[] codePayload = UncheckedModuleWriter.fragment()
                .u32(1)
                .u32(2)
                .u32(0)
                .u8(0x0B)
                .toBytes();
        final byte[] published = UncheckedModuleWriter.create()
                .section(1, type)
                .section(3, function)
                .section(10, codePayload)
                .toBytes();
        final byte[] predecessor = TestModules.module(
                TestModules.section(1, type),
                TestModules.section(3, function),
                TestModules.code("00", ""));

        assertAll(
                () -> assertThat(published).containsExactly(predecessor),
                () -> assertThat(TestModules.validate(published))
                        .containsExactlyElementsOf(TestModules.validate(predecessor)));
    }
}

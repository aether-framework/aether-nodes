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

import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.binary.DebugOptions;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.debug.NameSection;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.MemoryType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that identifiers preserve every builder-populated name space through WebAssembly text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WatNameRoundTripTest {

    @Test
    @DisplayName("WAT identifiers preserve module, entity, type and local name maps")
    void identifiersRoundTripThroughWasmTools() {
        final WasmModuleBuilder builder = WasmModuleBuilder.create();
        builder.recGroup(group -> {
            final TypeHandle record = group.reserve("record");
            group.define(record, true, List.of(), new StructType(List.of()));
        });
        builder.table("table", new TableType(RefType.FUNCREF, Limits.of(1)));
        builder.memory("memory", new MemoryType(Limits.of(1)));
        builder.global("global", new GlobalType(NumType.I32, Mutability.CONST), init -> init.i32Const(0));
        builder.tag("tag", FuncType.of(List.of(NumType.I32), List.of()));
        builder.function("function", FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
            code.newLocal(NumType.I64, "local");
            code.localGet(code.param(0));
        });
        builder.debug(DebugOptions.none()
                .withNames(true)
                .withExtendedNames(true)
                .withModuleName("named"));
        final DecodedModule original = WasmReader.read(
                builder.build().bytes(), WasmFeatures.wasm3()).moduleOrThrow();
        final String text = WatPrinter.toString(original, WatOptions.defaults());
        final DecodedModule converted = WasmReader.read(
                ChicoryOracle.wat(text), WasmFeatures.wasm3()).moduleOrThrow();
        final NameSection expected = original.names();
        final NameSection actual = converted.names();

        assertAll(
                () -> assertThat(actual).isNotNull(),
                () -> assertThat(actual.moduleName()).isEqualTo(expected.moduleName()),
                () -> assertThat(actual.functionNames()).isEqualTo(expected.functionNames()),
                () -> assertThat(actual.localNames()).isEqualTo(expected.localNames()),
                () -> assertThat(actual.typeNames()).isEqualTo(expected.typeNames()),
                () -> assertThat(actual.tableNames()).isEqualTo(expected.tableNames()),
                () -> assertThat(actual.memoryNames()).isEqualTo(expected.memoryNames()),
                () -> assertThat(actual.globalNames()).isEqualTo(expected.globalNames()),
                () -> assertThat(actual.tagNames()).isEqualTo(expected.tagNames()));
    }
}

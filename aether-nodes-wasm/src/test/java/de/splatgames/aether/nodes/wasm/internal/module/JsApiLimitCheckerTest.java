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

package de.splatgames.aether.nodes.wasm.internal.module;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.code.ConstExprBuilder;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.GlobalType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Limits;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.TableType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unsigned JavaScript API limits, diagnostic order and severity promotion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JsApiLimitCheckerTest {

    @Test
    @DisplayName("accepts every measured quantity exactly at its JavaScript API maximum")
    void acceptsExactLimits() {
        final WasmLimits limits = WasmLimits.jsApi();

        final List<Diagnostic> diagnostics = JsApiLimitChecker.check(factsAt(limits, 0), limits, false);

        assertThat(diagnostics).isEmpty();
        assertThatThrownBy(() -> diagnostics.add(null)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("reports all limit kinds in stable documented order")
    void reportsAllLimitsInOrder() {
        final WasmLimits limits = WasmLimits.jsApi();

        final List<Diagnostic> diagnostics = JsApiLimitChecker.check(factsAt(limits, 1), limits, false);
        final List<String> messages = diagnostics.stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();

        assertThat(messages).containsExactly(
                "module exceeds the web engine limit for module size in bytes: 1073741825 > 1073741824",
                "module exceeds the web engine limit for number of types: 1000001 > 1000000",
                "module exceeds the web engine limit for number of recursion groups: 1000001 > 1000000",
                "module exceeds the web engine limit for number of types in a recursion group: 1000001 > 1000000",
                "module exceeds the web engine limit for number of structure fields: 10001 > 10000",
                "module exceeds the web engine limit for number of defined functions: 1000001 > 1000000",
                "module exceeds the web engine limit for number of imports: 1000001 > 1000000",
                "module exceeds the web engine limit for number of exports: 1000001 > 1000000",
                "module exceeds the web engine limit for number of defined globals: 1000001 > 1000000",
                "module exceeds the web engine limit for number of defined tags: 1000001 > 1000000",
                "module exceeds the web engine limit for number of data segments: 100001 > 100000",
                "module exceeds the web engine limit for number of tables: 100001 > 100000",
                "module exceeds the web engine limit for table size: 10000001 > 10000000",
                "module exceeds the web engine limit for number of table initialization entries: 10000001 > 10000000",
                "module exceeds the web engine limit for number of memories: 101 > 100",
                "module exceeds the web engine limit for memory pages: 65537 > 65536",
                "module exceeds the web engine limit for memory pages: 137438953472 > 137438953471",
                "module exceeds the web engine limit for number of function parameters: 1001 > 1000",
                "module exceeds the web engine limit for number of function results: 1001 > 1000",
                "module exceeds the web engine limit for function body size in bytes: 7654322 > 7654321",
                "module exceeds the web engine limit for number of function locals: 50001 > 50000",
                "module exceeds the web engine limit for number of array.new_fixed operands: 10001 > 10000");
        assertAll(
                () -> assertThat(diagnostics).allSatisfy(diagnostic -> {
                    assertThat(diagnostic.code()).isEqualTo(WasmCodes.WEB_LIMIT_EXCEEDED);
                    assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING);
                }),
                () -> assertThat(diagnostics.get(3).notes().getFirst().message().toPlainString())
                        .isEqualTo("in the recursion group at type index 5"),
                () -> assertThat(diagnostics.getLast().notes().getFirst().message().toPlainString())
                        .isEqualTo("in function 4 $f"));
    }

    @Test
    @DisplayName("promotes warnings to AN0761 errors without changing facts or order")
    void promotesLimitsToErrors() {
        final WasmLimits limits = WasmLimits.jsApi();
        final LimitFacts facts = emptyFacts(
                List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(new LimitFacts.Item("function 0 $f", 50_001)));

        final List<Diagnostic> diagnostics = JsApiLimitChecker.check(facts, limits, true);

        assertThat(diagnostics).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code()).isEqualTo(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR);
            assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR);
            assertThat(diagnostic.message().toPlainString()).isEqualTo(
                    "module exceeds the web engine limit for number of function locals: 50001 > 50000");
            assertThat(diagnostic.notes().getFirst().message().toPlainString())
                    .isEqualTo("in function 0 $f");
        });
    }

    @Test
    @DisplayName("renders memory64 page limits and unsigned table sizes exactly")
    void rendersLargeUnsignedValues() {
        final LimitFacts facts = emptyFacts(
                List.of(), List.of(new LimitFacts.Item("table 2", Long.MIN_VALUE)), List.of(), List.of(),
                List.of(new LimitFacts.Item("memory 1 minimum", 137_438_953_472L)),
                List.of(), List.of(), List.of(), List.of());

        final List<Diagnostic> diagnostics = JsApiLimitChecker.check(facts, WasmLimits.jsApi(), false);

        assertAll(
                () -> assertThat(diagnostics).hasSize(2),
                () -> assertThat(diagnostics.get(0).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for table size: 9223372036854775808 > 10000000"),
                () -> assertThat(diagnostics.get(1).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for memory pages: 137438953472 > 137438953471"));
    }

    @Test
    @DisplayName("copies per-item facts before checking")
    void copiesFactLists() {
        final List<LimitFacts.Item> locals = new ArrayList<>();
        locals.add(new LimitFacts.Item("function 0 $f", 50_001));
        final LimitFacts facts = emptyFacts(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), locals);
        locals.clear();

        assertThat(JsApiLimitChecker.check(facts, WasmLimits.jsApi(), false)).hasSize(1);
        assertThatThrownBy(() -> facts.functionLocals().add(new LimitFacts.Item("x", 1)))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("collects structure-field and fixed-array limits from a real module in stable order")
    void collectsGcLimitsFromModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final FieldType field = new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST);
        module.recGroup(group -> {
            final TypeHandle structure = group.reserve("large");
            group.define(structure, true, List.of(), new StructType(List.copyOf(
                    Collections.nCopies(10_001, field))));
        });
        module.importFunction("env", "parameters", FuncType.of(
                Collections.nCopies(1_001, NumType.I32), List.of()));
        final TypeHandle array = defineI32Array(module);
        module.function("fixed", FuncType.empty(), body -> {
            for (int index = 0; index < 10_001; index++) {
                body.i32Const(0);
            }
            body.arrayNewFixed(array, 10_001).drop();
        });

        final List<Diagnostic> warnings = module.build().warnings();

        assertAll(
                () -> assertThat(warnings).hasSize(3),
                () -> assertThat(warnings).allSatisfy(diagnostic -> {
                    assertThat(diagnostic.code()).isEqualTo(WasmCodes.WEB_LIMIT_EXCEEDED);
                    assertThat(diagnostic.severity()).isEqualTo(Severity.WARNING);
                }),
                () -> assertThat(warnings.get(0).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for number of structure fields: 10001 > 10000"),
                () -> assertThat(warnings.get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("in struct type 0"),
                () -> assertThat(warnings.get(1).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for number of function parameters: 1001 > 1000"),
                () -> assertThat(warnings.get(2).message().toPlainString()).isEqualTo(
                        "module exceeds the web engine limit for number of array.new_fixed operands: 10001 > 10000"),
                () -> assertThat(warnings.get(2).notes().getFirst().message().toPlainString())
                        .isEqualTo("in function 1 $fixed"));
    }

    @Test
    @DisplayName("collects fixed-array limits from globals, tables and the largest element expression")
    void collectsFixedArrayLimitsFromConstantExpressions() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle array = defineI32Array(module);
        final RefType arrayReference = new RefType(false, new HeapType.Indexed(array));
        module.importGlobal("env", "imported", new GlobalType(NumType.I32, Mutability.CONST));
        module.importTable("env", "imported", new TableType(RefType.FUNCREF, Limits.of(0)));
        module.global(
                "fixed", new GlobalType(arrayReference, Mutability.CONST),
                expression -> fixedArray(expression, array, 10_001));
        module.table(
                "fixed", new TableType(arrayReference, Limits.of(1)),
                expression -> fixedArray(expression, array, 10_002));
        module.passiveElements(arrayReference, List.of(
                expression -> fixedArray(expression, array, 1),
                expression -> fixedArray(expression, array, 10_003)));

        final List<Diagnostic> warnings = module.build().warnings();
        final List<String> messages = warnings.stream()
                .map(diagnostic -> diagnostic.message().toPlainString())
                .toList();
        final List<String> subjects = warnings.stream()
                .map(diagnostic -> diagnostic.notes().getFirst().message().toPlainString())
                .toList();

        assertAll(
                () -> assertThat(messages).containsExactly(
                        "module exceeds the web engine limit for number of array.new_fixed operands:"
                                + " 10001 > 10000",
                        "module exceeds the web engine limit for number of array.new_fixed operands:"
                                + " 10002 > 10000",
                        "module exceeds the web engine limit for number of array.new_fixed operands:"
                                + " 10003 > 10000"),
                () -> assertThat(subjects).containsExactly(
                        "in global 1", "in table 1", "in element segment 0"));
    }

    @Test
    @DisplayName("accepts exactly ten thousand fixed-array operands in a real module")
    void acceptsExactFixedArrayLimitInModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create();
        final TypeHandle array = defineI32Array(module);
        module.function("fixed", FuncType.empty(), body -> {
            for (int index = 0; index < 10_000; index++) {
                body.i32Const(0);
            }
            body.arrayNewFixed(array, 10_000).drop();
        });

        assertThat(module.build().warnings()).isEmpty();
    }

    @Test
    @DisplayName("promotes a real structure-field excess to AN0761")
    void promotesStructureFieldLimitFromModule() {
        final WasmModuleBuilder module = WasmModuleBuilder.create().limitsAsErrors(true);
        final FieldType field = new FieldType(new StorageType.Value(NumType.I32), Mutability.CONST);
        module.recGroup(group -> {
            final TypeHandle structure = group.reserve("large");
            group.define(structure, true, List.of(), new StructType(List.copyOf(
                    Collections.nCopies(10_001, field))));
        });

        assertThatThrownBy(module::build)
                .isInstanceOf(WasmBuildException.class)
                .satisfies(failure -> assertThat(((WasmBuildException) failure).diagnostics())
                        .singleElement()
                        .satisfies(diagnostic -> {
                            assertThat(diagnostic.code()).isEqualTo(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR);
                            assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR);
                            assertThat(diagnostic.message().toPlainString()).isEqualTo(
                                    "module exceeds the web engine limit for number of structure fields:"
                                            + " 10001 > 10000");
                            assertThat(diagnostic.notes().getFirst().message().toPlainString())
                                    .isEqualTo("in struct type 0");
                        }));
    }

    /**
     * Pushes and wraps a selected count of zero-valued fixed-array operands.
     *
     * @param expression destination constant expression
     * @param array destination array type
     * @param count number of operands
     */
    private static void fixedArray(@NotNull final ConstExprBuilder expression,
            @NotNull final TypeHandle array,
            final int count) {
        for (int index = 0; index < count; index++) {
            expression.i32Const(0);
        }
        expression.arrayNewFixed(array, count);
    }

    /**
     * Defines one mutable i32 array in a module.
     *
     * @param module destination module
     * @return committed array type handle
     */
    @NotNull
    private static TypeHandle defineI32Array(@NotNull final WasmModuleBuilder module) {
        return module.recGroup(group -> {
            final TypeHandle array = group.reserve("array");
            group.define(array, true, List.of(), new ArrayType(
                    new FieldType(new StorageType.Value(NumType.I32), Mutability.VAR)));
        }).getFirst();
    }

    /**
     * Creates facts with every supported quantity at a profile maximum plus a delta.
     *
     * @param limits source limits
     * @param delta zero for exact maxima or one for excesses
     * @return the complete fact snapshot
     */
    @NotNull
    private static LimitFacts factsAt(@NotNull final WasmLimits limits, final int delta) {
        return new LimitFacts(
                limits.maxModuleBytes() + delta,
                limits.maxTypes() + delta,
                limits.maxRecGroups() + delta,
                item("the recursion group at type index 5", limits.maxRecGroupSize(), delta),
                limits.maxFunctions() + delta,
                limits.maxImports() + delta,
                limits.maxExports() + delta,
                limits.maxGlobals() + delta,
                limits.maxTags() + delta,
                limits.maxDataSegments() + delta,
                limits.maxTables() + delta,
                item("table 2", limits.maxTableSize(), delta),
                item("element segment 0", limits.maxTableInitEntries(), delta),
                limits.maxMemories() + delta,
                item("memory 0 minimum", limits.maxMemoryPages32(), delta),
                item("memory 1 minimum", limits.maxMemoryPages64(), delta),
                item("function type 3", limits.maxParams(), delta),
                item("function type 3", limits.maxResults(), delta),
                item("function 4 $f", limits.maxFunctionBodyBytes(), delta),
                item("function 4 $f", limits.maxLocals(), delta),
                item("struct type 2", limits.maxStructFields(), delta),
                item("function 4 $f", limits.maxArrayNewFixed(), delta));
    }

    /**
     * Creates one singleton item list at a maximum plus a delta.
     *
     * @param subject diagnostic subject
     * @param maximum profile maximum
     * @param delta added amount
     * @return immutable singleton list
     */
    @NotNull
    private static List<LimitFacts.Item> item(@NotNull final String subject,
            final long maximum,
            final int delta) {
        return List.of(new LimitFacts.Item(subject, maximum + delta));
    }

    /**
     * Creates zero scalar facts with caller-selected per-item lists.
     *
     * @param recGroupSizes recursion-group sizes
     * @param tableSizes table minimum sizes
     * @param tableInitEntries table initialization counts
     * @param memoryPages32 32-bit memory page limits
     * @param memoryPages64 64-bit memory page limits
     * @param functionParams function parameter counts
     * @param functionResults function result counts
     * @param bodySizes function body sizes
     * @param functionLocals function local counts
     * @return the fact snapshot
     */
    @NotNull
    private static LimitFacts emptyFacts(@NotNull final List<LimitFacts.Item> recGroupSizes,
            @NotNull final List<LimitFacts.Item> tableSizes,
            @NotNull final List<LimitFacts.Item> tableInitEntries,
            @NotNull final List<LimitFacts.Item> memoryPages32,
            @NotNull final List<LimitFacts.Item> memoryPages64,
            @NotNull final List<LimitFacts.Item> functionParams,
            @NotNull final List<LimitFacts.Item> functionResults,
            @NotNull final List<LimitFacts.Item> bodySizes,
            @NotNull final List<LimitFacts.Item> functionLocals) {
        return new LimitFacts(
                0, 0, 0, recGroupSizes, 0, 0, 0, 0, 0, 0, 0,
                tableSizes, tableInitEntries, 0, memoryPages32, memoryPages64,
                functionParams, functionResults, bodySizes, functionLocals, List.of(), List.of());
    }
}

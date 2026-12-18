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

import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies unsigned per-kind JavaScript-interface limit reporting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LimitChecksTest {

    @Test
    @DisplayName("reports each of the twenty-two limit kinds once with its literal message")
    void reportsEveryKindOnce() {
        final List<LimitCase> cases = List.of(
                new LimitCase(LimitChecks.Kind.MODULE_SIZE,
                        "module exceeds the web engine limit for module size in bytes: 11 > 10"),
                new LimitCase(LimitChecks.Kind.TYPES,
                        "module exceeds the web engine limit for number of types: 11 > 10"),
                new LimitCase(LimitChecks.Kind.RECURSION_GROUPS,
                        "module exceeds the web engine limit for number of recursion groups: 11 > 10"),
                new LimitCase(LimitChecks.Kind.RECURSION_GROUP_SIZE,
                        "module exceeds the web engine limit for number of types in a recursion group: 11 > 10"),
                new LimitCase(LimitChecks.Kind.STRUCT_FIELDS,
                        "module exceeds the web engine limit for number of structure fields: 11 > 10"),
                new LimitCase(LimitChecks.Kind.FUNCTIONS,
                        "module exceeds the web engine limit for number of defined functions: 11 > 10"),
                new LimitCase(LimitChecks.Kind.IMPORTS,
                        "module exceeds the web engine limit for number of imports: 11 > 10"),
                new LimitCase(LimitChecks.Kind.EXPORTS,
                        "module exceeds the web engine limit for number of exports: 11 > 10"),
                new LimitCase(LimitChecks.Kind.GLOBALS,
                        "module exceeds the web engine limit for number of defined globals: 11 > 10"),
                new LimitCase(LimitChecks.Kind.TAGS,
                        "module exceeds the web engine limit for number of defined tags: 11 > 10"),
                new LimitCase(LimitChecks.Kind.DATA_SEGMENTS,
                        "module exceeds the web engine limit for number of data segments: 11 > 10"),
                new LimitCase(LimitChecks.Kind.TABLES,
                        "module exceeds the web engine limit for number of tables: 11 > 10"),
                new LimitCase(LimitChecks.Kind.TABLE_SIZE,
                        "module exceeds the web engine limit for table size: 11 > 10"),
                new LimitCase(LimitChecks.Kind.TABLE_INITIALIZATION_ENTRIES,
                        "module exceeds the web engine limit for number of table initialization entries: 11 > 10"),
                new LimitCase(LimitChecks.Kind.MEMORIES,
                        "module exceeds the web engine limit for number of memories: 11 > 10"),
                new LimitCase(LimitChecks.Kind.MEMORY_PAGES_32,
                        "module exceeds the web engine limit for memory pages: 11 > 10"),
                new LimitCase(LimitChecks.Kind.MEMORY_PAGES_64,
                        "module exceeds the web engine limit for memory pages: 11 > 10"),
                new LimitCase(LimitChecks.Kind.FUNCTION_PARAMETERS,
                        "module exceeds the web engine limit for number of function parameters: 11 > 10"),
                new LimitCase(LimitChecks.Kind.FUNCTION_RESULTS,
                        "module exceeds the web engine limit for number of function results: 11 > 10"),
                new LimitCase(LimitChecks.Kind.FUNCTION_BODY_SIZE,
                        "module exceeds the web engine limit for function body size in bytes: 11 > 10"),
                new LimitCase(LimitChecks.Kind.FUNCTION_LOCALS,
                        "module exceeds the web engine limit for number of function locals: 11 > 10"),
                new LimitCase(LimitChecks.Kind.ARRAY_NEW_FIXED_OPERANDS,
                        "module exceeds the web engine limit for number of array.new_fixed operands: 11 > 10"));

        for (final LimitCase limitCase : cases) {
            final List<WasmProblem> problems = new ArrayList<>();
            final LimitChecks checks = checks(problems, false);
            checks.check(limitCase.kind(), 10, 10, 4);
            checks.check(limitCase.kind(), 11, 10, 5);
            checks.check(limitCase.kind(), 12, 10, 6);
            assertAll(
                    () -> assertThat(problems).hasSize(1),
                    () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.WEB_LIMIT_EXCEEDED),
                    () -> assertThat(problems.getFirst().offset()).isEqualTo(5),
                    () -> assertThat(problems.getFirst().message()).isEqualTo(limitCase.message()));
        }
    }

    @Test
    @DisplayName("keeps memory32 and memory64 excesses independent despite their shared label")
    void keepsSharedLabelsIndependent() {
        final List<WasmProblem> problems = new ArrayList<>();
        final LimitChecks checks = checks(problems, false);
        checks.check(LimitChecks.Kind.MEMORY_PAGES_32, 2, 1, 8);
        checks.check(LimitChecks.Kind.MEMORY_PAGES_64, 3, 1, 9);

        assertThat(problems).extracting(WasmProblem::offset).containsExactly(8, 9);
    }

    @Test
    @DisplayName("renders unsigned values above the signed long range")
    void rendersUnsignedValues() {
        final List<WasmProblem> problems = new ArrayList<>();
        final LimitChecks checks = checks(problems, false);
        checks.check(LimitChecks.Kind.TABLE_SIZE, -1L, Long.MAX_VALUE, 12);

        assertThat(problems.getFirst().message()).isEqualTo(
                "module exceeds the web engine limit for table size: 18446744073709551615 > 9223372036854775807");
    }

    @Test
    @DisplayName("uses AN0761 when limit excesses are enforced as errors")
    void reportsErrorsWhenRequested() {
        final List<WasmProblem> problems = new ArrayList<>();
        final LimitChecks checks = checks(problems, true);
        checks.check(LimitChecks.Kind.FUNCTION_LOCALS, 50_001, 50_000, 17);

        assertAll(
                () -> assertThat(problems.getFirst().code()).isSameAs(WasmCodes.WEB_LIMIT_EXCEEDED_ERROR),
                () -> assertThat(problems.getFirst().message()).isEqualTo(
                        "module exceeds the web engine limit for number of function locals: 50001 > 50000"));
    }

    /**
     * Creates a checker that records immutable problems.
     *
     * @param problems destination list
     * @param asErrors whether excesses are errors
     * @return the configured checker
     */
    @NotNull
    private static LimitChecks checks(@NotNull final List<WasmProblem> problems, final boolean asErrors) {
        return new LimitChecks(
                (code, offset, arguments) -> problems.add(new WasmProblem(code, offset, arguments)),
                asErrors);
    }

    /**
     * Pairs a limit kind with its literal expected warning.
     *
     * @param kind measured kind
     * @param message complete expected message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LimitCase(@NotNull LimitChecks.Kind kind, @NotNull String message) {
    }
}

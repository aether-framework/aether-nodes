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

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import org.jetbrains.annotations.NotNull;

import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * Reports at most one JavaScript-interface limit problem for each measured limit kind.
 *
 * <p>Mirrors the labels and unsigned comparisons of {@code JsApiLimitChecker}; a limit kind or wording change in one is
 * applied to the other. Kinds are lookup-only and visited by the module driver in deterministic module order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LimitChecks {

    /**
     * Receives one fully bound limit excess in visiting order.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Reporter {

        /**
         * Records one warning or error problem.
         *
         * @param code AN0760 or AN0761
         * @param offset module-absolute offset of the first offending item
         * @param arguments complete template arguments other than the derived offset
         */
        void report(@NotNull final WasmCodes code,
                final int offset,
                @NotNull final List<Arg> arguments);
    }

    /**
     * Identifies the independently suppressed implementation-limit measurements.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * Encoded module bytes.
         */
        MODULE_SIZE("module size in bytes"),
        /**
         * Flattened defined types.
         */
        TYPES("number of types"),
        /**
         * Recursive type groups.
         */
        RECURSION_GROUPS("number of recursion groups"),
        /**
         * Types in one recursive group.
         */
        RECURSION_GROUP_SIZE("number of types in a recursion group"),
        /**
         * Fields in one structure type.
         */
        STRUCT_FIELDS("number of structure fields"),
        /**
         * Defined functions.
         */
        FUNCTIONS("number of defined functions"),
        /**
         * Module imports.
         */
        IMPORTS("number of imports"),
        /**
         * Module exports.
         */
        EXPORTS("number of exports"),
        /**
         * Defined globals.
         */
        GLOBALS("number of defined globals"),
        /**
         * Defined exception tags.
         */
        TAGS("number of defined tags"),
        /**
         * Data segments.
         */
        DATA_SEGMENTS("number of data segments"),
        /**
         * Imported and defined tables.
         */
        TABLES("number of tables"),
        /**
         * Minimum or maximum table entries.
         */
        TABLE_SIZE("table size"),
        /**
         * Entries in one table initialization.
         */
        TABLE_INITIALIZATION_ENTRIES("number of table initialization entries"),
        /**
         * Imported and defined memories.
         */
        MEMORIES("number of memories"),
        /**
         * Pages in a 32-bit memory.
         */
        MEMORY_PAGES_32("memory pages"),
        /**
         * Pages in a 64-bit memory.
         */
        MEMORY_PAGES_64("memory pages"),
        /**
         * Parameters in one function type.
         */
        FUNCTION_PARAMETERS("number of function parameters"),
        /**
         * Results in one function type.
         */
        FUNCTION_RESULTS("number of function results"),
        /**
         * Encoded bytes in one function body.
         */
        FUNCTION_BODY_SIZE("function body size in bytes"),
        /**
         * Parameters and declarations in one function.
         */
        FUNCTION_LOCALS("number of function locals"),
        /**
         * Operands encoded by one fixed-array constructor.
         */
        ARRAY_NEW_FIXED_OPERANDS("number of array.new_fixed operands");

        /**
         * Stable literal inserted into AN0760 or AN0761.
         */
        @NotNull
        private final String label;

        /**
         * Creates one independently suppressed limit kind.
         *
         * @param label stable diagnostic label
         */
        Kind(@NotNull final String label) {
            this.label = label;
        }

        /**
         * Returns the stable diagnostic label.
         *
         * @return the literal limit label
         */
        @NotNull
        String label() {
            return this.label;
        }
    }

    /**
     * Problem destination owned by the current module validation.
     */
    @NotNull
    private final Reporter reporter;

    /**
     * Whether implementation-limit excesses are errors rather than warnings.
     */
    private final boolean asErrors;

    /**
     * Kinds for which the first excess has already been reported.
     */
    @NotNull
    private final BitSet reported = new BitSet(Kind.values().length);

    /**
     * Creates one per-call limit accumulator.
     *
     * @param reporter problem destination
     * @param asErrors whether excesses use AN0761 rather than AN0760
     * @throws NullPointerException if {@code reporter} is {@code null}
     */
    LimitChecks(@NotNull final Reporter reporter, final boolean asErrors) {
        this.reporter = Objects.requireNonNull(reporter, "reporter");
        this.asErrors = asErrors;
    }

    /**
     * Reports the first unsigned excess of one kind.
     *
     * @param kind independently suppressed limit kind
     * @param actual raw unsigned measured value
     * @param maximum raw unsigned maximum
     * @param offset module-absolute byte offset of the offending item
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    void check(@NotNull final Kind kind, final long actual, final long maximum, final int offset) {
        Objects.requireNonNull(kind, "kind");
        if (Long.compareUnsigned(actual, maximum) <= 0 || this.reported.get(kind.ordinal())) {
            return;
        }
        this.reported.set(kind.ordinal());
        final WasmCodes code = this.asErrors
                ? WasmCodes.WEB_LIMIT_EXCEEDED_ERROR
                : WasmCodes.WEB_LIMIT_EXCEEDED;
        this.reporter.report(code, offset, List.of(
                Arg.text("limit", kind.label()),
                unsignedArg("actual", actual),
                unsignedArg("maximum", maximum)));
    }

    /**
     * Preserves unsigned values above {@link Long#MAX_VALUE} as decimal text.
     *
     * @param name template argument name
     * @param value raw unsigned value
     * @return numeric or unsigned-decimal argument
     */
    @NotNull
    private static Arg unsignedArg(@NotNull final String name, final long value) {
        return value < 0
                ? Arg.text(name, Long.toUnsignedString(value))
                : Arg.number(name, value);
    }
}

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
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Converts JavaScript API implementation-limit excesses into ordered diagnostics.
 *
 * <p>Its labels and unsigned comparisons mirror {@code LimitChecks}; a limit rule changed in one is changed in the
 * other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsApiLimitChecker {

    /**
     * Prevents construction of the stateless checker.
     */
    private JsApiLimitChecker() {
    }

    /**
     * Checks every supported module fact in stable diagnostic order.
     *
     * @param facts measured module facts
     * @param limits selected implementation-limit profile
     * @param asErrors whether excesses use error rather than warning diagnostics
     * @return an immutable ordered list of all excesses
     * @throws NullPointerException if {@code facts} or {@code limits} is {@code null}
     */
    @NotNull
    @Unmodifiable
    static List<Diagnostic> check(@NotNull final LimitFacts facts,
            @NotNull final WasmLimits limits,
            final boolean asErrors) {
        Objects.requireNonNull(facts, "facts");
        Objects.requireNonNull(limits, "limits");
        final List<Diagnostic> diagnostics = new ArrayList<>();
        add(diagnostics, asErrors, "module size in bytes", facts.moduleBytes(), limits.maxModuleBytes(), null);
        add(diagnostics, asErrors, "number of types", facts.types(), limits.maxTypes(), null);
        add(diagnostics, asErrors, "number of recursion groups", facts.recGroups(), limits.maxRecGroups(), null);
        addItems(diagnostics, asErrors, "number of types in a recursion group",
                facts.recGroupSizes(), limits.maxRecGroupSize());
        addItems(diagnostics, asErrors, "number of structure fields",
                facts.structFields(), limits.maxStructFields());
        add(diagnostics, asErrors, "number of defined functions",
                facts.definedFunctions(), limits.maxFunctions(), null);
        add(diagnostics, asErrors, "number of imports", facts.imports(), limits.maxImports(), null);
        add(diagnostics, asErrors, "number of exports", facts.exports(), limits.maxExports(), null);
        add(diagnostics, asErrors, "number of defined globals",
                facts.definedGlobals(), limits.maxGlobals(), null);
        add(diagnostics, asErrors, "number of defined tags", facts.definedTags(), limits.maxTags(), null);
        add(diagnostics, asErrors, "number of data segments",
                facts.dataSegments(), limits.maxDataSegments(), null);
        add(diagnostics, asErrors, "number of tables", facts.tables(), limits.maxTables(), null);
        addItems(diagnostics, asErrors, "table size", facts.tableSizes(), limits.maxTableSize());
        addItems(diagnostics, asErrors, "number of table initialization entries",
                facts.tableInitEntries(), limits.maxTableInitEntries());
        add(diagnostics, asErrors, "number of memories", facts.memories(), limits.maxMemories(), null);
        addItems(diagnostics, asErrors, "memory pages", facts.memoryPages32(), limits.maxMemoryPages32());
        addItems(diagnostics, asErrors, "memory pages", facts.memoryPages64(), limits.maxMemoryPages64());
        addItems(diagnostics, asErrors, "number of function parameters",
                facts.functionParams(), limits.maxParams());
        addItems(diagnostics, asErrors, "number of function results",
                facts.functionResults(), limits.maxResults());
        addItems(diagnostics, asErrors, "function body size in bytes",
                facts.bodySizes(), limits.maxFunctionBodyBytes());
        addItems(diagnostics, asErrors, "number of function locals",
                facts.functionLocals(), limits.maxLocals());
        addItems(diagnostics, asErrors, "number of array.new_fixed operands",
                facts.arrayNewFixedOperands(), limits.maxArrayNewFixed());
        return List.copyOf(diagnostics);
    }

    /**
     * Checks each item against one shared unsigned maximum.
     *
     * @param diagnostics destination diagnostics
     * @param asErrors whether to emit errors
     * @param label literal limit label
     * @param items subject-value pairs
     * @param maximum unsigned maximum
     */
    private static void addItems(@NotNull final List<Diagnostic> diagnostics,
            final boolean asErrors,
            @NotNull final String label,
            @NotNull final List<LimitFacts.Item> items,
            final long maximum) {
        for (final LimitFacts.Item item : items) {
            add(diagnostics, asErrors, label, item.value(), maximum, item.subject());
        }
    }

    /**
     * Appends one diagnostic when an unsigned value exceeds its maximum.
     *
     * @param diagnostics destination diagnostics
     * @param asErrors whether to emit an error
     * @param label literal limit label
     * @param actual raw unsigned actual value
     * @param maximum raw unsigned maximum value
     * @param subject optional note subject
     */
    private static void add(@NotNull final List<Diagnostic> diagnostics,
            final boolean asErrors,
            @NotNull final String label,
            final long actual,
            final long maximum,
            @Nullable final String subject) {
        if (Long.compareUnsigned(actual, maximum) <= 0) {
            return;
        }
        final WasmCodes code = asErrors
                ? WasmCodes.WEB_LIMIT_EXCEEDED_ERROR
                : WasmCodes.WEB_LIMIT_EXCEEDED;
        Diagnostic.Builder builder = Diagnostic.builder(code, code.template().bind(
                Arg.text("limit", label), unsignedArg("actual", actual), unsignedArg("maximum", maximum)));
        if (subject != null) {
            builder = builder.note("in " + subject);
        }
        diagnostics.add(builder.build());
    }

    /**
     * Preserves unsigned values above {@link Long#MAX_VALUE} as text.
     *
     * @param name template argument name
     * @param value raw unsigned value
     * @return numeric or unsigned-text argument
     */
    @NotNull
    private static Arg unsignedArg(@NotNull final String name, final long value) {
        return value < 0
                ? Arg.text(name, Long.toUnsignedString(value))
                : Arg.number(name, value);
    }
}

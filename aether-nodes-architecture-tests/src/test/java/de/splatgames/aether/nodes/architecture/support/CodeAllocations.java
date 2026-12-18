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

package de.splatgames.aether.nodes.architecture.support;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Defines the per-enum numeric sub-allocation inside the framework diagnostic-code space.
 *
 * <p>Ranges are inclusive and ordered by their first number. Introducing a framework code enum requires a row here.
 * Parse numbers 250 to 269 and pipeline number 504 remain unassigned by this table. Rows for
 * modules or source files that do not exist yet are inert. The static table is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeAllocation
 */
public final class CodeAllocations {

    /**
     * Common prefix of framework diagnostic enum binary names.
     */
    private static final String BINARY_PREFIX = "de.splatgames.aether.nodes.";

    /**
     * Common prefix of framework module artifact ids.
     */
    private static final String MODULE_PREFIX = "aether-nodes-";

    /**
     * Complete allocation table in ascending numeric order.
     */
    private static final List<CodeAllocation> ALLOCATIONS = createAllocations();

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private CodeAllocations() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the complete code-enum allocation table.
     *
     * @return immutable allocations in ascending first-number order
     */
    @NotNull
    public static @Unmodifiable List<CodeAllocation> all() {
        return ALLOCATIONS;
    }

    /**
     * Finds an allocation by exact enum binary name.
     *
     * @param binaryName fully qualified binary name to locate
     * @return matching allocation, or {@code null} when absent
     * @throws NullPointerException if {@code binaryName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static CodeAllocation find(@NotNull final String binaryName) {
        Objects.requireNonNull(binaryName, "binaryName");
        for (final CodeAllocation allocation : ALLOCATIONS) {
            if (allocation.binaryName().equals(binaryName)) {
                return allocation;
            }
        }
        return null;
    }

    /**
     * Constructs the immutable table from compact suffix declarations.
     *
     * @return complete allocation table
     */
    @NotNull
    private static List<CodeAllocation> createAllocations() {
        return List.of(
                allocation("source.resource.SourceCodes", "core", range(1, 99, "source")),
                allocation("lex.LexCodes", "core", range(100, 199, "lex")),
                allocation("parse.ParseCodes", "core",
                        range(200, 249, "parse"), range(270, 299, "parse")),
                allocation("syntax.SyntaxCodes", "core", range(300, 309, "syntax")),
                allocation("tree.TreeCodes", "core", range(310, 399, "tree")),
                allocation("preprocess.PreprocessCodes", "preprocess", range(400, 499, "preprocess")),
                allocation("pipeline.PipelineCodes", "core",
                        range(500, 503, "pipeline"), range(505, 519, "pipeline")),
                allocation("analysis.AnalysisCodes", "analysis", range(520, 549, "analysis")),
                allocation("ir.IrCodes", "ir", range(550, 599, "ir")),
                allocation("control.ControlCodes", "core", range(600, 619, "control")),
                allocation("runtime.RuntimeCodes", "runtime", range(620, 699, "runtime")),
                allocation("emit.EmitCodes", "emit", range(700, 719, "emit")),
                allocation("jvm.JvmCodes", "jvm", range(720, 749, "jvm")),
                allocation("wasm.WasmCodes", "wasm", range(750, 779, "wasm")),
                allocation("process.exec.ExecCodes", "process", range(780, 784, "process.exec")),
                allocation("process.toolchain.ToolchainCodes", "process",
                        range(785, 791, "process.toolchain")),
                allocation("process.isolation.IsolationCodes", "process",
                        range(792, 799, "process.isolation")),
                allocation("driver.DriverCodes", "driver", range(800, 889, "driver")),
                allocation("driver.report.ReportCodes", "driver", range(890, 899, "driver.report")),
                allocation("format.FormatCodes", "format", range(900, 919, "format")),
                allocation("json.JsonCodes", "json", range(920, 939, "json")),
                allocation("json.rpc.RpcCodes", "json", range(940, 949, "json.rpc")),
                allocation("ide.IdeCodes", "ide", range(950, 969, "ide")),
                allocation("lsp.LspCodes", "lsp", range(970, 989, "lsp")),
                allocation("lsp.convert.LspDiagnosticCodes", "lsp", range(990, 999, "lsp.convert")),
                allocation("kit.lines.KitLinesCodes", "kit-lines", range(1_000, 1_019, "kit.lines")),
                allocation("kit.config.KitConfigCodes", "kit-config", range(1_020, 1_059, "kit.config")),
                allocation("kit.jvmsig.KitJvmsigCodes", "kit-jvmsig", range(1_060, 1_099, "kit.jvmsig")),
                allocation("diagnostic.report.ReportingCodes", "core",
                        range(1_100, 1_199, "diagnostic.report")));
    }

    /**
     * Expands binary-name and module suffixes into one table entry.
     *
     * @param binarySuffix binary name below the framework package
     * @param moduleSuffix module artifact id below the common prefix
     * @param ranges one or more allocated ranges
     * @return immutable allocation entry
     */
    @NotNull
    private static CodeAllocation allocation(@NotNull final String binarySuffix,
                                             @NotNull final String moduleSuffix,
                                             @NotNull final CodeRange... ranges) {
        return new CodeAllocation(BINARY_PREFIX + binarySuffix, MODULE_PREFIX + moduleSuffix, List.of(ranges));
    }

    /**
     * Creates one inclusive numeric range.
     *
     * @param first inclusive first suffix
     * @param last inclusive last suffix
     * @param category human-readable category
     * @return validated range value
     */
    @NotNull
    private static CodeRange range(final int first, final int last, @NotNull final String category) {
        return new CodeRange(first, last, category);
    }
}

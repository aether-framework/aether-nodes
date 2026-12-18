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

package de.splatgames.aether.nodes.process.toolchain;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Selects exact no-op commands for feature probes from kind and parsed identity.
 *
 * <p>Compiler probes compile empty input rather than combining an option with {@code --version}, because several tools
 * report option errors but still exit successfully when version output short-circuits normal processing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FeatureProbes {

    /**
     * Textual LLVM IR that requires modern debug-record syntax, with LF line endings and a final LF.
     */
    @NotNull
    static final String DEBUG_RECORDS_IR = "define void @f(i32 %a) !dbg !4 {\n"
            + "  #dbg_value(i32 %a, !7, !DIExpression(), !8)\n"
            + "  ret void\n"
            + "}\n"
            + "\n"
            + "!llvm.dbg.cu = !{!0}\n"
            + "!llvm.module.flags = !{!2}\n"
            + "\n"
            + "!0 = distinct !DICompileUnit(language: DW_LANG_C11, file: !1, emissionKind: FullDebug)\n"
            + "!1 = !DIFile(filename: \"a.c\", directory: \"/\")\n"
            + "!2 = !{i32 2, !\"Debug Info Version\", i32 3}\n"
            + "!4 = distinct !DISubprogram(name: \"f\", scope: !1, file: !1, line: 1, type: !5, unit: !0, "
            + "spFlags: DISPFlagDefinition)\n"
            + "!5 = !DISubroutineType(types: !6)\n"
            + "!6 = !{null}\n"
            + "!7 = !DILocalVariable(name: \"a\", arg: 1, scope: !4, file: !1, line: 1, type: !9)\n"
            + "!8 = !DILocation(line: 1, scope: !4)\n"
            + "!9 = !DIBasicType(name: \"int\", size: 32, encoding: DW_ATE_signed)\n";

    /**
     * Prevents instantiation of the probe table.
     */
    private FeatureProbes() {
    }

    /**
     * Selects a command or parsed constant for one feature.
     *
     * @param kind installed tool kind
     * @param identity version-output identity
     * @param feature requested feature
     * @param llcWasm32 whether LLC version output listed wasm32
     * @return the applicable plan, or {@code null} when no meaningful probe exists
     */
    @Nullable
    @Contract(pure = true)
    static Plan plan(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity,
            @NotNull final ToolFeature feature,
            final boolean llcWasm32) {
        if (kind == ToolKind.CLANG_CL) {
            return null;
        }
        return switch (feature) {
            case SARIF_DIAGNOSTICS -> sarif(kind, identity);
            case GCC_JSON_DIAGNOSTICS -> gccJson(kind, identity);
            case RSP_QUOTING -> responseQuoting(kind, identity);
            case WASM32_TARGET -> wasm32(kind, identity, llcWasm32);
            case DEBUG_RECORDS -> debugRecords(kind, identity);
        };
    }

    /**
     * Selects compiler-specific SARIF syntax.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @return applicable command plan or {@code null}
     */
    @Nullable
    private static Plan sarif(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity) {
        if (isClangCompiler(kind, identity)) {
            return Plan.command(List.of("-fsyntax-only", "-fdiagnostics-format=sarif", "-x", "c", "-"), null);
        }
        if (isGnuCompiler(kind, identity)) {
            return Plan.command(List.of("-fsyntax-only", "-fdiagnostics-format=sarif-stderr", "-x", "c", "-"), null);
        }
        return null;
    }

    /**
     * Selects GCC's temporary JSON diagnostics format.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @return applicable command plan or {@code null}
     */
    @Nullable
    private static Plan gccJson(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity) {
        return isGnuCompiler(kind, identity)
                ? Plan.command(List.of("-fsyntax-only", "-fdiagnostics-format=json", "-x", "c", "-"), null)
                : null;
    }

    /**
     * Selects response-file quoting recognition commands.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @return applicable command plan or {@code null}
     */
    @Nullable
    private static Plan responseQuoting(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity) {
        if (isClangCompiler(kind, identity)) {
            return Plan.command(List.of("--rsp-quoting=posix", "-fsyntax-only", "-x", "c", "-"), null);
        }
        if (kind == ToolKind.LLD || kind == ToolKind.WASM_LD || kind == ToolKind.LLVM_AR) {
            return Plan.command(List.of("--rsp-quoting=posix", "--version"), null);
        }
        return null;
    }

    /**
     * Selects active or version-output-based WebAssembly backend checks.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @param llcWasm32 whether LLC listed its backend
     * @return applicable plan or {@code null}
     */
    @Nullable
    private static Plan wasm32(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity,
            final boolean llcWasm32) {
        if (isClangCompiler(kind, identity)) {
            return Plan.command(List.of("--target=wasm32-unknown-unknown", "-S", "-x", "c", "-", "-o", "-"), null);
        }
        if (kind == ToolKind.LLC) {
            return Plan.constant(llcWasm32);
        }
        if (kind == ToolKind.WASM_LD) {
            return Plan.constant(true);
        }
        return null;
    }

    /**
     * Selects debug-record parsing commands and their shared IR input.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @return applicable command plan or {@code null}
     */
    @Nullable
    private static Plan debugRecords(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity) {
        if (isClangCompiler(kind, identity)) {
            return Plan.command(
                    List.of("-Wno-override-module", "-x", "ir", "-", "-S", "-o", "-"), DEBUG_RECORDS_IR);
        }
        if (kind == ToolKind.LLC) {
            return Plan.command(List.of("-o", "-"), DEBUG_RECORDS_IR);
        }
        if (kind == ToolKind.OPT) {
            return Plan.command(List.of("-S", "-o", "-"), DEBUG_RECORDS_IR);
        }
        if (kind == ToolKind.LLVM_AS) {
            return Plan.command(List.of("-o", "-"), DEBUG_RECORDS_IR);
        }
        return null;
    }

    /**
     * Reports whether clang-style probes apply to the selected compiler kind and observed identity.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @return {@code true} for clang or CC reporting clang
     */
    @Contract(pure = true)
    private static boolean isClangCompiler(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity) {
        return (kind == ToolKind.CLANG || kind == ToolKind.CC) && identity == VersionOutput.Identity.CLANG;
    }

    /**
     * Reports whether GCC-style probes apply to the selected compiler kind and observed identity.
     *
     * @param kind installed kind
     * @param identity parsed compiler identity
     * @return {@code true} for GCC or CC reporting GCC
     */
    @Contract(pure = true)
    private static boolean isGnuCompiler(@NotNull final ToolKind kind,
            @NotNull final VersionOutput.Identity identity) {
        return (kind == ToolKind.GCC || kind == ToolKind.CC) && identity == VersionOutput.Identity.GNU;
    }

    /**
     * Describes either an executable probe or an answer derived from identifying output.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Plan {

        /**
         * Arguments after executable and configured prefix.
         */
        @NotNull
        private final @Unmodifiable List<String> arguments;

        /**
         * UTF-8 stdin text for a command, or {@code null} for immediate EOF.
         */
        @Nullable
        private final String stdin;

        /**
         * Parsed constant, or {@code null} when the command must run.
         */
        @Nullable
        private final Boolean constant;

        /**
         * Creates one immutable feature plan.
         *
         * @param arguments command arguments
         * @param stdin command input or {@code null}
         * @param constant derived answer or {@code null}
         */
        private Plan(@NotNull final List<String> arguments,
                @Nullable final String stdin,
                @Nullable final Boolean constant) {
            this.arguments = List.copyOf(arguments);
            this.stdin = stdin;
            this.constant = constant;
        }

        /**
         * Creates an executable feature probe.
         *
         * @param arguments exact arguments
         * @param stdin UTF-8 input or {@code null} for empty input
         * @return a new plan
         */
        @NotNull
        private static Plan command(@NotNull final List<String> arguments, @Nullable final String stdin) {
            return new Plan(arguments, stdin, null);
        }

        /**
         * Creates a feature answer already established by version output or tool identity.
         *
         * @param value supported value
         * @return a new plan without a command
         */
        @NotNull
        private static Plan constant(final boolean value) {
            return new Plan(List.of(), null, value);
        }

        /**
         * Reports whether an external command is needed.
         *
         * @return {@code true} for executable probes
         */
        @Contract(pure = true)
        boolean requiresRun() {
            return this.constant == null;
        }

        /**
         * Returns a derived answer when no command is needed.
         *
         * @return the parsed constant, or {@code null} for an executable probe
         */
        @Nullable
        @Contract(pure = true)
        Boolean constant() {
            return this.constant;
        }

        /**
         * Returns exact arguments after the installation prefix.
         *
         * @return immutable ordered arguments, empty for a constant
         */
        @NotNull
        @Contract(pure = true)
        @Unmodifiable
        List<String> arguments() {
            return this.arguments;
        }

        /**
         * Returns complete UTF-8 standard input for an executable probe.
         *
         * @return IR text, or {@code null} for immediate EOF or a constant
         */
        @Nullable
        @Contract(pure = true)
        String stdin() {
            return this.stdin;
        }
    }
}

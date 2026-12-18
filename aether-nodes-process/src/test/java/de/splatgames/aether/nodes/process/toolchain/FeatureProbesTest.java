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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests feature-probe applicability, commands and debug-record input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Feature probes")
class FeatureProbesTest {

    @Test
    @DisplayName("clang and GCC identities select their exact diagnostic commands")
    void selectsCompilerDiagnosticCommands() {
        final FeatureProbes.Plan clangSarif = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.CLANG, VersionOutput.Identity.CLANG, ToolFeature.SARIF_DIAGNOSTICS, false));
        final FeatureProbes.Plan gccSarif = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.GCC, VersionOutput.Identity.GNU, ToolFeature.SARIF_DIAGNOSTICS, false));
        final FeatureProbes.Plan gccJson = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.CC, VersionOutput.Identity.GNU, ToolFeature.GCC_JSON_DIAGNOSTICS, false));

        assertAll(
                () -> assertThat(clangSarif.arguments()).containsExactly(
                        "-fsyntax-only", "-fdiagnostics-format=sarif", "-x", "c", "-"),
                () -> assertThat(gccSarif.arguments()).containsExactly(
                        "-fsyntax-only", "-fdiagnostics-format=sarif-stderr", "-x", "c", "-"),
                () -> assertThat(gccJson.arguments()).containsExactly(
                        "-fsyntax-only", "-fdiagnostics-format=json", "-x", "c", "-"),
                () -> assertThat(FeatureProbes.plan(
                        ToolKind.GCC, VersionOutput.Identity.GNU, ToolFeature.RSP_QUOTING, false)).isNull(),
                () -> assertThat(FeatureProbes.plan(
                                ToolKind.CLANG_CL,
                                VersionOutput.Identity.CLANG,
                                ToolFeature.SARIF_DIAGNOSTICS,
                                false))
                        .isNull());
    }

    @Test
    @DisplayName("response quoting and wasm targets use commands that cannot short-circuit option validation")
    void selectsResponseAndTargetCommands() {
        final FeatureProbes.Plan compilerRsp = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.CLANG, VersionOutput.Identity.CLANG, ToolFeature.RSP_QUOTING, false));
        final FeatureProbes.Plan linkerRsp = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.LLD, VersionOutput.Identity.OTHER, ToolFeature.RSP_QUOTING, false));
        final FeatureProbes.Plan wasm = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.CC, VersionOutput.Identity.CLANG, ToolFeature.WASM32_TARGET, false));

        assertAll(
                () -> assertThat(compilerRsp.arguments())
                        .containsExactly("--rsp-quoting=posix", "-fsyntax-only", "-x", "c", "-"),
                () -> assertThat(linkerRsp.arguments()).containsExactly("--rsp-quoting=posix", "--version"),
                () -> assertThat(wasm.arguments()).containsExactly(
                        "--target=wasm32-unknown-unknown", "-S", "-x", "c", "-", "-o", "-"));
    }

    @Test
    @DisplayName("LLC and wasm-ld derive wasm support without another process")
    void derivesWasmSupport() {
        final FeatureProbes.Plan llcPresent = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.LLC, VersionOutput.Identity.OTHER, ToolFeature.WASM32_TARGET, true));
        final FeatureProbes.Plan llcAbsent = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.LLC, VersionOutput.Identity.OTHER, ToolFeature.WASM32_TARGET, false));
        final FeatureProbes.Plan linker = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.WASM_LD, VersionOutput.Identity.OTHER, ToolFeature.WASM32_TARGET, false));

        assertAll(
                () -> assertThat(llcPresent.requiresRun()).isFalse(),
                () -> assertThat(llcPresent.constant()).isTrue(),
                () -> assertThat(llcAbsent.constant()).isFalse(),
                () -> assertThat(linker.constant()).isTrue(),
                () -> assertThat(linker.arguments()).isEqualTo(List.of()));
    }

    @Test
    @DisplayName("debug-record probes carry the exact LLVM IR fixture")
    void selectsDebugRecordCommands() {
        final FeatureProbes.Plan clang = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.CLANG, VersionOutput.Identity.CLANG, ToolFeature.DEBUG_RECORDS, false));
        final FeatureProbes.Plan llc = Objects.requireNonNull(FeatureProbes.plan(
                ToolKind.LLC, VersionOutput.Identity.OTHER, ToolFeature.DEBUG_RECORDS, false));
        final String expected = "define void @f(i32 %a) !dbg !4 {\n"
                + "  #dbg_value(i32 %a, !7, !DIExpression(), !8)\n"
                + "  ret void\n"
                + "}\n\n"
                + "!llvm.dbg.cu = !{!0}\n"
                + "!llvm.module.flags = !{!2}\n\n"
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

        assertAll(
                () -> assertThat(clang.arguments())
                        .containsExactly("-Wno-override-module", "-x", "ir", "-", "-S", "-o", "-"),
                () -> assertThat(llc.arguments()).containsExactly("-o", "-"),
                () -> assertThat(clang.stdin()).isEqualTo(expected),
                () -> assertThat(llc.stdin()).isEqualTo(expected),
                () -> assertThat(FeatureProbes.DEBUG_RECORDS_IR).isEqualTo(expected));
    }

    @Test
    @DisplayName("unrelated and custom kinds have no feature probes")
    void rejectsInapplicablePairs() {
        for (final ToolFeature feature : ToolFeature.values()) {
            assertThat(FeatureProbes.plan(
                    ToolKind.custom("custom"), VersionOutput.Identity.OTHER, feature, false)).isNull();
        }
        assertThat(FeatureProbes.plan(
                ToolKind.AR, VersionOutput.Identity.OTHER, ToolFeature.DEBUG_RECORDS, false)).isNull();
        assertThat(FeatureProbes.plan(
                ToolKind.OPT, VersionOutput.Identity.OTHER, ToolFeature.SARIF_DIAGNOSTICS, false)).isNull();
    }
}

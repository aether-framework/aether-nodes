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

package de.splatgames.aether.nodes.process.toolchain.llvm;

import de.splatgames.aether.nodes.process.toolchain.ToolInstallation;
import de.splatgames.aether.nodes.process.toolchain.ToolInstallations;
import de.splatgames.aether.nodes.process.toolchain.ToolKind;
import de.splatgames.aether.nodes.process.toolchain.ToolVendor;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.file.Path;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies LLVM target values and bounded module-header parsing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LlvmTargetTest {

    /**
     * Clang 17 empty-module output on x86-64 Linux.
     */
    @NotNull
    private static final String CLANG_17 = """
            ; ModuleID = '-'
            source_filename = "-"
            target datalayout = "e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-f80:128-n8:16:32:64-S128"
            target triple = "x86_64-pc-linux-gnu"
            """;

    /**
     * Clang 21 empty-module output on x86-64 Linux.
     */
    @NotNull
    private static final String CLANG_21 = """
            ; ModuleID = '-'
            source_filename = "-"
            target datalayout = "e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-f80:128-n8:16:32:64-S128"
            target triple = "x86_64-pc-linux-gnu"
            """;

    /**
     * Clang 17 empty-module output for wasm32.
     */
    @NotNull
    private static final String WASM_32 = """
            ; ModuleID = '-'
            source_filename = "-"
            target datalayout = "e-m:e-p:32:32-p10:8:8-p20:8:8-i64:64-n32:64-S128-ni:1:10:20"
            target triple = "wasm32-unknown-unknown"
            """;

    @Test
    @DisplayName("renders one or two target header lines with line feeds")
    void rendersHeader() {
        final LlvmTarget complete = new LlvmTarget("x86_64-pc-linux-gnu", "e-m:e-i64:64");
        final LlvmTarget withoutLayout = new LlvmTarget("wasm32-unknown-unknown", "");

        assertThat(complete.header()).isEqualTo("""
                target datalayout = "e-m:e-i64:64"
                target triple = "x86_64-pc-linux-gnu"
                """);
        assertThat(withoutLayout.header()).isEqualTo("target triple = \"wasm32-unknown-unknown\"\n");
    }

    @ParameterizedTest(name = "rejects {0}")
    @MethodSource("invalidTriples")
    @DisplayName("rejects an unsafe or empty triple")
    void rejectsInvalidTriple(@NotNull final String triple) {
        assertThatIllegalArgumentException().isThrownBy(() -> new LlvmTarget(triple, "e"));
    }

    @ParameterizedTest(name = "rejects {0}")
    @MethodSource("invalidLayouts")
    @DisplayName("rejects an unsafe data layout")
    void rejectsInvalidLayout(@NotNull final String layout) {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new LlvmTarget("x86_64-pc-linux-gnu", layout));
    }

    @Test
    @DisplayName("rejects null record components")
    void rejectsNullComponents() {
        assertThatNullPointerException().isThrownBy(() -> new LlvmTarget(null, "")).withMessage("triple");
        assertThatNullPointerException().isThrownBy(() -> new LlvmTarget("x", null)).withMessage("dataLayout");
    }

    @Test
    @DisplayName("parses literal clang 17, clang 21 and wasm32 module headers")
    void parsesRealHeaders() {
        assertThat(LlvmTarget.parse(CLANG_17)).isEqualTo(new LlvmTarget(
                "x86_64-pc-linux-gnu",
                "e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-f80:128-n8:16:32:64-S128"));
        assertThat(LlvmTarget.parse(CLANG_21)).isEqualTo(new LlvmTarget(
                "x86_64-pc-linux-gnu",
                "e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-i128:128-f80:128-n8:16:32:64-S128"));
        assertThat(LlvmTarget.parse(WASM_32)).isEqualTo(new LlvmTarget(
                "wasm32-unknown-unknown",
                "e-m:e-p:32:32-p10:8:8-p20:8:8-i64:64-n32:64-S128-ni:1:10:20"));
    }

    @Test
    @DisplayName("parses CRLF with the triple before the optional layout")
    void parsesCrLfAndReorderedLines() {
        final String module = "target triple = \"x86_64-pc-linux-gnu\"  \r\n"
                + "target datalayout = \"e-m:e\"\r\n";

        assertThat(LlvmTarget.parse(module)).isEqualTo(new LlvmTarget("x86_64-pc-linux-gnu", "e-m:e"));
    }

    @Test
    @DisplayName("uses an empty layout when no layout declaration exists")
    void acceptsMissingLayout() {
        assertThat(LlvmTarget.parse("target triple = \"x86_64-pc-linux-gnu\"\r"))
                .isEqualTo(new LlvmTarget("x86_64-pc-linux-gnu", ""));
    }

    @Test
    @DisplayName("rejects malformed, absent, late and over-limit target declarations")
    void rejectsUnusableHeaders() {
        final String escaped = "target triple = \"a\\\\22b\"\n";
        final String afterDefinition = "define i32 @main() {\n}\ntarget triple = \"x\"\n";
        final String afterLimit = "; comment\n".repeat(64) + "target triple = \"x\"\n";

        assertThat(LlvmTarget.parse(escaped)).isNull();
        assertThat(LlvmTarget.parse("source_filename = \"-\"\n")).isNull();
        assertThat(LlvmTarget.parse(afterDefinition)).isNull();
        assertThat(LlvmTarget.parse(afterLimit)).isNull();
        assertThat(LlvmTarget.parse("target triple = \"unterminated\n")).isNull();
    }

    @Test
    @DisplayName("record equality and text include both short values")
    void hasRecordValueSemantics() {
        final LlvmTarget first = new LlvmTarget("x", "e");
        final LlvmTarget second = new LlvmTarget("x", "e");

        assertThat(first).isEqualTo(second).hasSameHashCodeAs(second);
        assertThat(first.toString()).isEqualTo("LlvmTarget[triple=x, dataLayout=e]");
    }

    @ParameterizedTest(name = "rejects request {0}")
    @MethodSource("invalidRequests")
    @DisplayName("returns null for unsafe requested triples without starting clang")
    void rejectsInvalidRequestedTriple(@NotNull final String requested) {
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("/does/not/exist/clang"));

        assertThat(LlvmTarget.probe(clang, requested)).isNull();
    }

    @Test
    @DisplayName("returns null for non-clang and clang-cl installations without starting them")
    void rejectsNonClangDrivers() {
        final ToolInstallation gcc = ToolInstallations.of(
                ToolKind.GCC, ToolVendor.GNU, Path.of("/does/not/exist/gcc"));
        final ToolInstallation clangCl = ToolInstallations.of(
                ToolKind.CLANG_CL, ToolVendor.UPSTREAM_LLVM, Path.of("/does/not/exist/clang-cl"));

        assertThat(LlvmTarget.probe(gcc, null)).isNull();
        assertThat(LlvmTarget.probe(clangCl, "x86_64-pc-windows-msvc")).isNull();
    }

    @Test
    @DisplayName("rejects null probe arguments")
    void rejectsNullProbeArguments() {
        final ToolInstallation clang = ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("/does/not/exist/clang"));

        assertThatNullPointerException().isThrownBy(() -> LlvmTarget.probe(null, null)).withMessage("clang");
        assertThatNullPointerException().isThrownBy(() -> LlvmTarget.probe(clang, null, null))
                .withMessage("cancellation");
    }

    /**
     * Supplies invalid record triples.
     *
     * @return unsafe and empty values
     */
    @NotNull
    private static Stream<String> invalidTriples() {
        return Stream.of("", "a\"b", "a\\b", "a\nb", "a\rb", "a\u0000b", "a\u007fb");
    }

    /**
     * Supplies invalid record layouts.
     *
     * @return unsafe values
     */
    @NotNull
    private static Stream<String> invalidLayouts() {
        return Stream.of("a\"b", "a\\b", "a\nb", "a\rb", "a\u0000b", "a\u007fb");
    }

    /**
     * Supplies requested triples rejected before process launch.
     *
     * @return invalid request spellings
     */
    @NotNull
    private static Stream<String> invalidRequests() {
        return Stream.of("", "a".repeat(129), "-o/tmp/x", "x y", "x=y", "é");
    }
}

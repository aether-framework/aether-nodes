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

import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests bounded external-tool version parsing and values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ToolVersion")
class ToolVersionTest {

    @Test
    @DisplayName("parses distributor-labelled clang versions and targets")
    void parsesClang() {
        final String output = """
                Debian clang version 17.0.6 (++20231208085813+6009708b4367-1~exp1)
                Target: x86_64-pc-linux-gnu
                Thread model: posix
                """;
        final VersionOutput parsed = VersionOutput.parse(ToolKind.CLANG, output);
        final ToolVersion version = parsed.version();

        assertAll(
                () -> assertThat(version).isNotNull(),
                () -> assertThat(version.vendor()).isEqualTo(ToolVendor.UPSTREAM_LLVM),
                () -> assertThat(version.vendorLabel()).isEqualTo("Debian"),
                () -> assertThat(version.number()).isEqualTo("17.0.6"),
                () -> assertThat(version.llvmMajor()).isEqualTo(OptionalInt.of(17)),
                () -> assertThat(version.versionLine()).isEqualTo(
                        "Debian clang version 17.0.6 (++20231208085813+6009708b4367-1~exp1)"),
                () -> assertThat(parsed.defaultTarget()).isEqualTo("x86_64-pc-linux-gnu"));
    }

    @Test
    @DisplayName("parses clang-cl output and Windows CRLF targets")
    void parsesClangCl() {
        final VersionOutput parsed = VersionOutput.parse(
                ToolKind.CLANG_CL,
                "Debian clang version 21.1.8\r\nTarget: x86_64-pc-windows-msvc\r\n");

        assertThat(parsed.version()).isNotNull().extracting(ToolVersion::number).isEqualTo("21.1.8");
        assertThat(parsed.defaultTarget()).isEqualTo("x86_64-pc-windows-msvc");
    }

    @Test
    @DisplayName("parses version, distributor and target from GCC verbose stderr")
    void parsesGccVerboseOutput() {
        final String output = """
                Using built-in specs.
                COLLECT_GCC=gcc
                Target: x86_64-linux-gnu
                Configured with: ../src/configure
                gcc version 12.2.0 (Debian 12.2.0-14+deb12u1)\s
                """;
        final VersionOutput parsed = VersionOutput.parse(ToolKind.GCC, output);
        final ToolVersion version = parsed.version();

        assertAll(
                () -> assertThat(version.vendor()).isEqualTo(ToolVendor.GNU),
                () -> assertThat(version.vendorLabel()).isEqualTo("Debian 12.2.0-14+deb12u1"),
                () -> assertThat(version.number()).isEqualTo("12.2.0"),
                () -> assertThat(version.llvmMajor()).isEmpty(),
                () -> assertThat(version.versionLine())
                        .isEqualTo("gcc version 12.2.0 (Debian 12.2.0-14+deb12u1)"),
                () -> assertThat(parsed.defaultTarget()).isEqualTo("x86_64-linux-gnu"));
    }

    @Test
    @DisplayName("parses LLVM utility versions after an informational header")
    void parsesLlvmUtilities() {
        final String output = """
                LLVM (http://llvm.org/):
                  LLVM version 17.0.6
                  Optimized build.
                  Default target: x86_64-pc-linux-gnu

                  Registered Targets:
                    x86        - 32-bit X86
                    wasm32     - WebAssembly 32-bit
                """;
        final VersionOutput llc = VersionOutput.parse(ToolKind.LLC, output);
        final ToolVersion assembler = ToolVersion.parse(ToolKind.LLVM_AS, "Debian LLVM version 21.1.8");

        assertAll(
                () -> assertThat(llc.version().vendorLabel()).isEmpty(),
                () -> assertThat(llc.version().number()).isEqualTo("17.0.6"),
                () -> assertThat(llc.defaultTarget()).isEqualTo("x86_64-pc-linux-gnu"),
                () -> assertThat(llc.wasm32()).isTrue(),
                () -> assertThat(assembler.vendorLabel()).isEqualTo("Debian"),
                () -> assertThat(assembler.number()).isEqualTo("21.1.8"));
    }

    @Test
    @DisplayName("parses linker, Binaryen, wasm-tools and archive formats")
    void parsesOtherBuiltIns() {
        final ToolVersion lld = ToolVersion.parse(
                ToolKind.LLD, "Debian LLD 17.0.6 (compatible with GNU linkers)");
        final ToolVersion wasmLd = ToolVersion.parse(ToolKind.WASM_LD, "Debian LLD 21.1.8");
        final ToolVersion binaryen108 = ToolVersion.parse(ToolKind.WASM_OPT, "wasm-opt version 108");
        final ToolVersion binaryen = ToolVersion.parse(
                ToolKind.WASM_OPT, "wasm-opt version 116 (version_116)");
        final ToolVersion wasmTools = ToolVersion.parse(
                ToolKind.WASM_TOOLS, "wasm-tools 1.219.1 (abcdef123 2024-10-01)");
        final ToolVersion ar = ToolVersion.parse(
                ToolKind.AR, "GNU ar (GNU Binutils for Debian) 2.40");
        final ToolVersion llvmAr = ToolVersion.parse(ToolKind.AR, "Debian LLVM version 17.0.6");

        assertAll(
                () -> assertThat(lld.vendor()).isEqualTo(ToolVendor.UPSTREAM_LLVM),
                () -> assertThat(lld.vendorLabel()).isEqualTo("Debian"),
                () -> assertThat(lld.number()).isEqualTo("17.0.6"),
                () -> assertThat(wasmLd.number()).isEqualTo("21.1.8"),
                () -> assertThat(binaryen108.number()).isEqualTo("108.0.0"),
                () -> assertThat(binaryen.vendor()).isEqualTo(ToolVendor.BINARYEN),
                () -> assertThat(binaryen.number()).isEqualTo("116.0.0"),
                () -> assertThat(wasmTools.vendor()).isEqualTo(ToolVendor.OTHER),
                () -> assertThat(wasmTools.number()).isEqualTo("1.219.1"),
                () -> assertThat(ar.vendor()).isEqualTo(ToolVendor.GNU),
                () -> assertThat(ar.vendorLabel()).isEqualTo("GNU Binutils for Debian"),
                () -> assertThat(ar.number()).isEqualTo("2.40.0"),
                () -> assertThat(llvmAr.vendor()).isEqualTo(ToolVendor.UPSTREAM_LLVM),
                () -> assertThat(llvmAr.number()).isEqualTo("17.0.6"));
    }

    @Test
    @DisplayName("parses common upstream clang labels and omitted components")
    void parsesClangVariants() {
        final ToolVersion ubuntu = ToolVersion.parse(
                ToolKind.CLANG, "Ubuntu clang version 14.0.0-1ubuntu1.1");
        final ToolVersion homebrew = ToolVersion.parse(ToolKind.CLANG, "Homebrew clang version 19.1.7");
        final ToolVersion unlabelled = ToolVersion.parse(ToolKind.CLANG, "clang version 17");
        final ToolVersion development = ToolVersion.parse(
                ToolKind.CLANG, "clang version 20.0.0git (https://github.com/llvm/llvm-project abc)");
        final ToolVersion android = ToolVersion.parse(
                ToolKind.CLANG,
                "Android (11349228, +pgo, based on r487747e) clang version 17.0.2 (https://android.googlesource.com)");

        assertAll(
                () -> assertThat(ubuntu.vendorLabel()).isEqualTo("Ubuntu"),
                () -> assertThat(homebrew.vendorLabel()).isEqualTo("Homebrew"),
                () -> assertThat(unlabelled.number()).isEqualTo("17.0.0"),
                () -> assertThat(development.number()).isEqualTo("20.0.0"),
                () -> assertThat(android.vendorLabel())
                        .isEqualTo("Android (11349228, +pgo, based on r487747e)"));
    }

    @Test
    @DisplayName("maps only exact maintained Apple build families")
    void mapsAppleBuilds() {
        final ToolVersion apple15 = ToolVersion.parse(
                ToolKind.CLANG, "Apple clang version 15.0.0 (clang-1500.3.9.4)");
        final ToolVersion apple16 = ToolVersion.parse(
                ToolKind.CLANG, "Apple clang version 16.0.0 (clang-1600.0.26.3)");
        final ToolVersion apple17 = ToolVersion.parse(
                ToolKind.CLANG, "Apple clang version 17.0.0 (clang-1700.0.13.3)");
        final ToolVersion unknown = ToolVersion.parse(
                ToolKind.CLANG, "Apple clang version 17.0.0 (clang-1800.0.1)");
        final ToolVersion old = ToolVersion.parse(
                ToolKind.CLANG, "Apple LLVM version 10.0.1 (clang-1001.0.46.4)");

        assertAll(
                () -> assertThat(apple15.llvmMajor()).isEqualTo(OptionalInt.of(16)),
                () -> assertThat(apple16.llvmMajor()).isEqualTo(OptionalInt.of(17)),
                () -> assertThat(apple17.llvmMajor()).isEqualTo(OptionalInt.of(19)),
                () -> assertThat(unknown.llvmMajor()).isEmpty(),
                () -> assertThat(old.vendor()).isEqualTo(ToolVendor.APPLE),
                () -> assertThat(old.vendorLabel()).isEqualTo("Apple"),
                () -> assertThat(old.number()).isEqualTo("10.0.1"),
                () -> assertThat(old.llvmMajor()).isEmpty());
    }

    @Test
    @DisplayName("enforces requested compiler identity while CC accepts either family")
    void enforcesCompilerIdentity() {
        final String clang = "Apple clang version 15.0.0 (clang-1500.3.9.4)";
        final String gcc = "gcc version 12.2.0 (Debian)";

        assertAll(
                () -> assertThat(ToolVersion.parse(ToolKind.GCC, clang)).isNull(),
                () -> assertThat(ToolVersion.parse(ToolKind.CLANG, gcc)).isNull(),
                () -> assertThat(ToolVersion.parse(ToolKind.CC, clang)).isNotNull(),
                () -> assertThat(ToolVersion.parse(ToolKind.CC, gcc)).isNotNull());
    }

    @Test
    @DisplayName("custom kinds inspect only the first non-blank line")
    void parsesCustomTools() {
        final ToolKind custom = ToolKind.custom("mytool");

        assertThat(ToolVersion.parse(custom, "\nmytool 3.4\nother 9.9")).satisfies(version -> {
            assertThat(version.vendor()).isEqualTo(ToolVendor.OTHER);
            assertThat(version.number()).isEqualTo("3.4.0");
        });
        assertThat(ToolVersion.parse(custom, "mytool release\nversion 3.4")).isNull();
    }

    @Test
    @DisplayName("malformed and localised version text remains unrecognised")
    void rejectsUnrecognisedText() {
        assertAll(
                () -> assertThat(ToolVersion.parse(ToolKind.CLANG, "clang version 1234567890.0.0")).isNull(),
                () -> assertThat(ToolVersion.parse(ToolKind.GCC, "gcc-Version 12.2.0")).isNull(),
                () -> assertThat(ToolVersion.parse(ToolKind.CLANG, "no version here")).isNull());
    }

    @Test
    @DisplayName("bounds parsing to the captured output prefix")
    void boundsParsingToCapturedOutputPrefix() {
        final String first = " ".repeat(65_536) + "clang version 17.0.0";
        final String second = " ".repeat(131_072) + "clang version 17.0.0";

        assertAll(
                () -> assertThat(ToolVersion.parse(ToolKind.CLANG, first)).isNull(),
                () -> assertThat(ToolVersion.parse(ToolKind.CLANG, second)).isNull());
    }

    @Test
    @DisplayName("custom versions skip numeric tool-name fragments and reject overlong first numbers")
    void parsesCustomVersionTokens() {
        final ToolVersion mingw = ToolVersion.parse(
                ToolKind.custom("x86_64-w64-mingw32-gcc"), "x86_64-w64-mingw32-gcc (GCC) 13.1.0");
        final ToolVersion versionedName = ToolVersion.parse(
                ToolKind.custom("gcc-12"), "gcc-12 (Debian 12.2.0-14+deb12u1) 12.2.0");

        assertAll(
                () -> assertThat(mingw).isNotNull().extracting(ToolVersion::number).isEqualTo("13.1.0"),
                () -> assertThat(versionedName).isNotNull().extracting(ToolVersion::number).isEqualTo("12.2.0"),
                () -> assertThat(ToolVersion.parse(ToolKind.custom("mytool"), "mytool 12345678901")).isNull());
    }

    @Test
    @DisplayName("parses GNU ar distributor suffixes and the first GCC parenthesis pair")
    void parsesDistributorSuffixesAndFirstParenthesisPair() {
        final ToolVersion rhelAr = ToolVersion.parse(ToolKind.AR, "GNU ar version 2.35.2-43.el9");
        final ToolVersion snapshotAr = ToolVersion.parse(
                ToolKind.AR, "GNU ar (GNU Binutils) 2.41.50.20231019");
        final ToolVersion gcc = ToolVersion.parse(
                ToolKind.GCC, "gcc version 13.2.1 20231011 (Red Hat 13.2.1-4) (GCC)");

        assertAll(
                () -> assertThat(rhelAr).isNotNull().extracting(ToolVersion::number).isEqualTo("2.35.2"),
                () -> assertThat(snapshotAr).isNotNull().extracting(ToolVersion::number).isEqualTo("2.41.50"),
                () -> assertThat(gcc).isNotNull().extracting(ToolVersion::vendorLabel).isEqualTo("Red Hat 13.2.1-4"));
    }

    @Test
    @DisplayName("does not recognise a quoted clang phrase in GCC configuration text")
    void rejectsQuotedClangPhraseBeforeGccVersion() {
        final ToolVersion version = ToolVersion.parse(
                ToolKind.CC,
                """
                        Using built-in specs.
                        Configured with: ../configure --with-pkgversion='not clang version 3' x
                        gcc version 12.2.0 (X)
                        """);

        assertThat(version).isNotNull().satisfies(parsed -> {
            assertThat(parsed.vendor()).isEqualTo(ToolVendor.GNU);
            assertThat(parsed.number()).isEqualTo("12.2.0");
        });
    }

    @Test
    @DisplayName("retained lines are bounded without splitting a surrogate pair")
    void truncatesRetainedLines() {
        final String ordinary = "clang version 17.0.0 " + "x".repeat(300);
        final String highAtBoundary = "clang version 17.0.0 "
                + "x".repeat(234)
                + "😀"
                + "tail";
        final ToolVersion ordinaryVersion = ToolVersion.parse(ToolKind.CLANG, ordinary);
        final ToolVersion surrogateVersion = ToolVersion.parse(ToolKind.CLANG, highAtBoundary);
        final ToolVersion nulVersion = ToolVersion.parse(ToolKind.CLANG, "clang version 17.0.0\0tail");

        assertAll(
                () -> assertThat(ordinaryVersion.versionLine()).hasSize(256),
                () -> assertThat(surrogateVersion.versionLine()).hasSize(255).doesNotEndWith("\uD83D"),
                () -> assertThat(nulVersion.versionLine()).contains("\0"));
    }

    @Test
    @DisplayName("constructor validates nulls, ranges and bounded single-line text")
    void validatesComponents() {
        final OptionalInt empty = OptionalInt.empty();

        assertThatNullPointerException()
                .isThrownBy(() -> new ToolVersion(null, "", 1, 2, 3, empty, "v"));
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, null, 1, 2, 3, empty, "v"));
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "", 1, 2, 3, null, "v"));
        assertThatNullPointerException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "", 1, 2, 3, empty, null));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "", -1, 0, 0, empty, "v"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "", 0, -1, 0, empty, "v"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "", 0, 0, -1, empty, "v"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(
                        ToolVendor.OTHER, "", 0, 0, 0, OptionalInt.of(-1), "v"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "x".repeat(257), 1, 0, 0, empty, "v"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "label\r2", 1, 0, 0, empty, "v"));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ToolVersion(ToolVendor.OTHER, "", 1, 0, 0, empty, "v\n2"));
        assertThat(new ToolVersion(ToolVendor.OTHER, "", Integer.MAX_VALUE, 2, 3, empty, "v").number())
                .isEqualTo("2147483647.2.3");
    }

    @Test
    @DisplayName("parse rejects absent arguments")
    void rejectsNullParseArguments() {
        assertThatNullPointerException().isThrownBy(() -> ToolVersion.parse(null, ""));
        assertThatNullPointerException().isThrownBy(() -> ToolVersion.parse(ToolKind.CLANG, null));
    }
}

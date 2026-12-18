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

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies pure response-file planning at command and single-argument boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ResponseFilesTest {

    @Test
    @DisplayName("keeps exactly eight thousand quoted units direct and moves eight thousand one")
    void appliesCommandLengthBoundary() {
        final Invocation direct = Invocation.builder(compiler()).arguments("x".repeat(8_000)).build();
        final Invocation response = Invocation.builder(compiler()).arguments("x".repeat(8_001)).build();

        assertThat(ResponseFiles.plan(OsFamily.LINUX, direct))
                .isEqualTo(new ResponseFiles.Plan(direct.arguments(), null));
        assertThat(ResponseFiles.plan(OsFamily.LINUX, response).arguments())
                .containsExactly("@arguments.rsp");
        assertThat(ResponseFiles.plan(OsFamily.LINUX, response).responseFileText())
                .isEqualTo("\"" + "x".repeat(8_001) + "\"\n");
    }

    @Test
    @DisplayName("the quoted-command threshold triggers before the single-argument byte threshold")
    void appliesEarlierCommandThreshold() {
        final Invocation atByteLimit = Invocation.builder(compiler()).arguments("é".repeat(16_000)).build();
        final Invocation overByteLimit = Invocation.builder(compiler()).arguments("é".repeat(16_001)).build();

        assertThat(ResponseFiles.plan(OsFamily.LINUX, atByteLimit).responseFileText()).isNotNull();
        assertThat(ResponseFiles.plan(OsFamily.LINUX, overByteLimit).responseFileText()).isNotNull();
    }

    @Test
    @DisplayName("empty, at-leading and unpaired-surrogate arguments keep the direct command")
    void keepsUnrepresentableArgumentsDirect() {
        final String longArgument = "x".repeat(8_001);
        final Invocation empty = Invocation.builder(compiler()).arguments(longArgument, "").build();
        final Invocation nested = Invocation.builder(compiler()).arguments(longArgument, "@nested").build();
        final Invocation surrogate = Invocation.builder(compiler()).arguments(longArgument, "bad\uD800value").build();

        assertThat(ResponseFiles.plan(OsFamily.LINUX, empty).responseFileText()).isNull();
        assertThat(ResponseFiles.plan(OsFamily.LINUX, nested).responseFileText()).isNull();
        assertThat(ResponseFiles.plan(OsFamily.LINUX, surrogate).responseFileText()).isNull();
    }

    @Test
    @DisplayName("writes only invocation arguments and preserves installation prefix arguments")
    void keepsPrefixArgumentsOutsideResponseFile() {
        final ToolInstallation installation = ToolInstallations.of(
                ToolKind.GCC,
                ToolVendor.GNU,
                Path.of("ccache"),
                List.of("gcc", "-m32"));
        final Invocation invocation = Invocation.builder(installation)
                .arguments("-DNAME=a b \"q\" \\ x", "y".repeat(8_001))
                .build();

        final ResponseFiles.Plan plan = ResponseFiles.plan(OsFamily.LINUX, invocation);

        assertThat(plan.arguments()).containsExactly("@arguments.rsp");
        assertThat(plan.responseFileText()).isEqualTo(
                "\"-DNAME=a b \\\"q\\\" \\\\ x\"\n\"" + "y".repeat(8_001) + "\"\n");
        assertThat(installation.command(plan.arguments()).arguments())
                .containsExactly("gcc", "-m32", "@arguments.rsp");
    }

    @Test
    @DisplayName("Windows adds POSIX response quoting only for a proven feature")
    void addsWindowsQuotingOption() {
        final ToolInstallation capable = ToolInstallations.of(
                ToolKind.CLANG,
                ToolVendor.UPSTREAM_LLVM,
                Path.of("clang"),
                ToolFeature.RSP_QUOTING);
        final Invocation invocation = Invocation.builder(capable).arguments("x".repeat(8_001)).build();

        assertThat(ResponseFiles.plan(OsFamily.WINDOWS, invocation).arguments())
                .containsExactly("--rsp-quoting=posix", "@arguments.rsp");
        assertThat(ResponseFiles.plan(OsFamily.LINUX, invocation).arguments())
                .containsExactly("@arguments.rsp");
    }

    @Test
    @DisplayName("explicitly disabling response files keeps an oversized command direct")
    void respectsDisabledResponseFiles() {
        final Invocation invocation = Invocation.builder(compiler())
                .arguments("x".repeat(8_001))
                .responseFiles(false)
                .build();

        assertThat(ResponseFiles.plan(OsFamily.WINDOWS, invocation))
                .isEqualTo(new ResponseFiles.Plan(invocation.arguments(), null));
    }

    @Test
    @DisplayName("rejects null planning inputs")
    void rejectsNullInputs() {
        final Invocation invocation = Invocation.builder(compiler()).build();

        assertThatNullPointerException().isThrownBy(() -> ResponseFiles.plan(null, invocation));
        assertThatNullPointerException().isThrownBy(() -> ResponseFiles.plan(OsFamily.LINUX, null));
    }

    /**
     * Creates a compiler fixture with automatic response files enabled.
     *
     * @return immutable installation fixture
     */
    @NotNull
    private static ToolInstallation compiler() {
        return ToolInstallations.of(
                ToolKind.CLANG, ToolVendor.UPSTREAM_LLVM, Path.of("clang"));
    }
}

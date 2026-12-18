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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests deterministic tool candidate enumeration without launching processes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("Tool discovery enumeration")
class DiscoveryTest {

    @Test
    @DisplayName("configured path is exclusive even when missing")
    void configuredIsExclusive(@TempDir @NotNull final Path temporary) {
        final Path missing = temporary.resolve("missing-clang");
        final Discovery discovery = discovery(
                OsFamily.LINUX,
                Map.of("PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(ToolKind.CLANG, missing), Cancellation.NONE);

        assertThat(candidates).singleElement().satisfies(candidate -> {
            assertThat(candidate.path()).isEqualTo(missing.toAbsolutePath());
            assertThat(candidate.source()).isEqualTo("configured");
            assertThat(candidate.reason()).isEqualTo("not found");
        });
    }

    @Test
    @DisplayName("versioned names sort numerically within a directory and exclude related clang names")
    void sortsVersionedNames(@TempDir @NotNull final Path temporary) throws IOException {
        executable(temporary.resolve(tool("clang")));
        executable(temporary.resolve(tool("clang-9")));
        executable(temporary.resolve(tool("clang-17")));
        executable(temporary.resolve(tool("clang-100")));
        executable(temporary.resolve(tool("clang-cl-21")));
        executable(temporary.resolve(tool("clang-cpp-17")));
        final Discovery discovery = discovery(
                OsFamily.current(),
                Map.of("PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(candidate -> candidate.path().getFileName().toString())
                .containsExactly(tool("clang-100"), tool("clang-17"), tool("clang-9"), tool("clang"));
    }

    @Test
    @DisplayName("path directory order takes precedence over a later higher version")
    void preservesDirectoryOrder(@TempDir @NotNull final Path temporary) throws IOException {
        final Path first = Files.createDirectory(temporary.resolve("first"));
        final Path second = Files.createDirectory(temporary.resolve("second"));
        executable(first.resolve(tool("clang-17")));
        executable(second.resolve(tool("clang-21")));
        final Discovery discovery = discovery(
                OsFamily.current(),
                Map.of("PATH", first + File.pathSeparator + second),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(Discovery.Candidate::path)
                .containsExactly(first.resolve(tool("clang-17")), second.resolve(tool("clang-21")));
    }

    @Test
    @DisplayName("CC command variable precedes path and retains prefix arguments")
    void readsCompilerCommandVariable(@TempDir @NotNull final Path temporary) throws IOException {
        final Path wrapper = executable(temporary.resolve(tool("wrapper")));
        executable(temporary.resolve(tool("clang")));
        final Discovery discovery = discovery(
                OsFamily.current(),
                Map.of("PATH", temporary.toString(), "CC", "wrapper gcc -m32"),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(), Cancellation.NONE);

        assertThat(candidates.getFirst().path()).isEqualTo(wrapper);
        assertThat(candidates.getFirst().source()).isEqualTo("env CC");
        assertThat(candidates.getFirst().prefix()).containsExactly("gcc", "-m32");
        assertThat(candidates.get(1).path()).isEqualTo(temporary.resolve(tool("clang")));
    }

    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "Windows has no execute permission to skip a file for")
    @DisplayName("bare command variables skip an unusable path entry and resolve a later executable")
    void resolvesLaterExecutableForCommandVariable(@TempDir @NotNull final Path temporary) throws IOException {
        final Path first = Files.createDirectory(temporary.resolve("first"));
        final Path second = Files.createDirectory(temporary.resolve("second"));
        Files.createFile(first.resolve("gcc"));
        final Path executable = executable(second.resolve("gcc"));
        final Discovery discovery = discovery(
                OsFamily.LINUX,
                Map.of("PATH", first + ":" + second, "CC", "gcc -m32"),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.GCC, Map.of(), Cancellation.NONE);

        assertThat(candidates.getFirst().path()).isEqualTo(executable);
        assertThat(candidates.getFirst().source()).isEqualTo("env CC");
        assertThat(candidates.getFirst().prefix()).containsExactly("-m32");
    }

    @Test
    @DisplayName("blank and unterminated CC values produce stable reasons")
    void reportsMalformedCompilerVariables() {
        final KnownLocations nowhere = KnownLocations.of(List.of(), List.of());
        final Discovery blank = discovery(OsFamily.LINUX, Map.of("CC", "  "), nowhere);
        final Discovery unterminated = discovery(OsFamily.LINUX, Map.of("CC", "\"gcc"), nowhere);

        assertThat(blank.candidates(ToolKind.CC, Map.of(), Cancellation.NONE))
                .extracting(Discovery.Candidate::reason)
                .containsExactly("CC is empty");
        assertThat(unterminated.candidates(ToolKind.CC, Map.of(), Cancellation.NONE))
                .extracting(Discovery.Candidate::reason)
                .containsExactly("CC has an unterminated quote");
    }

    @Test
    @DisplayName("LLVM roots precede path and known locations in documented order")
    void ordersDirectorySources(@TempDir @NotNull final Path temporary) throws IOException {
        final Path configBin = binWith(temporary.resolve("config"), tool("clang"));
        final Path home = binWith(temporary.resolve("home"), tool("clang"));
        final Path root = binWith(temporary.resolve("root"), tool("clang"));
        final Path wasi = binWith(temporary.resolve("wasi"), tool("clang"));
        final Path path = Files.createDirectory(temporary.resolve("path"));
        final Path known = Files.createDirectory(temporary.resolve("known"));
        executable(path.resolve(tool("clang")));
        executable(known.resolve(tool("clang")));
        final Path llvmConfig = executable(temporary.resolve(tool("llvm-config")));
        final Discovery discovery = new Discovery(
                OsFamily.current(),
                Map.of(
                        "LLVM_CONFIG", llvmConfig.toString(),
                        "LLVM_HOME", home.getParent().toString(),
                        "LLVM_ROOT", root.getParent().toString(),
                        "WASI_SDK_PATH", wasi.getParent().toString(),
                        "PATH", path.toString()),
                KnownLocations.of(List.of(), List.of(known)),
                (final Path executable, final Cancellation cancellation) ->
                        new Discovery.BindirResult(configBin, ""));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(Discovery.Candidate::source)
                .containsExactly(
                        "env LLVM_CONFIG",
                        "env LLVM_HOME",
                        "env LLVM_ROOT",
                        "env WASI_SDK_PATH",
                        "PATH",
                        "known location");
    }

    @Test
    @DisplayName("Binaryen root contributes wasm-opt before PATH")
    void readsBinaryenRoot(@TempDir @NotNull final Path temporary) throws IOException {
        final Path rootBin = binWith(temporary.resolve("binaryen"), tool("wasm-opt"));
        final Path path = Files.createDirectory(temporary.resolve("path"));
        executable(path.resolve(tool("wasm-opt")));
        final Discovery discovery = discovery(
                OsFamily.current(),
                Map.of("BINARYEN_ROOT", rootBin.getParent().toString(), "PATH", path.toString()),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.WASM_OPT, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(Discovery.Candidate::source)
                .containsExactly("env BINARYEN_ROOT", "PATH");
    }

    @Test
    @DisplayName("relative and missing roots report their directory failures")
    void reportsRootFailures(@TempDir @NotNull final Path temporary) {
        final Path missing = temporary.resolve("missing");
        final Discovery discovery = discovery(
                OsFamily.LINUX,
                Map.of("LLVM_HOME", "relative/dir", "LLVM_ROOT", missing.toString()),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.LLC, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(Discovery.Candidate::reason)
                .containsExactly("not an absolute path", "directory does not exist");
        assertThat(candidates.get(1).path()).isEqualTo(missing.resolve("bin"));
    }

    @Test
    @DisplayName("PATH llvm-config candidates sort by major and stop after four runs")
    void boundsPathLlvmConfigRuns(@TempDir @NotNull final Path temporary) throws IOException {
        for (final String name : List.of(
                "llvm-config", "llvm-config-9", "llvm-config-17", "llvm-config-21", "llvm-config-100",
                "llvm-config-101")) {
            Files.createFile(temporary.resolve(tool(name)));
        }
        final List<Path> calls = new java.util.ArrayList<>();
        final Discovery discovery = new Discovery(
                OsFamily.current(),
                Map.of("PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()),
                (final Path executable, final Cancellation cancellation) -> {
                    calls.add(executable);
                    return new Discovery.BindirResult(null, "exited with code 1");
                });

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(), Cancellation.NONE);

        assertThat(calls).extracting(path -> path.getFileName().toString())
                .containsExactly(tool("llvm-config-101"),
                        tool("llvm-config-100"),
                        tool("llvm-config-21"),
                        tool("llvm-config-17"));
        assertThat(candidates).extracting(Discovery.Candidate::source)
                .containsExactly("llvm-config", "llvm-config", "llvm-config", "llvm-config");
    }

    @Test
    @DisplayName("LLD searches ld.lld names and never the generic lld driver")
    void usesLinkerDriverName(@TempDir @NotNull final Path temporary) throws IOException {
        executable(temporary.resolve(tool("lld-21")));
        executable(temporary.resolve(tool("ld.lld-17")));
        executable(temporary.resolve(tool("ld.lld")));
        final Discovery discovery = discovery(
                OsFamily.current(),
                Map.of("PATH", temporary.toString()),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.LLD, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(candidate -> candidate.path().getFileName().toString())
                .containsExactly(tool("ld.lld-17"), tool("ld.lld"));
    }

    @Test
    @DisplayName("Windows path and PATHEXT names compare case-insensitively in configured order")
    void appliesWindowsNameRules(@TempDir @NotNull final Path temporary) throws IOException {
        Files.createFile(temporary.resolve("clang.CMD"));
        Files.createFile(temporary.resolve("clang.EXE"));
        Files.createFile(temporary.resolve("clang-17.ExE"));
        final Discovery discovery = discovery(
                OsFamily.WINDOWS,
                Map.of("Path", temporary.toString(), "PathExt", ".EXE;.CMD"),
                KnownLocations.of(List.of(), List.of()));

        final List<Discovery.Candidate> candidates = discovery.candidates(
                ToolKind.CLANG, Map.of(), Cancellation.NONE);

        assertThat(candidates).extracting(candidate -> candidate.path().getFileName().toString())
                .containsExactly("clang-17.ExE", "clang.EXE");
    }

    @Test
    @DisplayName("known macOS and dynamic Linux locations have fixed order")
    void ordersKnownLocations(@TempDir @NotNull final Path temporary) throws IOException {
        Files.createDirectories(temporary.resolve("llvm-9/bin"));
        Files.createDirectories(temporary.resolve("llvm-21/bin"));
        Files.createDirectories(temporary.resolve("llvm-17/bin"));

        final List<Path> mac = KnownLocations.forOs(OsFamily.MAC, Map.of(), true);
        final List<Path> linux = KnownLocations.forOs(OsFamily.LINUX, Map.of(), true, temporary);

        assertThat(mac).containsExactly(
                Path.of("/opt/homebrew/opt/llvm/bin"),
                Path.of("/usr/local/opt/llvm/bin"),
                Path.of("/opt/homebrew/bin"),
                Path.of("/usr/local/bin"),
                Path.of("/usr/bin"));
        assertThat(linux.subList(0, 3)).containsExactly(
                temporary.resolve("llvm-21/bin"),
                temporary.resolve("llvm-17/bin"),
                temporary.resolve("llvm-9/bin"));
    }

    /**
     * Names a program file the way the running platform does.
     *
     * @param name program name without an extension
     * @return the name, with {@code .exe} on Windows
     */
    @NotNull
    private static String tool(@NotNull final String name) {
        return OsFamily.current().isWindows() ? name + ".exe" : name;
    }

    /**
     * Creates a discovery instance whose llvm-config always fails without launching a process.
     *
     * @param os operating-system semantics
     * @param environment discovery environment
     * @param knownLocations known-location provider
     * @return deterministic enumerator
     */
    @NotNull
    private static Discovery discovery(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            @NotNull final KnownLocations knownLocations) {
        return new Discovery(
                os,
                environment,
                knownLocations,
                (final Path executable, final Cancellation cancellation) ->
                        new Discovery.BindirResult(null, "not found"));
    }

    /**
     * Creates an executable regular file.
     *
     * @param path target path
     * @return the normalized absolute path
     * @throws IOException if file creation or permission setting fails
     */
    @NotNull
    private static Path executable(@NotNull final Path path) throws IOException {
        Files.createDirectories(path.getParent());
        Files.createFile(path);
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            final Set<PosixFilePermission> permissions = EnumSet.of(
                    PosixFilePermission.OWNER_READ,
                    PosixFilePermission.OWNER_WRITE,
                    PosixFilePermission.OWNER_EXECUTE,
                    PosixFilePermission.GROUP_READ,
                    PosixFilePermission.GROUP_EXECUTE,
                    PosixFilePermission.OTHERS_READ,
                    PosixFilePermission.OTHERS_EXECUTE);
            Files.setPosixFilePermissions(path, permissions);
        } else {
            path.toFile().setExecutable(true, false);
        }
        return path.toAbsolutePath().normalize();
    }

    /**
     * Creates one root's bin directory containing an executable program.
     *
     * @param root root directory
     * @param name program name
     * @return created bin directory
     * @throws IOException if fixture creation fails
     */
    @NotNull
    private static Path binWith(@NotNull final Path root, @NotNull final String name) throws IOException {
        final Path bin = Files.createDirectories(root.resolve("bin"));
        executable(bin.resolve(name));
        return bin;
    }
}

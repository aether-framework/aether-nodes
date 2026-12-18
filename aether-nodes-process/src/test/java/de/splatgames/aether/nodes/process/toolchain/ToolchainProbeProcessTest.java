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

import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests discovery through bounded real POSIX shell processes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("posix")
@DisplayName("ToolchainProbe with real processes")
class ToolchainProbeProcessTest {

    @Test
    @Timeout(60)
    @DisplayName("POSIX script discovered on PATH reports version, target, features and symlink identity")
    void discoversScriptAndKeepsSymlink(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path script = script(temporary.resolve("clang-19"), """
                #!/bin/sh
                case "$*" in
                  "--version")
                    printf 'Debian clang version 19.1.0\nTarget: x86_64-pc-linux-gnu\n'
                    exit 0 ;;
                  *-fdiagnostics-format=sarif*|*--rsp-quoting=posix*|*--target=wasm32-unknown-unknown*)
                    exit 0 ;;
                  *) exit 1 ;;
                esac
                """);
        final ToolchainProbe pathProbe = realProbe(Map.of("PATH", temporary.toString()));

        final ToolInstallation installation = pathProbe.find(ToolKind.CLANG);

        assertAll(
                () -> assertThat(installation.version().number()).isEqualTo("19.1.0"),
                () -> assertThat(installation.defaultTarget()).isEqualTo("x86_64-pc-linux-gnu"),
                () -> assertThat(installation.features()).containsExactly(
                        ToolFeature.SARIF_DIAGNOSTICS,
                        ToolFeature.RSP_QUOTING,
                        ToolFeature.WASM32_TARGET));

        final Path link = temporary.resolve("cc-link");
        Files.createSymbolicLink(link, script.getFileName());
        final ToolInstallation linked = realProbe(Map.of())
                .withConfigured(ToolKind.CLANG, link)
                .find(ToolKind.CLANG);
        assertThat(linked.executable()).isEqualTo(link.toAbsolutePath().normalize());
        assertThat(linked.realPath()).isEqualTo(script.toRealPath());
    }

    @Test
    @Timeout(60)
    @DisplayName("POSIX CC prefix reaches the version command in exact order")
    void executesCompilerPrefix(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path arguments = temporary.resolve("arguments.txt");
        final Path wrapper = script(temporary.resolve("wrap"), """
                #!/bin/sh
                if [ "$3" = "-v" ]; then
                  printf '%s\n' "$*" > "${0%/*}/arguments.txt"
                  printf 'gcc version 12.2.0 (Test)\n' >&2
                  exit 0
                fi
                exit 1
                """);
        final ToolchainProbe probe = realProbe(Map.of(
                "PATH", temporary.toString(),
                "CC", wrapper + " gcc -m32"));

        final ToolInstallation installation = probe.find(ToolKind.CC);

        assertThat(installation.version().number()).isEqualTo("12.2.0");
        assertThat(installation.prefixArguments()).containsExactly("gcc", "-m32");
        assertThat(Files.readString(arguments, StandardCharsets.UTF_8).trim()).isEqualTo("gcc -m32 -v");
    }

    @Test
    @Timeout(60)
    @DisplayName("POSIX hung version command times out and remains retryable")
    void retriesTimedOutVersion(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path counter = temporary.resolve("count.txt");
        final Path script = script(temporary.resolve("hung"), """
                #!/bin/sh
                printf 'x\n' >> "${0%/*}/count.txt"
                /bin/sleep 5
                """);
        final ExecLimits limits = ToolchainProbe.defaultLimits()
                .withTimeout(Duration.ofMillis(200))
                .withKillGrace(Duration.ofMillis(100))
                .withKillWait(Duration.ofMillis(500));
        final ToolchainProbe probe = realProbe(Map.of())
                .withConfigured(ToolKind.custom("hung"), script)
                .withLimits(limits);

        final List<ProbeCandidate> first = probe.report(ToolKind.custom("hung"));
        final List<ProbeCandidate> second = probe.report(ToolKind.custom("hung"));

        assertThat(first).extracting(ProbeCandidate::reason).containsExactly("version command timed out");
        assertThat(second).extracting(ProbeCandidate::reason).containsExactly("version command timed out");
        assertThat(Files.readAllLines(counter, StandardCharsets.UTF_8)).hasSize(2);
    }

    @Test
    @Timeout(60)
    @DisplayName("POSIX probe child receives the fixed locale and discovery PATH")
    void suppliesProbeEnvironment(@TempDir @NotNull final Path temporary) throws IOException {
        assumePosix();
        final Path observed = temporary.resolve("environment.txt");
        final Path script = script(temporary.resolve("envtool"), """
                #!/bin/sh
                printf '%s\n%s\n%s\n' "$LC_ALL" "$LANG" "$PATH" > "${0%/*}/environment.txt"
                printf 'envtool 1.2.3\n'
                """);
        final ToolchainProbe probe = realProbe(Map.of("PATH", temporary.toString()))
                .withConfigured(ToolKind.custom("envtool"), script);

        final ToolInstallation installation = probe.find(ToolKind.custom("envtool"));

        assertThat(installation.version().number()).isEqualTo("1.2.3");
        assertThat(Files.readAllLines(observed, StandardCharsets.UTF_8))
                .containsExactly("C", "C", temporary.toString());
    }

    /**
     * Skips script tests when POSIX executable bits and shell syntax do not apply.
     */
    private static void assumePosix() {
        Assumptions.assumeFalse(OsFamily.current().isWindows(), "POSIX shell test requires a non-Windows host");
    }

    /**
     * Creates a real-runner probe with no platform known locations.
     *
     * @param environment complete discovery environment
     * @return immutable probe
     */
    @NotNull
    private static ToolchainProbe realProbe(@NotNull final Map<String, String> environment) {
        return ToolchainProbe.create(
                OsFamily.current(),
                environment,
                KnownLocations.of(List.of(), List.of()),
                (final Command command, final ExecLimits limits, final Cancellation cancellation) ->
                        ProbeRun.from(Exec.run(command, limits, cancellation)));
    }

    /**
     * Writes one UTF-8 executable POSIX shell script.
     *
     * @param path script path
     * @param contents complete script
     * @return normalized absolute script path
     * @throws IOException if writing or permission setting fails
     */
    @NotNull
    private static Path script(@NotNull final Path path, @NotNull final String contents) throws IOException {
        Files.writeString(path, contents, StandardCharsets.UTF_8);
        final Set<PosixFilePermission> permissions = EnumSet.of(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE);
        Files.setPosixFilePermissions(path, permissions);
        return path.toAbsolutePath().normalize();
    }
}

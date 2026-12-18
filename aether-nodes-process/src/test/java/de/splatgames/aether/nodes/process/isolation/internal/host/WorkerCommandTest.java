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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.isolation.ArgEchoMain;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies Java argument-file encoding and a real launcher round trip.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerCommandTest {

    /**
     * Seconds a child JVM gets to start, echo its arguments and exit before being treated as hung.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    /**
     * Temporary argument-file directory.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("argfile quotes every token and applies only Java-launcher escapes")
    void encodesLiteralBytes() {
        final byte[] actual = WorkerCommand.argfile(List.of(
                "-cp", "/a b/c'd\"e", "x\\y", "a\nb", "", "ü"));
        final byte[] expected = ("\"-cp\"\n"
                + "\"/a b/c'd\\\"e\"\n"
                + "\"x\\\\y\"\n"
                + "\"a\\nb\"\n"
                + "\"\"\n"
                + "\"ü\"\n").getBytes(StandardCharsets.UTF_8);
        assertThat(actual).containsExactly(expected);
    }

    @Test
    @DisplayName("argfile rejects NUL before producing launcher bytes")
    void rejectsNul() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> WorkerCommand.argfile(List.of("a\0b")))
                .withMessageContaining("NUL");
    }

    @Test
    @DisplayName("argfile rejects unpaired UTF-16 surrogates instead of replacing them")
    void rejectsUnpairedSurrogate() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> WorkerCommand.argfile(List.of("-Dx=a\uD800b")))
                .withMessageContaining("unpaired surrogate");
    }

    @Test
    @DisplayName("launch-specific JVM options are inserted before the worker main class")
    void insertsJvmOptionsBeforeMain() {
        final List<String> command = List.of("java", "-cp", "worker.jar", "Main", "--eval-stack=1", "--max-frame=2");
        final List<String> result = WorkerCommand.withJvmOptions(command, List.of("-XX:AOTCache=/a b/cache.aot"));

        assertThat(result).containsExactly(
                "java", "-cp", "worker.jar", "-XX:AOTCache=/a b/cache.aot", "Main", "--eval-stack=1", "--max-frame=2");
    }

    @Test
    @DisplayName("empty launch-specific options preserve the command identity")
    void preservesCommandForEmptyJvmOptions() {
        final List<String> command = List.of("java", "Main", "--eval-stack=1", "--max-frame=2");

        assertThat(WorkerCommand.withJvmOptions(command, List.of())).isSameAs(command);
    }

    @Test
    @DisplayName("launch-specific options reject commands without the three fixed worker arguments")
    void rejectsShortCommandForJvmOptions() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> WorkerCommand.withJvmOptions(List.of("java", "Main", "--eval-stack=1"), List.of()));
    }

    @Test
    @DisplayName("starts a child JVM on Linux and round-trips every probed token through java @argfile")
    void roundTripsThroughJavaLauncher() throws Exception {
        Assumptions.assumeTrue(OsFamily.current() == OsFamily.LINUX, "Linux C.UTF-8 locale is required");
        final List<String> tokens = List.of(
                "\"", "\\", "\\\"", " ", "'", "#x", "@y", "\n", "\r", "\t", "\u000B", "ü€😀", "");
        final List<String> arguments = new ArrayList<>();
        arguments.add("-cp");
        arguments.add(ClassPath.current().joined());
        arguments.add(ArgEchoMain.class.getName());
        arguments.addAll(tokens);
        final Path argfile = this.temporaryDirectory.resolve("roundtrip.args");
        Files.write(argfile, WorkerCommand.argfile(arguments));
        final Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        final ProcessBuilder builder = new ProcessBuilder(java.toString(), "@" + argfile);
        builder.environment().clear();
        builder.environment().put("LC_ALL", "C.UTF-8");
        final Process process = builder.start();
        try {
            assertThat(process.waitFor(Duration.ofSeconds(CHILD_JVM_SECONDS)))
                    .as("argument echo exits within %s seconds", CHILD_JVM_SECONDS)
                    .isTrue();
            final String stdout = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            final String stderr = new String(process.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            assertThat(process.exitValue()).as(stderr).isZero();
            assertThat(stdout).isEqualTo("""
                    0022
                    005c
                    005c0022
                    0020
                    0027
                    00230078
                    00400079
                    000a
                    000d
                    0009
                    000b
                    00fc20acd83dde00

                    """);
        } finally {
            process.destroyForcibly();
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).as("destroyed argument echo exits").isTrue();
        }
    }
}

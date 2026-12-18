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

import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.isolation.EnvProbeMain;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import de.splatgames.aether.nodes.process.isolation.worker.ClassPath;
import de.splatgames.aether.nodes.process.isolation.worker.LaunchWrapper;
import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies worker launch failures, cleanup, encoding checks, and environment sanitization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerLauncherTest {

    /**
     * Whole-life bound for direct child JVM probe processes.
     */
    private static final long CHILD_JVM_SECONDS = 30L;

    /**
     * Temporary Java-home fixture directory.
     */
    @TempDir
    Path temporaryDirectory;

    @Test
    @DisplayName("a missing default Java executable is a value failure")
    void reportsMissingJavaExecutable() {
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .javaHome(this.temporaryDirectory)
                .build();
        final WorkerLauncher.Launch launch = WorkerLauncher.launch(spec);
        assertThat(launch).isInstanceOfSatisfying(WorkerLauncher.Failed.class, failed -> assertThat(failed.detail())
                .isEqualTo("java executable " + spec.javaExecutable() + " does not exist"));
    }

    @Test
    @DisplayName("wrapper exceptions remove the private argument-file directory")
    void cleansUpAfterWrapperException() {
        final AtomicReference<Path> argfile = new AtomicReference<>();
        final LaunchWrapper wrapper = command -> {
            argfile.set(Path.of(command.get(1).substring(1)));
            throw new IllegalStateException("wrapper boom");
        };
        final WorkerLauncher.Launch launch = WorkerLauncher.launch(spec(wrapper));
        assertAll(
                () -> assertThat(launch).isInstanceOf(WorkerLauncher.Failed.class),
                () -> assertThat(argfile.get()).isNotNull(),
                () -> assertThat(Files.exists(argfile.get().getParent())).isFalse());
    }

    @Test
    @DisplayName("empty, null-element, and NUL wrapper commands are value failures")
    void rejectsInvalidWrapperResults() {
        final LaunchWrapper empty = command -> List.of();
        final LaunchWrapper nullElement = command -> java.util.Arrays.asList("tool", null);
        final LaunchWrapper nul = command -> List.of("a\0b");
        assertAll(
                () -> assertThat(WorkerLauncher.launch(spec(empty))).isInstanceOf(WorkerLauncher.Failed.class),
                () -> assertThat(WorkerLauncher.launch(spec(nullElement)))
                        .isInstanceOf(WorkerLauncher.Failed.class),
                () -> assertThat(WorkerLauncher.launch(spec(nul))).isInstanceOf(WorkerLauncher.Failed.class));
    }

    @Test
    @DisplayName("a nonexistent confinement program is a value failure naming the program")
    void reportsMissingWrapperProgram() {
        Assumptions.assumeFalse(OsFamily.current().isWindows(), "POSIX missing-program detail is asserted");
        final LaunchWrapper wrapper = LaunchWrapper.command("/nonexistent/bwrap");
        final WorkerLauncher.Launch launch = WorkerLauncher.launch(spec(wrapper));
        assertThat(launch).isInstanceOfSatisfying(WorkerLauncher.Failed.class,
                failed -> assertThat(failed.detail()).startsWith("cannot start bwrap: "));
    }

    @Test
    @DisplayName("the pure native-encoding check names the first unrepresentable argument")
    void validatesNativeEncoding() {
        final String failure = WorkerLauncher.validateEncoding(
                List.of("java", "ü"), Map.of(), StandardCharsets.US_ASCII, OsFamily.LINUX);
        assertThat(failure).isEqualTo("argument 1 cannot be represented in US-ASCII");
    }

    @Test
    @DisplayName("starts a child JVM with injected option variables removed")
    void stripsEnvironmentJvmOptions() {
        final ProcessEnvironment environment = ProcessEnvironment.minimal()
                .with("LC_ALL", "C.UTF-8")
                .with("JAVA_TOOL_OPTIONS", "-Xmx1g")
                .with("JDK_JAVA_OPTIONS", "-Xmx2g")
                .with("_JAVA_OPTIONS", "-Xmx3g")
                .with("CLASSPATH", "/x");
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .mainClass(EnvProbeMain.class.getName())
                .environment(environment)
                .limits(IsolationLimits.defaults().withHeapBytes(33_554_432L))
                .build();
        final String stderr = runProbe(spec);
        final long maxMemory = Long.parseLong(stderr.lines()
                .filter(line -> line.startsWith("maxMemory="))
                .findFirst().orElseThrow().substring("maxMemory=".length()));
        assertAll(
                () -> assertThat(maxMemory).isLessThanOrEqualTo(33_554_432L),
                () -> assertThat(stderr).contains(
                        "JAVA_TOOL_OPTIONS=false",
                        "JDK_JAVA_OPTIONS=false",
                        "_JAVA_OPTIONS=false",
                        "CLASSPATH=false",
                        "arg.0=--eval-stack=67108864",
                        "arg.1=--max-frame=16777216"),
                () -> assertThat(stderr).doesNotContain("Picked up", "NOTE: Picked up"));
    }

    @Test
    @DisplayName("starts a child JVM with the default Unicode-capable locale on non-Windows")
    void appliesDefaultUnicodeLocale() {
        Assumptions.assumeFalse(OsFamily.current().isWindows(), "LC_ALL is a non-Windows worker default");
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.current())
                .mainClass(EnvProbeMain.class.getName())
                .build();
        assertThat(runProbe(spec)).contains("LC_ALL=C.UTF-8");
    }

    /**
     * Creates a worker spec with one custom wrapper and the current test class path.
     *
     * @param wrapper wrapper under test
     * @return immutable spec
     */
    @NotNull
    private static WorkerSpec spec(@NotNull final LaunchWrapper wrapper) {
        return WorkerSpec.java().classPath(ClassPath.current()).launchWrapper(wrapper).build();
    }

    /**
     * Launches the environment probe, waits boundedly, and always kills and releases its worker process.
     *
     * @param spec probe worker spec
     * @return decoded probe stderr
     */
    @NotNull
    private static String runProbe(@NotNull final WorkerSpec spec) {
        final WorkerLauncher.Launch launch = WorkerLauncher.launch(spec);
        assertThat(launch).isInstanceOf(WorkerLauncher.Started.class);
        final WorkerProcess process = ((WorkerLauncher.Started) launch).process();
        try {
            assertThat(process.awaitExit(Duration.ofSeconds(CHILD_JVM_SECONDS)))
                    .as("environment probe exits within %s seconds", CHILD_JVM_SECONDS)
                    .isTrue();
            assertThat(process.exitCode()).isZero();
            return process.stderrTail(Duration.ofMillis(250));
        } finally {
            process.kill(Duration.ofSeconds(2));
            process.release();
        }
    }
}

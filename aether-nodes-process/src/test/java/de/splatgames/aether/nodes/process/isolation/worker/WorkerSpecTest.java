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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies worker-spec defaults, JVM-flag policy, and command ordering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WorkerSpecTest {

    @Test
    @DisplayName("the default non-Windows command has the exact stable launcher order")
    void buildsDefaultCommand() {
        Assumptions.assumeFalse(OsFamily.current().isWindows(), "POSIX command path is asserted literally");
        final WorkerSpec spec = WorkerSpec.java()
                .classPath(ClassPath.of(List.of(Path.of("/w/a.jar"))))
                .javaHome(Path.of("/jdk"))
                .build();
        assertThat(spec.command()).containsExactly(
                "/jdk/bin/java",
                "-cp",
                "/w/a.jar",
                "-Xmx268435456",
                "-XX:+ExitOnOutOfMemoryError",
                "-XX:+DisplayVMOutputToStderr",
                "-XX:MaxMetaspaceSize=67108864",
                "-XX:MaxDirectMemorySize=16777216",
                "-XX:ReservedCodeCacheSize=67108864",
                "-XX:ActiveProcessorCount=1",
                "-Xss1m",
                "-XX:-UsePerfData",
                "-XX:-CreateCoredumpOnCrash",
                "-Xlog:disable",
                "-Xlog:all=warning:stderr",
                "-Dfile.encoding=UTF-8",
                "-Dstdout.encoding=UTF-8",
                "-Dstderr.encoding=UTF-8",
                "-Djava.awt.headless=true",
                WorkerMain.class.getName(),
                "--eval-stack=67108864",
                "--max-frame=16777216");
    }

    @Test
    @DisplayName("allow-listed JVM flags retain order and property text exactly")
    void retainsAllowedFlags() {
        final WorkerSpec spec = builder().jvmFlags(
                "-XX:+UseSerialGC",
                "-XX:+UseCompactObjectHeaders",
                "-XX:TieredStopAtLevel=1",
                "-XX:TieredStopAtLevel=2",
                "-XX:TieredStopAtLevel=3",
                "-XX:TieredStopAtLevel=4",
                "-Ddemo=a\"b\\c\nd",
                "-Dother=a=b").build();
        assertThat(spec.jvmFlags()).containsExactly(
                "-XX:+UseSerialGC",
                "-XX:+UseCompactObjectHeaders",
                "-XX:TieredStopAtLevel=1",
                "-XX:TieredStopAtLevel=2",
                "-XX:TieredStopAtLevel=3",
                "-XX:TieredStopAtLevel=4",
                "-Ddemo=a\"b\\c\nd",
                "-Dother=a=b");
        assertThat(spec.command()).containsSubsequence(spec.jvmFlags().toArray(String[]::new));
    }

    @Test
    @DisplayName("debugging uses quiet loopback JDWP and rejects wrappers")
    void configuresDebuggingSafely() {
        final WorkerSpec debug = builder().debugPort(5_005).build();
        assertAll(
                () -> assertThat(debug.command()).contains(
                        "-agentlib:jdwp=transport=dt_socket,server=y,suspend=n,quiet=y,address=127.0.0.1:5005"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder()
                        .debugPort(5_005)
                        .launchWrapper(LaunchWrapper.command("bwrap-unresolvable"))
                        .build()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder().debugPort(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder().debugPort(65_536)));
    }

    @Test
    @DisplayName("the JVM-flag policy rejects unsupported and host-owned flags")
    void rejectsDisallowedFlags() {
        final String[] rejected = {
            "-Xmx1g",
            "-XX:+UseG1GC",
            "-XX:TieredStopAtLevel=0",
            "-XX:TieredStopAtLevel=5",
            "-XX:TieredStopAtLevel=11",
            "-Djava.home=x",
            "-Duser.dir=x",
            "-Dfile.encoding=x",
            "-Dos.name=x",
            "-D=x",
            "-Dx",
            "-Ddemo=x\0y"
        };
        for (final String flag : rejected) {
            assertThatIllegalArgumentException()
                    .as(flag)
                    .isThrownBy(() -> builder().jvmFlags(flag))
                    .withMessage("JVM flag \"" + flag + "\" is not allowed");
        }
    }

    @Test
    @DisplayName("serial and parallel collectors cannot be selected together")
    void rejectsMultipleCollectors() {
        assertThatIllegalArgumentException().isThrownBy(() -> builder().jvmFlags(
                "-XX:+UseSerialGC", "-XX:+UseParallelGC"));
    }

    @Test
    @DisplayName("build requires a class path and validates main and Java-home inputs")
    void validatesBuilderState() {
        final Path relative = Path.of("a", "..", "jdk");
        final WorkerSpec spec = builder().javaHome(relative).mainClass("demo.Worker$Main").build();
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> WorkerSpec.java().build())
                        .withMessageContaining("classPath"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> builder().mainClass("a/b")),
                () -> assertThat(spec.javaHome()).isEqualTo(relative.toAbsolutePath().normalize()),
                () -> assertThat(spec.mainClass()).isEqualTo("demo.Worker$Main"));
    }

    @Test
    @DisplayName("managed AOT caches are retained by identity without changing the logical command")
    void configuresManagedAotCacheOutsideTheLogicalCommand() {
        final WorkerSpec plain = builder().build();
        final AotCache cache = AotCache.managed(Path.of("cache"));
        final WorkerSpec managed = builder().aotCache(cache).build();

        assertAll(
                () -> assertThat(plain.aotCache()).isSameAs(AotCache.none()),
                () -> assertThat(managed.aotCache()).isSameAs(cache),
                () -> assertThat(managed.command()).containsExactlyElementsOf(plain.command()));
    }

    @Test
    @DisplayName("the default environment is Unicode-capable on non-Windows hosts")
    void configuresDefaultEnvironment() {
        Assumptions.assumeFalse(OsFamily.current().isWindows(), "C.UTF-8 override is a non-Windows default");
        final WorkerSpec spec = builder().build();
        assertThat(spec.environment().resolve(Map.of())).containsEntry("LC_ALL", "C.UTF-8");
    }

    @Test
    @DisplayName("builder setters reject null immediately")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullOptions() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder().classPath(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().limits(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().jvmFlags((String[]) null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().jvmFlags("-Dok=x", null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().javaHome(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().mainClass(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().launchWrapper(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().environment(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> builder().aotCache(null)));
    }

    @Test
    @DisplayName("toString is bounded and identifies wrapper and debug state")
    void rendersBoundedText() {
        final WorkerSpec spec = builder()
                .launchWrapper(LaunchWrapper.command("bwrap-unresolvable", "--x"))
                .build();
        assertThat(spec.toString())
                .isEqualTo("WorkerSpec[main=" + WorkerMain.class.getName()
                        + ", classPath=0 entries, heap=268435456, wrapper=configured, debug=off]");
    }

    /**
     * Creates a builder with the required empty class path supplied.
     *
     * @return reusable builder
     */
    @NotNull
    private static WorkerSpec.Builder builder() {
        return WorkerSpec.java().classPath(ClassPath.of(List.of()));
    }
}

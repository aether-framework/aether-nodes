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
package de.splatgames.aether.nodes.maven.plugin.it;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Launches the Maven distribution of the outer reactor against one isolated consumer project.
 *
 * <p>The launcher invokes classworlds directly so no repository-level {@code .mvn} configuration or Maven shell-script
 * environment leaks into the consumer. Each process has a wall-time bound, and its complete capture is returned to
 * the caller for assertions and failure diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MavenRun
 */
final class MavenLauncher {

    /**
     * Longest life of one nested Maven build, worker JVM included.
     */
    static final Duration RUN_TIMEOUT = Duration.ofSeconds(90);

    /**
     * Maximum captured characters included in a non-exit assertion.
     */
    private static final int FAILURE_TAIL_LENGTH = 8_192;

    /**
     * Inputs supplied by the outer Maven build.
     */
    @NotNull
    private final ItEnvironment environment;

    /**
     * Writable head of the nested build's chained local repository.
     */
    @NotNull
    private final Path head;

    /**
     * Empty user and global settings file.
     */
    @NotNull
    private final Path settings;

    /**
     * Unique classworlds boot jar of the selected Maven installation.
     */
    @NotNull
    private final Path classworlds;

    /**
     * Creates a launcher for one prepared integration-test work area.
     *
     * @param environment validated outer-build environment
     * @param head writable private repository
     * @param settings empty settings file used for both settings scopes
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the Maven boot jar or settings file is unavailable
     */
    MavenLauncher(@NotNull final ItEnvironment environment,
            @NotNull final Path head,
            @NotNull final Path settings) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.head = Objects.requireNonNull(head, "head");
        this.settings = Objects.requireNonNull(settings, "settings");
        if (!Files.isRegularFile(this.settings)) {
            throw new AssertionError("settings file does not exist: " + this.settings);
        }
        this.classworlds = findClassworlds(this.environment.mavenHome());
    }

    /**
     * Runs {@code goals} on {@code project} with extra user properties in their map iteration order.
     *
     * <p>The process is offline and writes only to the private repository head and the copied project. Its captured
     * output remains in the returned value because the integration test removes its complete work area. Environment
     * variables that inject JVM or Maven arguments are removed before launch.
     *
     * @param project copied consumer-project directory
     * @param goals Maven goals or phases in invocation order
     * @param userProperties additional Maven user properties in desired argument order
     * @return exited Maven invocation and its complete captured output
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if the child does not exit before its process bound or process execution terminates a
     *         lingering pipe holder
     */
    @NotNull
    MavenRun run(@NotNull final Path project,
            @NotNull final List<String> goals,
            @NotNull final Map<String, String> userProperties) {
        Objects.requireNonNull(project, "project");
        Objects.requireNonNull(goals, "goals");
        Objects.requireNonNull(userProperties, "userProperties");

        final List<String> arguments = arguments(project, goals, userProperties);
        final ProcessEnvironment processEnvironment = ProcessEnvironment.inherit()
                .without("MAVEN_OPTS")
                .without("MAVEN_ARGS")
                .without("JAVA_TOOL_OPTIONS")
                .without("JDK_JAVA_OPTIONS")
                .without("_JAVA_OPTIONS");
        final Command command = Command.of(javaExecutable(), arguments)
                .withDirectory(project)
                .withEnvironment(processEnvironment);
        final ExecResult result = Exec.run(
                command,
                ExecLimits.defaults().withTimeout(RUN_TIMEOUT),
                Cancellation.NONE);
        final String stdout = result.stdout().utf8();
        final String stderr = result.stderr().utf8();
        final String log = stdout + stderr;

        if (!(result.outcome() instanceof ExecOutcome.Exited exited)) {
            throw new AssertionError("nested Maven did not exit: outcome=" + result.outcome()
                    + ", elapsed=" + result.elapsed()
                    + ", stdout tail=" + tail(stdout));
        }
        if (result.killedLingeringDescendants()) {
            throw new AssertionError("nested Maven left descendants running after exit: elapsed=" + result.elapsed()
                    + ", stdout tail=" + tail(stdout));
        }
        return new MavenRun(exited.code(), log, result.elapsed());
    }

    /**
     * Builds the classworlds and Maven argument vector in stable order.
     *
     * @param project copied consumer-project directory
     * @param goals requested Maven goals or phases
     * @param userProperties additional Maven user properties
     * @return mutable construction result consumed immediately by {@link Command}
     */
    @NotNull
    private List<String> arguments(@NotNull final Path project,
            @NotNull final List<String> goals,
            @NotNull final Map<String, String> userProperties) {
        final List<String> arguments = new ArrayList<>();
        arguments.add("--enable-native-access=ALL-UNNAMED");
        arguments.add("-classpath");
        arguments.add(this.classworlds.toString());
        arguments.add("-Dclassworlds.conf=" + this.environment.mavenHome().resolve("bin").resolve("m2.conf"));
        arguments.add("-Dmaven.home=" + this.environment.mavenHome());
        arguments.add("-Dlibrary.jansi.path=" + this.environment.mavenHome().resolve("lib").resolve("jansi-native"));
        arguments.add("-Dmaven.multiModuleProjectDirectory=" + project);
        arguments.add("org.codehaus.plexus.classworlds.launcher.Launcher");
        arguments.add("-B");
        arguments.add("-o");
        arguments.add("-e");
        arguments.add("-s");
        arguments.add(this.settings.toString());
        arguments.add("-gs");
        arguments.add(this.settings.toString());
        arguments.add("-Dmaven.repo.local=" + this.head);
        arguments.add("-Dmaven.repo.local.tail=" + this.environment.localRepository());
        arguments.add("-Dit.nodes.version=" + this.environment.version());
        arguments.add("-Dit.resources.version=" + this.environment.resourcesPluginVersion());
        arguments.add("-Dit.compiler.version=" + this.environment.compilerPluginVersion());
        arguments.add("-Daether.nodes.verbose=true");
        for (final Map.Entry<String, String> property : userProperties.entrySet()) {
            arguments.add("-D" + Objects.requireNonNull(property.getKey(), "user property name")
                    + "=" + Objects.requireNonNull(property.getValue(), "user property value"));
        }
        arguments.add("-f");
        arguments.add(project.resolve("pom.xml").toString());
        arguments.addAll(goals);
        return arguments;
    }

    /**
     * Resolves the current JDK launcher with the platform-specific executable suffix.
     *
     * @return Java executable used for the nested Maven process
     */
    @NotNull
    private static String javaExecutable() {
        final boolean windows = System.getProperty("os.name", "").startsWith("Windows");
        final String executable = windows ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toString();
    }

    /**
     * Finds the unique classworlds boot jar validated by {@link ItEnvironment#require()}.
     *
     * @param mavenHome selected Maven installation
     * @return unique classworlds boot jar
     * @throws AssertionError if the boot directory cannot be read or no longer has exactly one matching jar
     */
    @NotNull
    private static Path findClassworlds(@NotNull final Path mavenHome) {
        final List<Path> matches;
        try (final Stream<Path> entries = Files.list(mavenHome.resolve("boot"))) {
            matches = entries
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        final String name = path.getFileName().toString();
                        return name.startsWith("plexus-classworlds-") && name.endsWith(".jar");
                    })
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new AssertionError("cannot read Maven boot directory under " + mavenHome, exception);
        }
        if (matches.size() != 1) {
            throw new AssertionError("expected one plexus-classworlds boot jar under " + mavenHome
                    + " but found " + matches);
        }
        return matches.getFirst();
    }

    /**
     * Retains the useful end of captured output in a bounded assertion message.
     *
     * @param value captured output
     * @return complete output when short, otherwise its final bounded segment
     */
    @NotNull
    private static String tail(@NotNull final String value) {
        return value.length() <= FAILURE_TAIL_LENGTH
                ? value
                : value.substring(value.length() - FAILURE_TAIL_LENGTH);
    }
}

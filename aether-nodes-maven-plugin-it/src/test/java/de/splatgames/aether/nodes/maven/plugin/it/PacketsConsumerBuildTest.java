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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises the plugin and packet example through an offline child Maven build.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("integration")
final class PacketsConsumerBuildTest {

    /**
     * Generous bound for a forked worker to leave the test process tree.
     */
    private static final Duration DESCENDANT_REAP_TIMEOUT = Duration.ofSeconds(60);

    /**
     * Validated paths supplied by the outer Maven build.
     */
    @Nullable
    private static ItEnvironment environment;

    /**
     * Launcher backed by the isolated repository prepared for the class.
     */
    @Nullable
    private static MavenLauncher launcher;

    /**
     * Recreates the isolated work area, seeds its repository, and prepares the child launcher.
     *
     * @throws IOException if the work area cannot be recreated or seeded
     */
    @BeforeAll
    static void prepare() throws IOException {
        final ItEnvironment required = ItEnvironment.require();
        PacketsConsumerBuildTest.environment = required;
        deleteTree(required.work());
        final Path head = required.work().resolve("repository");
        Files.createDirectories(head);
        RepositorySeed.seed(head, required.version(), required.localRepository());

        final Path settings = required.work().resolve("settings.xml");
        Files.writeString(settings, """
                <settings xmlns="http://maven.apache.org/SETTINGS/1.2.0"/>
                """, StandardCharsets.UTF_8);
        PacketsConsumerBuildTest.launcher = new MavenLauncher(required, head, settings);
    }

    /**
     * Removes the isolated work area after the selected integration-test run.
     *
     * @throws IOException if a generated file cannot be removed
     */
    @AfterAll
    static void cleanUp() throws IOException {
        final ItEnvironment current = PacketsConsumerBuildTest.environment;
        if (current != null) {
            deleteTree(current.work());
        }
    }

    @Test
    @DisplayName("seeding accepts this integration module's empty classes directory on the test class path "
            + "(needs the reactor's Maven; runs with -Dgroups=integration)")
    @Timeout(value = 200, unit = TimeUnit.SECONDS)
    void seedsWhenOwnClassOutputIsOnTheTestClassPath() throws IOException {
        final ItEnvironment current = requiredEnvironment();
        final Path target = Objects.requireNonNull(current.work().getParent(), "integration-test target directory");
        final Path ownClasses = target.resolve("classes");
        final Path head = current.work().resolve("own-class-output-head");
        final Path tail = current.work().resolve("own-class-output-tail");
        final boolean classesExisted = Files.exists(ownClasses, LinkOption.NOFOLLOW_LINKS);
        final String originalClassPath = Objects.requireNonNull(
                System.getProperty("java.class.path"),
                "java.class.path");
        try {
            Files.createDirectories(ownClasses);
            Files.createDirectories(tail);
            System.setProperty("java.class.path", originalClassPath + File.pathSeparator + ownClasses);
            assertThat(RepositorySeed.seed(head, current.version(), tail)).contains("aether-nodes-maven-plugin");
        } finally {
            System.setProperty("java.class.path", originalClassPath);
            deleteTree(head);
            deleteTree(tail);
            if (!classesExisted) {
                Files.deleteIfExists(ownClasses);
            }
        }
    }

    @Test
    @DisplayName("seeding rejects a BOM left by a prior Maven install in the tail repository "
            + "(needs the reactor's Maven; runs with -Dgroups=integration)")
    @Timeout(value = 200, unit = TimeUnit.SECONDS)
    void rejectsAnInstalledBomInTheTailRepository() throws IOException {
        final ItEnvironment current = requiredEnvironment();
        final Path head = current.work().resolve("installed-bom-head");
        final Path tail = current.work().resolve("installed-bom-tail");
        Files.createDirectories(tail.resolve(RepositorySeed.GROUP_PATH)
                .resolve("aether-nodes-bom")
                .resolve(current.version()));
        try {
            assertThatThrownBy(() -> RepositorySeed.seed(head, current.version(), tail))
                    .isInstanceOf(AssertionError.class)
                    .hasMessageEndingWith(
                            "aether-nodes-bom is an installed framework artifact from a prior Maven install");
        } finally {
            deleteTree(head);
            deleteTree(tail);
        }
    }

    @Test
    @DisplayName("a real Maven build compiles packet sources in the Maven JVM, hands the generated roots to javac, "
            + "and reuses its cache on the second run (needs the reactor's Maven; runs with -Dgroups=integration)")
    @Timeout(value = 200, unit = TimeUnit.SECONDS)
    void compilesInProcessAndReusesTheCacheOnTheSecondRun() throws IOException {
        final Path project = project("in-process-cache");

        final MavenRun first = requiredLauncher().run(project, List.of("test-compile"), Map.of());
        assertSuccessfulBuild(first, project, "1 compiled, 0 cached");
        assertThat(first.lines()).noneMatch(line -> line.contains("Forking the packets compiler"));
        assertNoCaptureLogs(project);

        deleteTree(project.resolve("target").resolve("classes"));
        deleteTree(project.resolve("target").resolve("test-classes"));

        final MavenRun second = requiredLauncher().run(project, List.of("test-compile"), Map.of());
        assertSuccessfulBuild(second, project, "0 compiled, 1 cached");
    }

    @Test
    @DisplayName("a forked real Maven build produces the same packet sources as in-process compilation "
            + "(needs the reactor's Maven; runs with -Dgroups=integration)")
    @Timeout(value = 200, unit = TimeUnit.SECONDS)
    void forkedBuildProducesTheSameSourcesAsTheInProcessBuild() throws IOException, InterruptedException {
        final Path inProcessProject = project("comparison-in-process");
        final MavenRun inProcess = requiredLauncher().run(inProcessProject, List.of("test-compile"), Map.of());
        assertSuccessfulBuild(inProcess, inProcessProject, "1 compiled, 0 cached");

        final Path forkedProject = project("comparison-forked");
        final Map<String, String> forkProperties = new LinkedHashMap<>();
        forkProperties.put("aether.nodes.fork", "true");
        forkProperties.put("aether.nodes.forkHeap", "256m");
        final long descendantBaseline = aliveDescendantCount();
        final MavenRun forked = requiredLauncher().run(forkedProject, List.of("test-compile"), forkProperties);
        assertSuccessfulBuild(forked, forkedProject, "1 compiled, 0 cached");
        awaitDescendantsReturnToBaseline(descendantBaseline);
        assertThat(forked.lines()).contains("[INFO] Forking the packets compiler with a 256m heap");

        final Path inProcessMain = generatedMain(inProcessProject);
        final Path forkedMain = generatedMain(forkedProject);
        final Path inProcessSmap = inProcessMain.resolveSibling("HandshakePackets.java.smap");
        final Path forkedSmap = forkedMain.resolveSibling("HandshakePackets.java.smap");
        final Path inProcessTest = generatedTest(inProcessProject);
        final Path forkedTest = generatedTest(forkedProject);
        assertAll(
                "forked output is byte-identical",
                () -> assertThat(Files.mismatch(inProcessMain, forkedMain)).isEqualTo(-1L),
                () -> assertThat(Files.mismatch(inProcessSmap, forkedSmap)).isEqualTo(-1L),
                () -> assertThat(Files.mismatch(inProcessTest, forkedTest)).isEqualTo(-1L));
    }

    @ParameterizedTest(name = "fork={0}")
    @ValueSource(booleans = {false, true})
    @DisplayName("a real Maven build maps a compiler error to build failure in both execution modes "
            + "(needs the reactor's Maven; runs with -Dgroups=integration)")
    @Timeout(value = 200, unit = TimeUnit.SECONDS)
    void reportsACompilerErrorAsABuildFailure(final boolean fork) throws IOException, InterruptedException {
        final Path project = project(fork ? "failure-forked" : "failure-in-process");
        final Path badSource = project.resolve("src").resolve("main").resolve("packets").resolve("bad.packets");
        Files.writeString(
                badSource,
                "struct Position { i32 x; }\nstruct Player { Postion at; }\n",
                StandardCharsets.UTF_8);
        final Map<String, String> properties = new LinkedHashMap<>();
        if (fork) {
            properties.put("aether.nodes.fork", "true");
        }

        final long descendantBaseline = fork ? aliveDescendantCount() : 0L;
        final MavenRun run = requiredLauncher().run(project, List.of("test-compile"), properties);
        final List<String> lines = run.lines();
        final String failure = "Failed to execute goal de.splatgames.aether.nodes:aether-nodes-maven-plugin:"
                + requiredEnvironment().version()
                + ":compile (default) on project packets-consumer: packets compilation failed with 1 error";
        assertAll(
                "compiler error becomes a Maven failure",
                () -> assertThat(run.exitCode()).isEqualTo(1),
                () -> assertThat(lines).contains("[INFO] BUILD FAILURE"),
                () -> assertThat(lines).anyMatch(line -> line.startsWith("[ERROR] ")
                        && line.contains("bad.packets:2:17: error[AN0521]: cannot find type `Postion` in this scope")),
                () -> assertThat(lines).anyMatch(line -> line.contains(failure)),
                () -> assertThat(lines).noneMatch(line -> line.contains("AN0878")),
                () -> assertThat(project.resolve("target").resolve("classes")).doesNotExist(),
                () -> {
                    if (fork) {
                        assertThat(lines).contains("[INFO] Forking the packets compiler with a 512m heap");
                    } else {
                        assertThat(lines).noneMatch(line -> line.contains("Forking the packets compiler"));
                    }
                });
        if (fork) {
            awaitDescendantsReturnToBaseline(descendantBaseline);
        }
    }

    /**
     * Verifies the log, generated sources, source-root registration, and offline behavior of a successful build.
     *
     * @param run completed nested Maven run
     * @param project copied consumer project
     * @param summary expected compile/cache counts for both packet source sets
     * @throws IOException if a generated source cannot be read
     */
    private static void assertSuccessfulBuild(@NotNull final MavenRun run,
            @NotNull final Path project,
            @NotNull final String summary) throws IOException {
        final List<String> lines = run.lines();
        final String version = requiredEnvironment().version();
        final Path mainSource = generatedMain(project);
        final Path testSource = generatedTest(project);
        final Path generatedMainRoot = project.resolve("target").resolve("generated-sources").resolve("packets");
        final Path generatedTestRoot = project.resolve("target").resolve("generated-test-sources").resolve("packets");
        final Path classes = project.resolve("target").resolve("classes").resolve("generated").resolve("packets");
        final Path testClasses = project.resolve("target")
                .resolve("test-classes")
                .resolve("generated")
                .resolve("packets");
        assertAll(
                "successful real-Maven build",
                () -> assertThat(run.exitCode()).isZero(),
                () -> assertThat(lines).contains("[INFO] BUILD SUCCESS"),
                () -> assertThat(lines).contains("[INFO] --- aether-nodes:" + version
                        + ":compile (default) @ packets-consumer ---"),
                () -> assertThat(lines).contains("[INFO] --- aether-nodes:" + version
                        + ":test-compile (default) @ packets-consumer ---"),
                () -> assertThat(lines).contains("[INFO] Aether Nodes compiler packets 1.0.0 "
                        + "(de.splatgames.aether.nodes.examples.packets.PacketCompiler$Provider)"),
                () -> assertThat(lines).contains("[INFO] packets: 1 unit (" + summary + ") -> " + generatedMainRoot),
                () -> assertThat(lines).contains("[INFO] packets: 1 unit (" + summary + ") -> " + generatedTestRoot),
                () -> assertThat(Files.readString(mainSource, StandardCharsets.UTF_8)).contains(
                        "package generated.packets;",
                        "public final class HandshakePackets {",
                        "public record Handshake(int protocol, int port, Position spawn) {",
                        "public static final int FIXED_SIZE = 18;"),
                () -> assertThat(mainSource.resolveSibling("HandshakePackets.java.smap")).isRegularFile(),
                () -> assertThat(Files.readString(testSource, StandardCharsets.UTF_8))
                        .contains("public record Echo(int nonce) {"),
                () -> assertThat(classes.resolve("HandshakePackets.class")).isRegularFile(),
                () -> assertThat(classes.resolve("HandshakePackets$Handshake.class")).isRegularFile(),
                () -> assertThat(classes.resolve("HandshakePackets$Position.class")).isRegularFile(),
                () -> assertThat(testClasses.resolve("EchoPackets.class")).isRegularFile(),
                () -> assertThat(lines).noneMatch(line -> line.contains("AN0878")),
                () -> assertThat(lines).noneMatch(line -> line.contains("Downloading")));
    }

    /**
     * Copies the immutable packet fixture to one fresh child-project directory.
     *
     * @param name unique scenario directory name
     * @return copied project root
     * @throws IOException if a fixture file cannot be copied
     */
    @NotNull
    private static Path project(@NotNull final String name) throws IOException {
        final ItEnvironment current = requiredEnvironment();
        final Path source = current.projects().resolve("packets");
        final Path target = current.work().resolve(name).resolve("project").toAbsolutePath().normalize();
        Files.walkFileTree(source, new CopyingVisitor(source, target));
        return target;
    }

    /**
     * Locates the generated main packet source in one copied project.
     *
     * @param project copied project root
     * @return generated main source path
     */
    @NotNull
    private static Path generatedMain(@NotNull final Path project) {
        return project.resolve("target")
                .resolve("generated-sources")
                .resolve("packets")
                .resolve("generated")
                .resolve("packets")
                .resolve("HandshakePackets.java");
    }

    /**
     * Locates the generated test packet source in one copied project.
     *
     * @param project copied project root
     * @return generated test source path
     */
    @NotNull
    private static Path generatedTest(@NotNull final Path project) {
        return project.resolve("target")
                .resolve("generated-test-sources")
                .resolve("packets")
                .resolve("generated")
                .resolve("packets")
                .resolve("EchoPackets.java");
    }

    /**
     * Returns the environment installed by {@link #prepare()}.
     *
     * @return prepared integration-test environment
     * @throws NullPointerException if class setup did not complete
     */
    @NotNull
    private static ItEnvironment requiredEnvironment() {
        return Objects.requireNonNull(PacketsConsumerBuildTest.environment, "environment");
    }

    /**
     * Returns the launcher installed by {@link #prepare()}.
     *
     * @return prepared nested-Maven launcher
     * @throws NullPointerException if class setup did not complete
     */
    @NotNull
    private static MavenLauncher requiredLauncher() {
        return Objects.requireNonNull(PacketsConsumerBuildTest.launcher, "launcher");
    }

    /**
     * Verifies that the launcher leaves no transient diagnostic capture beside a copied project.
     *
     * @param project copied project root
     * @throws IOException if the copied-project directory cannot be listed
     */
    private static void assertNoCaptureLogs(@NotNull final Path project) throws IOException {
        final Path parent = Objects.requireNonNull(project.getParent(), "copied-project parent");
        final List<Path> logs;
        try (final Stream<Path> entries = Files.list(parent)) {
            logs = entries.filter(path -> {
                final String name = path.getFileName().toString();
                return name.startsWith("maven-") && name.endsWith(".log");
            }).toList();
        }
        assertThat(logs).isEmpty();
    }

    /**
     * Counts live child processes of the Surefire JVM.
     *
     * @return count of currently live descendants
     */
    private static long aliveDescendantCount() {
        return ProcessHandle.current().descendants().filter(ProcessHandle::isAlive).count();
    }

    /**
     * Waits boundedly for child processes started by a forked nested build to leave the Surefire process tree.
     *
     * @param baseline live descendant count observed before the nested build
     * @throws InterruptedException if the test thread is interrupted while polling
     */
    private static void awaitDescendantsReturnToBaseline(final long baseline) throws InterruptedException {
        final long deadline = System.nanoTime() + DESCENDANT_REAP_TIMEOUT.toNanos();
        while (aliveDescendantCount() > baseline && System.nanoTime() - deadline < 0L) {
            new CountDownLatch(1).await(10L, TimeUnit.MILLISECONDS);
        }
        assertThat(aliveDescendantCount())
                .as("forked worker exited within %s", DESCENDANT_REAP_TIMEOUT)
                .isLessThanOrEqualTo(baseline);
    }

    /**
     * Deletes one generated tree without following symbolic links.
     *
     * @param root generated tree root
     * @throws IOException if a generated entry cannot be removed
     */
    private static void deleteTree(@NotNull final Path root) throws IOException {
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS)) {
            Files.walkFileTree(root, new DeletingVisitor());
        }
    }

    /**
     * Copies a fixture tree while preserving its relative layout.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CopyingVisitor extends SimpleFileVisitor<Path> {

        /**
         * Source tree root.
         */
        @NotNull
        private final Path source;

        /**
         * Destination tree root.
         */
        @NotNull
        private final Path target;

        /**
         * Creates a copying visitor for one source and destination pair.
         *
         * @param source fixture tree root
         * @param target copied project root
         * @throws NullPointerException if an argument is {@code null}
         */
        private CopyingVisitor(@NotNull final Path source, @NotNull final Path target) {
            this.source = Objects.requireNonNull(source, "source");
            this.target = Objects.requireNonNull(target, "target");
        }

        /**
         * Creates the corresponding destination directory before its children are visited.
         *
         * @param directory source directory
         * @param attributes source directory attributes
         * @return {@link FileVisitResult#CONTINUE}
         * @throws IOException if the destination directory cannot be created
         */
        @Override
        @NotNull
        public FileVisitResult preVisitDirectory(@NotNull final Path directory,
                @NotNull final BasicFileAttributes attributes) throws IOException {
            Files.createDirectories(this.target.resolve(this.source.relativize(directory)));
            return FileVisitResult.CONTINUE;
        }

        /**
         * Copies one fixture file to its corresponding destination.
         *
         * @param file source file
         * @param attributes source file attributes
         * @return {@link FileVisitResult#CONTINUE}
         * @throws IOException if the file cannot be copied
         */
        @Override
        @NotNull
        public FileVisitResult visitFile(@NotNull final Path file,
                @NotNull final BasicFileAttributes attributes) throws IOException {
            Files.copy(
                    file,
                    this.target.resolve(this.source.relativize(file)),
                    StandardCopyOption.REPLACE_EXISTING);
            return FileVisitResult.CONTINUE;
        }
    }

    /**
     * Deletes visited files before their containing directories without following symbolic links.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DeletingVisitor extends SimpleFileVisitor<Path> {

        /**
         * Deletes one file or symbolic link.
         *
         * @param file generated file
         * @param attributes generated-file attributes
         * @return {@link FileVisitResult#CONTINUE}
         * @throws IOException if the entry cannot be deleted
         */
        @Override
        @NotNull
        public FileVisitResult visitFile(@NotNull final Path file,
                @NotNull final BasicFileAttributes attributes) throws IOException {
            Files.delete(file);
            return FileVisitResult.CONTINUE;
        }

        /**
         * Propagates a traversal failure or deletes an emptied directory.
         *
         * @param directory emptied generated directory
         * @param exception traversal failure, or {@code null} after a successful visit
         * @return {@link FileVisitResult#CONTINUE}
         * @throws IOException if traversal failed or the directory cannot be deleted
         */
        @Override
        @NotNull
        public FileVisitResult postVisitDirectory(@NotNull final Path directory,
                @Nullable final IOException exception) throws IOException {
            if (exception != null) {
                throw exception;
            }
            Files.delete(directory);
            return FileVisitResult.CONTINUE;
        }
    }
}

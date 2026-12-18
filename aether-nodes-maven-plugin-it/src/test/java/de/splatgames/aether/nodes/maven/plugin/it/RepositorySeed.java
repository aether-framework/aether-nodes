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
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Seeds an isolated Maven repository with the artifacts produced by the current reactor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MavenLauncher
 */
final class RepositorySeed {

    /**
     * Group directory of the framework inside a repository.
     */
    static final String GROUP_PATH = "de/splatgames/aether/nodes";

    /**
     * Framework artifacts required for a plugin execution and its example provider.
     */
    private static final Set<String> REQUIRED_ARTIFACTS = Set.of(
            "aether-nodes-core",
            "aether-nodes-driver",
            "aether-nodes-examples",
            "aether-nodes-json",
            "aether-nodes-maven-plugin",
            "aether-nodes-process");

    /**
     * Parent artifact id used by every framework module POM.
     */
    private static final String PARENT_ARTIFACT = "aether-nodes-parent";

    /**
     * Artifact id of the test-only module that owns this seeder.
     */
    private static final String INTEGRATION_TEST_ARTIFACT = "aether-nodes-maven-plugin-it";

    /**
     * Prevents instantiation of the repository seeder.
     */
    private RepositorySeed() {
    }

    /**
     * Copies every reactor jar on the test class path, its module POM, and the parent POM into {@code head}.
     *
     * <p>The private head shadows every framework artifact visible in {@code tail}. Every framework directory left by
     * a prior Maven install, including a POM-only artifact such as the BOM, is rejected when it is absent from the
     * current reactor class path rather than allowed to leak into the test.
     *
     * @param head private repository written by the integration test
     * @param version reactor artifact version
     * @param tail outer build's local repository, used read-only by the nested build
     * @return seeded artifact ids in lexicographic order
     * @throws IOException if a repository directory cannot be listed or an artifact cannot be copied
     * @throws NullPointerException if an argument is {@code null}
     * @throws AssertionError if a reactor entry has an unexpected layout or the seed is incomplete
     */
    @NotNull
    static @Unmodifiable List<String> seed(@NotNull final Path head,
            @NotNull final String version,
            @NotNull final Path tail) throws IOException {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(tail, "tail");

        final List<ArtifactSource> sources = reactorArtifacts(version);
        final TreeSet<String> artifactIds = new TreeSet<>();
        for (final ArtifactSource source : sources) {
            final Path artifactDirectory = head.resolve(GROUP_PATH)
                    .resolve(source.artifactId())
                    .resolve(version);
            Files.createDirectories(artifactDirectory);
            Files.copy(
                    source.jar(),
                    artifactDirectory.resolve(source.artifactId() + "-" + version + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
            Files.copy(
                    source.pom(),
                    artifactDirectory.resolve(source.artifactId() + "-" + version + ".pom"),
                    StandardCopyOption.REPLACE_EXISTING);
            artifactIds.add(source.artifactId());
        }
        assertRequiredArtifacts(artifactIds);
        copyParentPom(head, version, sources.getFirst().parentPom());
        assertTailIsShadowed(tail, artifactIds);
        return List.copyOf(artifactIds);
    }

    /**
     * Finds reactor artifacts on the Surefire class path and validates Maven's expected reactor layout.
     *
     * @param version reactor artifact version
     * @return validated artifact sources in class-path order
     * @throws AssertionError if an entry uses a class directory or does not match the reactor layout
     */
    @NotNull
    private static List<ArtifactSource> reactorArtifacts(@NotNull final String version) {
        final String classPath = System.getProperty("java.class.path");
        if (classPath == null) {
            throw new AssertionError("java.class.path is not set");
        }
        final String suffix = "-" + version + ".jar";
        final List<ArtifactSource> sources = new ArrayList<>();
        for (final String entry : classPath.split(Pattern.quote(File.pathSeparator), -1)) {
            if (entry.isEmpty()) {
                continue;
            }
            final Path path;
            try {
                path = Path.of(entry).toAbsolutePath().normalize();
            } catch (final InvalidPathException exception) {
                throw new AssertionError("invalid java.class.path entry " + entry, exception);
            }
            rejectClassDirectory(path);
            final String fileName = path.getFileName().toString();
            if (!fileName.startsWith("aether-nodes-") || !fileName.endsWith(suffix)) {
                continue;
            }
            final String artifactId = fileName.substring(0, fileName.length() - suffix.length());
            sources.add(validateArtifact(path, artifactId));
        }
        return List.copyOf(sources);
    }

    /**
     * Rejects an upstream reactor dependency represented by compiled classes instead of its verified jar.
     *
     * <p>The integration module's own empty output directory is not an artifact source and may appear on Surefire's
     * class path without affecting the seed.
     *
     * @param path one class-path entry
     * @throws AssertionError if {@code path} is an upstream module's {@code target/classes} directory
     */
    private static void rejectClassDirectory(@NotNull final Path path) {
        final Path target = path.getParent();
        final Path module = target == null ? null : target.getParent();
        if (Files.isDirectory(path)
                && path.getFileName().toString().equals("classes")
                && target != null
                && target.getFileName().toString().equals("target")
                && module != null
                && module.getFileName().toString().startsWith("aether-nodes-")
                && !module.getFileName().toString().equals(INTEGRATION_TEST_ARTIFACT)) {
            throw new AssertionError("run the verify phase: " + path + " is a class directory, not a jar");
        }
    }

    /**
     * Validates the path relationship among one reactor jar, its module directory, and both POMs.
     *
     * @param jar candidate reactor jar
     * @param artifactId artifact id derived from the jar name
     * @return validated paths needed by the seed operation
     * @throws AssertionError if the candidate does not use the reactor's target layout
     */
    @NotNull
    private static ArtifactSource validateArtifact(@NotNull final Path jar, @NotNull final String artifactId) {
        final Path target = jar.getParent();
        final Path module = target == null ? null : target.getParent();
        final Path modulePom = module == null ? null : module.resolve("pom.xml");
        final Path parentPom = module == null || module.getParent() == null
                ? null
                : module.getParent().resolve("pom.xml");
        if (!Files.isRegularFile(jar)
                || target == null
                || !target.getFileName().toString().equals("target")
                || module == null
                || !module.getFileName().toString().equals(artifactId)
                || modulePom == null
                || !Files.isRegularFile(modulePom)
                || parentPom == null
                || !Files.isRegularFile(parentPom)) {
            throw new AssertionError(jar + " is not a reactor artifact; build with verify and never install");
        }
        return new ArtifactSource(artifactId, jar, modulePom, parentPom);
    }

    /**
     * Verifies that the class path contains the plugin and every framework artifact needed to execute it.
     *
     * @param artifactIds ids discovered on the class path
     * @throws AssertionError if any required artifact is absent
     */
    private static void assertRequiredArtifacts(@NotNull final Set<String> artifactIds) {
        final TreeSet<String> missing = new TreeSet<>(REQUIRED_ARTIFACTS);
        missing.removeAll(artifactIds);
        if (!missing.isEmpty()) {
            throw new AssertionError("reactor seed is missing required artifacts " + missing);
        }
    }

    /**
     * Copies the single reactor parent POM into the private repository.
     *
     * @param head private repository
     * @param version reactor version
     * @param source reactor root POM
     * @throws IOException if the parent directory or copy cannot be created
     */
    private static void copyParentPom(@NotNull final Path head,
            @NotNull final String version,
            @NotNull final Path source) throws IOException {
        final Path parentDirectory = head.resolve(GROUP_PATH).resolve(PARENT_ARTIFACT).resolve(version);
        Files.createDirectories(parentDirectory);
        Files.copy(
                source,
                parentDirectory.resolve(PARENT_ARTIFACT + "-" + version + ".pom"),
                StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Rejects every framework artifact left by a prior Maven install that the private head does not shadow.
     *
     * @param tail outer build's local repository
     * @param artifactIds ids copied into the private head
     * @throws IOException if the framework group directory cannot be listed
     * @throws AssertionError if an installed framework artifact is absent from the seed
     */
    private static void assertTailIsShadowed(@NotNull final Path tail,
            @NotNull final Set<String> artifactIds) throws IOException {
        final Path tailGroup = tail.resolve(GROUP_PATH);
        if (!Files.isDirectory(tailGroup)) {
            return;
        }
        final List<Path> installed;
        try (final Stream<Path> children = Files.list(tailGroup)) {
            installed = children.filter(Files::isDirectory).sorted().toList();
        }
        for (final Path directory : installed) {
            final String artifactId = directory.getFileName().toString();
            if (artifactId.startsWith("aether-nodes-")
                    && !artifactId.equals(PARENT_ARTIFACT)
                    && !artifactIds.contains(artifactId)) {
                throw new AssertionError(directory
                        + " is an installed framework artifact from a prior Maven install");
            }
        }
    }

    /**
     * Carries the validated source paths for one reactor artifact.
     *
     * @param artifactId Maven artifact id
     * @param jar verified reactor jar
     * @param pom module POM belonging to the jar
     * @param parentPom reactor parent POM
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ArtifactSource(@NotNull String artifactId,
            @NotNull Path jar,
            @NotNull Path pom,
            @NotNull Path parentPom) {
    }
}

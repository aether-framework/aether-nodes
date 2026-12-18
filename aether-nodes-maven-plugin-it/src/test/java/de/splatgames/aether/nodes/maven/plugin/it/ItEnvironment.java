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
import org.junit.jupiter.api.Assumptions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Holds the reactor and tool paths supplied to the real-Maven integration test.
 *
 * @param mavenHome Maven installation that runs the outer reactor
 * @param localRepository local repository used as the read-only tail
 * @param version reactor artifact version
 * @param projects fixture-project directory
 * @param work disposable integration-test work directory
 * @param resourcesPluginVersion resources-plugin version already available to the outer build
 * @param compilerPluginVersion compiler-plugin version already available to the outer build
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MavenLauncher
 */
record ItEnvironment(@NotNull Path mavenHome,
        @NotNull Path localRepository,
        @NotNull String version,
        @NotNull Path projects,
        @NotNull Path work,
        @NotNull String resourcesPluginVersion,
        @NotNull String compilerPluginVersion) {

    /**
     * Property carrying the Maven installation.
     */
    private static final String MAVEN_HOME_PROPERTY = "aether.it.maven.home";

    /**
     * Property carrying the local repository selected by Maven.
     */
    private static final String LOCAL_REPOSITORY_PROPERTY = "aether.it.local.repository";

    /**
     * Property carrying the reactor version.
     */
    private static final String VERSION_PROPERTY = "aether.it.version";

    /**
     * Property carrying the fixture-project directory.
     */
    private static final String PROJECTS_PROPERTY = "aether.it.projects";

    /**
     * Property carrying the disposable work directory.
     */
    private static final String WORK_PROPERTY = "aether.it.work";

    /**
     * Property carrying the resources-plugin version.
     */
    private static final String RESOURCES_VERSION_PROPERTY = "aether.it.resources.version";

    /**
     * Property carrying the compiler-plugin version.
     */
    private static final String COMPILER_VERSION_PROPERTY = "aether.it.compiler.version";

    /**
     * Message shown when the integration test is started outside Maven.
     */
    private static final String MAVEN_REQUIRED_MESSAGE = "needs the Maven that runs the reactor; run mvn -B -pl "
            + "aether-nodes-maven-plugin-it -am verify -Dgroups=integration";

    /**
     * Reads and validates the system properties prepared by Surefire.
     *
     * <p>An IDE invocation without the Maven-home property is aborted. Once that property is present, every missing,
     * uninterpolated, malformed, or unusable value is an assertion failure so the selected integration run cannot
     * become a false green.
     *
     * @return validated integration-test environment
     * @throws org.opentest4j.TestAbortedException if the test is started outside a Maven reactor
     * @throws AssertionError if Maven supplied an unusable property or path
     */
    @NotNull
    static ItEnvironment require() {
        final String mavenHomeValue = System.getProperty(MAVEN_HOME_PROPERTY);
        if (mavenHomeValue == null) {
            Assumptions.abort(MAVEN_REQUIRED_MESSAGE);
        }
        final Path mavenHome = propertyPath(MAVEN_HOME_PROPERTY, requireValue(MAVEN_HOME_PROPERTY, mavenHomeValue));
        validateMavenHome(mavenHome, mavenHomeValue);

        final Path localRepository = resolveLocalRepository();
        final String version = requiredProperty(VERSION_PROPERTY);
        final Path projects = propertyPath(PROJECTS_PROPERTY, requiredProperty(PROJECTS_PROPERTY));
        if (!Files.isDirectory(projects)) {
            throw new AssertionError(PROJECTS_PROPERTY + "=" + projects + " is not a directory");
        }
        final Path work = propertyPath(WORK_PROPERTY, requiredProperty(WORK_PROPERTY));
        final String resourcesVersion = requiredProperty(RESOURCES_VERSION_PROPERTY);
        final String compilerVersion = requiredProperty(COMPILER_VERSION_PROPERTY);
        return new ItEnvironment(
                mavenHome,
                localRepository,
                version,
                projects,
                work,
                resourcesVersion,
                compilerVersion);
    }

    /**
     * Chooses and validates the repository used as the nested build's read-only tail.
     *
     * @return existing local repository directory
     * @throws AssertionError if the selected repository is missing or not a directory
     */
    @NotNull
    private static Path resolveLocalRepository() {
        final String configured = System.getProperty(LOCAL_REPOSITORY_PROPERTY);
        final Path repository;
        final String source;
        if (isAbsentInterpolation(configured)) {
            final String userConfigured = System.getProperty("maven.repo.local");
            if (userConfigured == null || userConfigured.isEmpty()) {
                final String userHome = requiredProperty("user.home");
                repository = propertyPath("user.home", userHome).resolve(".m2").resolve("repository");
                source = "user.home";
            } else {
                repository = propertyPath("maven.repo.local", requireValue("maven.repo.local", userConfigured));
                source = "maven.repo.local";
            }
        } else {
            repository = propertyPath(
                    LOCAL_REPOSITORY_PROPERTY,
                    requireValue(LOCAL_REPOSITORY_PROPERTY, configured));
            source = LOCAL_REPOSITORY_PROPERTY;
        }
        if (!Files.isDirectory(repository)) {
            throw new AssertionError(source + "=" + repository + " is not a directory");
        }
        return repository;
    }

    /**
     * Reports whether Maven left an optional expression uninterpolated or empty.
     *
     * @param value property value, or {@code null} when absent
     * @return {@code true} when fallback resolution is required
     */
    private static boolean isAbsentInterpolation(@Nullable final String value) {
        return value == null || value.isEmpty() || "null".equals(value) || value.contains("${");
    }

    /**
     * Reads one mandatory non-path property.
     *
     * @param name system-property name
     * @return interpolated, nonempty property value
     * @throws AssertionError if the property is absent, empty, or uninterpolated
     */
    @NotNull
    private static String requiredProperty(@NotNull final String name) {
        return requireValue(name, System.getProperty(name));
    }

    /**
     * Validates one mandatory property value while preserving its original spelling in failures.
     *
     * @param name system-property name
     * @param value property value, or {@code null} when absent
     * @return interpolated, nonempty value
     * @throws AssertionError if the value is absent, empty, or uninterpolated
     */
    @NotNull
    private static String requireValue(@NotNull final String name, @Nullable final String value) {
        if (value == null || value.isEmpty() || value.contains("${")) {
            throw new AssertionError(name + " has unusable value " + String.valueOf(value));
        }
        return value;
    }

    /**
     * Converts a validated property value to a path with an assertion-oriented failure.
     *
     * @param name system-property name
     * @param value path spelling
     * @return path represented by {@code value}
     * @throws AssertionError if {@code value} is not a valid path on the host
     */
    @NotNull
    private static Path propertyPath(@NotNull final String name, @NotNull final String value) {
        try {
            return Path.of(value);
        } catch (final InvalidPathException exception) {
            throw new AssertionError(name + " has invalid path value " + value, exception);
        }
    }

    /**
     * Verifies the files required to invoke the selected Maven distribution directly.
     *
     * @param mavenHome Maven installation directory
     * @param value original property value for diagnostics
     * @throws AssertionError if the classworlds configuration or unique boot jar is unavailable
     */
    private static void validateMavenHome(@NotNull final Path mavenHome, @NotNull final String value) {
        final Path configuration = mavenHome.resolve("bin").resolve("m2.conf");
        if (!Files.isRegularFile(configuration)) {
            throw new AssertionError(MAVEN_HOME_PROPERTY + "=" + value + " has no bin/m2.conf");
        }
        final Path boot = mavenHome.resolve("boot");
        final List<Path> classworlds;
        try (final Stream<Path> entries = Files.list(boot)) {
            classworlds = entries
                    .filter(Files::isRegularFile)
                    .filter(path -> {
                        final String name = path.getFileName().toString();
                        return name.startsWith("plexus-classworlds-") && name.endsWith(".jar");
                    })
                    .sorted()
                    .toList();
        } catch (final IOException exception) {
            throw new AssertionError(MAVEN_HOME_PROPERTY + "=" + value + " has unreadable boot directory", exception);
        }
        if (classworlds.size() != 1) {
            throw new AssertionError(MAVEN_HOME_PROPERTY + "=" + value + " has " + classworlds.size()
                    + " plexus-classworlds boot jars: " + classworlds);
        }
    }
}

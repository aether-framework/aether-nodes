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

package de.splatgames.aether.nodes.intellij;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.FileNotFoundException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Locates the Java executable and language-server jar used by the plugin process.
 *
 * <p>An explicit, non-blank override is authoritative. An invalid override fails instead of silently using the default,
 * so a misspelled path remains visible to the user. Symbolic links to regular files are accepted; returned paths retain
 * their original spelling and are not normalized. All operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExampleClientDescriptor
 */
final class ExampleServerLocation {

    /**
     * Prevents construction of the stateless location functions.
     */
    private ExampleServerLocation() {
    }

    /**
     * Locates the Java executable from an override or the running IDE's Java home.
     *
     * @param configuredHome optional Java-home override; a blank value is treated as absent
     * @param runtimeHome Java home of the running IDE
     * @param windows whether the host uses the {@code java.exe} executable name
     * @return the existing regular-file executable without path normalization
     * @throws FileNotFoundException if the configured Java home has an invalid path or the selected home has no
     *                               executable
     * @throws NullPointerException if {@code runtimeHome} is {@code null}
     */
    @NotNull
    static Path javaExecutable(@Nullable final String configuredHome, @NotNull final String runtimeHome,
                               final boolean windows) throws FileNotFoundException {
        Objects.requireNonNull(runtimeHome, "runtimeHome");
        final String executable = windows ? "java.exe" : "java";
        if (configuredHome != null && !configuredHome.isBlank()) {
            final String home = configuredHome.strip();
            final Path candidate;
            try {
                candidate = Path.of(home, "bin", executable);
            } catch (final InvalidPathException ignored) {
                throw invalidOverride(ExampleIdentity.JAVA_HOME_VARIABLE, home, "a Java 25 home");
            }
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            throw new FileNotFoundException(ExampleIdentity.JAVA_HOME_VARIABLE + " is " + home + ", but "
                    + candidate + " does not exist.");
        }

        final Path candidate = Path.of(runtimeHome, "bin", executable);
        if (Files.isRegularFile(candidate)) {
            return candidate;
        }
        throw new FileNotFoundException("The IDE runtime " + runtimeHome + " has no " + Path.of("bin", executable)
                + ". Set " + ExampleIdentity.JAVA_HOME_VARIABLE + " to a Java 25 installation.");
    }

    /**
     * Locates the language-server jar from an override or the plugin installation.
     *
     * @param configuredJar optional server-jar override; a blank value is treated as absent
     * @param pluginDirectory plugin installation directory, or {@code null} when the plugin descriptor is unavailable
     * @return the existing regular-file jar without path normalization
     * @throws FileNotFoundException if the override has an invalid or relative path or the selected jar is not a
     *                               regular file
     */
    @NotNull
    static Path serverJar(@Nullable final String configuredJar, @Nullable final Path pluginDirectory)
            throws FileNotFoundException {
        if (configuredJar != null && !configuredJar.isBlank()) {
            final String value = configuredJar.strip();
            final Path candidate;
            try {
                candidate = Path.of(value);
            } catch (final InvalidPathException ignored) {
                throw invalidOverride(ExampleIdentity.SERVER_JAR_VARIABLE, value,
                        "an absolute language-server jar path");
            }
            if (!candidate.isAbsolute()) {
                throw new FileNotFoundException(ExampleIdentity.SERVER_JAR_VARIABLE + " is " + value
                        + "; an absolute path is required.");
            }
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            if (Files.exists(candidate)) {
                throw new FileNotFoundException(ExampleIdentity.SERVER_JAR_VARIABLE + " is " + value
                        + ", but it is not a regular file.");
            }
            throw new FileNotFoundException(ExampleIdentity.SERVER_JAR_VARIABLE + " is " + value
                    + ", but that file does not exist.");
        }

        if (pluginDirectory == null) {
            throw missingServer("the plugin directory (unknown)");
        }
        final Path candidate = pluginDirectory.resolve(ExampleIdentity.SERVER_DIRECTORY)
                .resolve(ExampleIdentity.SERVER_JAR_NAME);
        if (Files.isRegularFile(candidate)) {
            return candidate;
        }
        throw missingServer(candidate.toString());
    }

    /**
     * Constructs the standard-I/O server command in process-launch order.
     *
     * @param java Java executable
     * @param jar language-server jar
     * @return an unmodifiable four-element command
     * @throws NullPointerException if {@code java} or {@code jar} is {@code null}
     */
    @NotNull
    static @Unmodifiable List<String> command(@NotNull final Path java, @NotNull final Path jar) {
        Objects.requireNonNull(java, "java");
        Objects.requireNonNull(jar, "jar");
        return List.of(java.toString(), "-jar", jar.toString(), "--stdio");
    }

    /**
     * Creates the actionable message used for an override that the file system cannot parse.
     *
     * @param variable environment variable holding the malformed override
     * @param value malformed override spelling after trimming
     * @param remedy value shape that fixes the override
     * @return a file-not-found exception with the override remedy
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static FileNotFoundException invalidOverride(@NotNull final String variable, @NotNull final String value,
                                                         @NotNull final String remedy) {
        Objects.requireNonNull(variable, "variable");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(remedy, "remedy");
        return new FileNotFoundException(variable + " is " + value + ", but it is not a valid path; set it to "
                + remedy + ".");
    }

    /**
     * Creates the actionable message used for a missing bundled server.
     *
     * @param location expected location or the unknown-plugin-directory description
     * @return a file-not-found exception with the server override remedy
     * @throws NullPointerException if {@code location} is {@code null}
     */
    @NotNull
    private static FileNotFoundException missingServer(@NotNull final String location) {
        Objects.requireNonNull(location, "location");
        return new FileNotFoundException("The language server jar was not found at " + location
                + ". Build the plugin with the server jar present, or set " + ExampleIdentity.SERVER_JAR_VARIABLE
                + " to its absolute path.");
    }
}

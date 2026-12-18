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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Verifies server process location and command construction without loading the IntelliJ Platform.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExampleServerLocationTest {

    @Test
    @DisplayName("uses the IDE runtime Java executable when no override is configured")
    void usesRuntimeJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java"));

        final Path result = ExampleServerLocation.javaExecutable(null, temporary.toString(), false);

        assertEquals(java, result);
    }

    @Test
    @DisplayName("uses java.exe on Windows")
    void usesWindowsExecutable(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java.exe"));

        final Path result = ExampleServerLocation.javaExecutable(null, temporary.toString(), true);

        assertEquals(java, result);
    }

    @Test
    @DisplayName("rejects java without the Windows executable suffix on Windows")
    void rejectsUnixExecutableOnWindows(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java"));

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.javaExecutable(null, temporary.toString(), true));

        assertEquals("The IDE runtime " + temporary + " has no " + Path.of("bin", "java.exe")
                + ". Set AETHER_NODES_CONF_JAVA_HOME to a Java 25 installation.", failure.getMessage());
    }

    @Test
    @DisplayName("prefers a configured Java home over a valid IDE runtime")
    void prefersConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = temporary.resolve("configured");
        final Path configuredJava = Files.createFile(
                Files.createDirectories(configured.resolve("bin")).resolve("java"));
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));

        final Path result = ExampleServerLocation.javaExecutable(configured.toString(), runtime.toString(), false);

        assertEquals(configuredJava, result);
    }

    @Test
    @DisplayName("reports an invalid configured Java home without falling back")
    void rejectsMissingConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createDirectory(temporary.resolve("x"));
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.javaExecutable(configured.toString(), runtime.toString(), false));

        assertEquals("AETHER_NODES_CONF_JAVA_HOME is " + configured + ", but "
                + configured.resolve("bin").resolve("java") + " does not exist.", failure.getMessage());
    }

    @Test
    @DisplayName("treats a blank configured Java home as absent")
    void ignoresBlankConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path java = Files.createFile(Files.createDirectories(temporary.resolve("bin")).resolve("java"));

        final Path result = ExampleServerLocation.javaExecutable("   ", temporary.toString(), false);

        assertEquals(java, result);
    }

    @Test
    @DisplayName("strips a configured Java home before locating its executable")
    void stripsConfiguredJavaHome(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = temporary.resolve("configured");
        final Path configuredJava = Files.createFile(
                Files.createDirectories(configured.resolve("bin")).resolve("java"));
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));

        final Path result = ExampleServerLocation.javaExecutable("  " + configured + "  ", runtime.toString(), false);

        assertEquals(configuredJava, result);
    }

    @Test
    @DisplayName("reports a syntactically invalid configured Java home")
    void rejectsInvalidConfiguredJava(@TempDir @NotNull final Path temporary) throws Exception {
        final Path runtime = temporary.resolve("runtime");
        Files.createFile(Files.createDirectories(runtime.resolve("bin")).resolve("java"));
        final String configured = "invalid\0home";

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.javaExecutable(configured, runtime.toString(), false));

        assertEquals("AETHER_NODES_CONF_JAVA_HOME is " + configured
                + ", but it is not a valid path; set it to a Java 25 home.", failure.getMessage());
    }

    @Test
    @DisplayName("reports an IDE runtime without a Java executable")
    void rejectsRuntimeWithoutJava(@TempDir @NotNull final Path temporary) {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.javaExecutable(null, temporary.toString(), false));

        assertEquals("The IDE runtime " + temporary + " has no " + Path.of("bin", "java")
                + ". Set AETHER_NODES_CONF_JAVA_HOME to a Java 25 installation.", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a null IDE runtime home")
    void rejectsNullRuntimeHome() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> ExampleServerLocation.javaExecutable(null, null, false));

        assertEquals("runtimeHome", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a Java executable path that is a directory")
    void rejectsJavaDirectory(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createDirectories(temporary.resolve("bin").resolve("java"));

        assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.javaExecutable(null, temporary.toString(), false));
    }

    @Test
    @DisplayName("rejects a relative configured server jar")
    void rejectsRelativeServerJar() {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.serverJar("relative/server.jar", null));

        assertEquals("AETHER_NODES_CONF_SERVER_JAR is relative/server.jar; an absolute path is required.",
                failure.getMessage());
    }

    @Test
    @DisplayName("prefers a configured server jar over the bundled jar")
    void prefersConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createFile(temporary.resolve("configured.jar"));
        final Path plugin = temporary.resolve("plugin");
        Files.createFile(Files.createDirectories(plugin.resolve("server"))
                .resolve("aether-nodes-examples-conf-server.jar"));

        final Path result = ExampleServerLocation.serverJar(configured.toString(), plugin);

        assertEquals(configured, result);
    }

    @Test
    @DisplayName("treats a blank configured server jar as absent")
    void ignoresBlankConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path jar = Files.createFile(Files.createDirectories(temporary.resolve("server"))
                .resolve("aether-nodes-examples-conf-server.jar"));

        final Path result = ExampleServerLocation.serverJar("   ", temporary);

        assertEquals(jar, result);
    }

    @Test
    @DisplayName("strips a configured server jar before locating it")
    void stripsConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createFile(temporary.resolve("configured.jar"));

        final Path result = ExampleServerLocation.serverJar("  " + configured + "  ", null);

        assertEquals(configured, result);
    }

    @Test
    @DisplayName("reports a syntactically invalid configured server jar")
    void rejectsInvalidConfiguredServerJar() {
        final String configured = "invalid\0server.jar";

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.serverJar(configured, null));

        assertEquals("AETHER_NODES_CONF_SERVER_JAR is " + configured
                + ", but it is not a valid path; set it to an absolute language-server jar path.",
                failure.getMessage());
    }

    @Test
    @DisplayName("reports a missing configured server jar without falling back")
    void rejectsMissingConfiguredServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = temporary.resolve("missing.jar").toAbsolutePath();
        final Path plugin = temporary.resolve("plugin");
        Files.createFile(Files.createDirectories(plugin.resolve("server"))
                .resolve("aether-nodes-examples-conf-server.jar"));

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.serverJar(configured.toString(), plugin));

        assertEquals("AETHER_NODES_CONF_SERVER_JAR is " + configured + ", but that file does not exist.",
                failure.getMessage());
    }

    @Test
    @DisplayName("reports a configured server-jar directory as not a regular file")
    void rejectsConfiguredServerJarDirectory(@TempDir @NotNull final Path temporary) throws Exception {
        final Path configured = Files.createDirectory(temporary.resolve("configured.jar")).toAbsolutePath();

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.serverJar(configured.toString(), null));

        assertEquals("AETHER_NODES_CONF_SERVER_JAR is " + configured + ", but it is not a regular file.",
                failure.getMessage());
    }

    @Test
    @DisplayName("uses the server jar bundled below the plugin directory")
    void usesBundledServerJar(@TempDir @NotNull final Path temporary) throws Exception {
        final Path jar = Files.createFile(Files.createDirectories(temporary.resolve("server"))
                .resolve("aether-nodes-examples-conf-server.jar"));

        final Path result = ExampleServerLocation.serverJar(null, temporary);

        assertEquals(jar, result);
    }

    @Test
    @DisplayName("accepts a bundled server symbolic link when supported")
    void acceptsBundledServerJarSymbolicLink(@TempDir @NotNull final Path temporary) throws Exception {
        final Path target = Files.createFile(temporary.resolve("server.jar"));
        final Path link = Files.createDirectories(temporary.resolve("server"))
                .resolve("aether-nodes-examples-conf-server.jar");
        try {
            Files.createSymbolicLink(link, target);
        } catch (final IOException | SecurityException | UnsupportedOperationException exception) {
            assumeTrue(false, "symbolic links are unavailable: " + exception.getMessage());
            return;
        }

        final Path result = ExampleServerLocation.serverJar(null, temporary);

        assertEquals(link, result);
    }

    @Test
    @DisplayName("reports the expected bundled server path when it is absent")
    void reportsMissingBundledServerJar(@TempDir @NotNull final Path temporary) {
        final Path expected = temporary.resolve("server").resolve("aether-nodes-examples-conf-server.jar");

        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.serverJar(null, temporary));

        assertEquals("The language server jar was not found at " + expected
                + ". Build the plugin with the server jar present, or set AETHER_NODES_CONF_SERVER_JAR "
                + "to its absolute path.", failure.getMessage());
    }

    @Test
    @DisplayName("reports an unknown plugin directory when no descriptor is available")
    void reportsUnknownPluginDirectory() {
        final FileNotFoundException failure = assertThrows(FileNotFoundException.class,
                () -> ExampleServerLocation.serverJar(null, null));

        assertEquals("The language server jar was not found at the plugin directory (unknown). "
                + "Build the plugin with the server jar present, or set AETHER_NODES_CONF_SERVER_JAR "
                + "to its absolute path.", failure.getMessage());
    }

    @Test
    @DisplayName("does not find a server jar placed on the plugin class path")
    void ignoresServerJarInLib(@TempDir @NotNull final Path temporary) throws Exception {
        Files.createFile(Files.createDirectories(temporary.resolve("lib"))
                .resolve("aether-nodes-examples-conf-server.jar"));

        assertThrows(FileNotFoundException.class, () -> ExampleServerLocation.serverJar(null, temporary));
    }

    @Test
    @DisplayName("constructs the four-element standard-I/O command")
    void constructsCommand() {
        final Path java = Path.of("j", "bin", "java");
        final Path jar = Path.of("s", "x.jar");

        final List<String> command = ExampleServerLocation.command(java, jar);

        assertEquals(List.of(java.toString(), "-jar", jar.toString(), "--stdio"), command);
    }

    @Test
    @DisplayName("returns an unmodifiable command")
    void returnsUnmodifiableCommand() {
        final List<String> command = ExampleServerLocation.command(
                Path.of("/j/bin/java"), Path.of("/s/x.jar"));

        assertThrows(UnsupportedOperationException.class, () -> command.add("extra"));
    }

    @Test
    @DisplayName("rejects a null Java command path")
    void rejectsNullJavaCommandPath() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> ExampleServerLocation.command(null, Path.of("/s/x.jar")));

        assertEquals("java", failure.getMessage());
    }

    @Test
    @DisplayName("rejects a null server jar command path")
    void rejectsNullServerJarCommandPath() {
        final NullPointerException failure = assertThrows(NullPointerException.class,
                () -> ExampleServerLocation.command(Path.of("/j/bin/java"), null));

        assertEquals("jar", failure.getMessage());
    }
}

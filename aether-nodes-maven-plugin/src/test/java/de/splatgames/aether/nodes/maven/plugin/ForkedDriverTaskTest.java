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

package de.splatgames.aether.nodes.maven.plugin;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.build.UnitContext;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the Maven-independent compiler task executed by an isolation worker.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
class ForkedDriverTaskTest {

    @Test
    @DisplayName("the task compiles units and reports exact counts and diagnostics")
    void compilesAndReportsCounts(@TempDir @NotNull final Path directory) throws Exception {
        final Path first = source(directory, "a.calc", "warn");
        source(directory, "b.calc", "x");
        final Path output = directory.resolve("out");
        final ForkedDriverRequest request = request(
                directory,
                arguments(output, directory.resolve("cache"), first.getParent()),
                Map.of());
        final ForkedDriverResponse response;

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            response = ForkedDriverTask.execute(request, loader, Cancellation.none());
        }

        assertAll(
                () -> assertThat(response.exitCode()).isZero(),
                () -> assertThat(response.errors()).isZero(),
                () -> assertThat(response.units()).isEqualTo(2),
                () -> assertThat(response.compiled()).isEqualTo(2),
                () -> assertThat(response.cached()).isZero(),
                () -> assertThat(response.stdout()).isEmpty(),
                () -> assertThat(response.stderr())
                        .isEqualTo("src/main/calc/a.calc:1:1: warning: careful\n"),
                () -> assertThat(response.droppedChars()).isZero(),
                () -> assertThat(output.resolve("a.calc.out")).hasContent("warn"),
                () -> assertThat(output.resolve("b.calc.out")).hasContent("x"));
    }

    @Test
    @DisplayName("a second task run reports cached units")
    void reportsCachedUnitsOnSecondRun(@TempDir @NotNull final Path directory) throws Exception {
        final Path first = source(directory, "a.calc", "x");
        source(directory, "b.calc", "y");
        final ForkedDriverRequest request = request(
                directory,
                arguments(directory.resolve("out"), directory.resolve("cache"), first.getParent()),
                Map.of());
        final ForkedDriverResponse response;

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            ForkedDriverTask.execute(request, loader, Cancellation.none());
            response = ForkedDriverTask.execute(request, loader, Cancellation.none());
        }

        assertAll(
                () -> assertThat(response.exitCode()).isZero(),
                () -> assertThat(response.units()).isEqualTo(2),
                () -> assertThat(response.compiled()).isZero(),
                () -> assertThat(response.cached()).isEqualTo(2));
    }

    @Test
    @DisplayName("compile diagnostics and failure counts cross the task boundary")
    void reportsCompileErrors(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = source(directory, "a.calc", "error");
        final ForkedDriverResponse response;

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            response = ForkedDriverTask.execute(
                    request(
                            directory,
                            arguments(directory.resolve("out"), directory.resolve("cache"), source.getParent()),
                            Map.of()),
                    loader,
                    Cancellation.none());
        }

        assertAll(
                () -> assertThat(response.exitCode()).isEqualTo(1),
                () -> assertThat(response.errors()).isEqualTo(1),
                () -> assertThat(response.stderr()).endsWith(": error: bad\n"));
    }

    @Test
    @DisplayName("an internal compiler error returns an existing project-local report")
    void reportsInternalErrorWithReport(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = source(directory, "a.calc", "throw");
        final ForkedDriverResponse response;

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            response = ForkedDriverTask.execute(
                    request(
                            directory,
                            arguments(directory.resolve("out"), directory.resolve("cache"), source.getParent()),
                            Map.of()),
                    loader,
                    Cancellation.none());
        }

        assertAll(
                () -> assertThat(response.exitCode()).isEqualTo(4),
                () -> assertThat(response.iceReport()).isNotNull(),
                () -> assertThat(Path.of(response.iceReport()))
                        .exists()
                        .startsWith(directory.resolve("ice")));
    }

    @Test
    @DisplayName("requested driver standard output is captured")
    void capturesStandardOutput(@TempDir @NotNull final Path directory) throws Exception {
        final ForkedDriverResponse response;

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            response = ForkedDriverTask.execute(
                    request(directory, List.of("--version"), Map.of()),
                    loader,
                    Cancellation.none());
        }

        assertAll(
                () -> assertThat(response.exitCode()).isZero(),
                () -> assertThat(response.stdout()).isEqualTo("calc 1.0.0\n"),
                () -> assertThat(response.units()).isZero());
    }

    @Test
    @DisplayName("the request environment reaches the driver")
    void passesRequestEnvironment(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = source(directory, "a.calc", "epoch");
        final Path output = directory.resolve("out");

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            ForkedDriverTask.execute(
                    request(
                            directory,
                            arguments(output, directory.resolve("cache"), source.getParent()),
                            Map.of("SOURCE_DATE_EPOCH", "7")),
                    loader,
                    Cancellation.none());
        }

        assertThat(output.resolve("a.calc.out")).hasContent("7");
    }

    @Test
    @DisplayName("an oversized diagnostic is capped with its exact dropped character count")
    void capsOversizedDiagnosticOutput(@TempDir @NotNull final Path directory) throws Exception {
        final Path source = directory.resolve("src/main/large/a.large");
        Files.createDirectories(source.getParent());
        Files.writeString(source, "large", StandardCharsets.UTF_8);
        final ForkedDriverRequest request = new ForkedDriverRequest(
                "large",
                LargeDiagnostic.class.getName(),
                arguments(directory.resolve("out"), directory.resolve("cache"), source.getParent()),
                directory.toString(),
                directory.resolve("ice").toString(),
                Map.of());
        final ForkedDriverResponse response;

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), LargeDiagnostic.class)) {
            response = ForkedDriverTask.execute(request, loader, Cancellation.none());
        }

        assertAll(
                () -> assertThat(response.exitCode()).isEqualTo(1),
                () -> assertThat(response.errors()).isEqualTo(1),
                () -> assertThat(response.stdout()).isEmpty(),
                () -> assertThat(response.stderr()).hasSize(2_097_152),
                () -> assertThat(response.stderr()).startsWith("src/main/large/a.large:1:1: error: "),
                () -> assertThat(response.droppedChars()).isEqualTo(37L));
    }

    @Test
    @DisplayName("a provider mismatch names both host and worker selections")
    void rejectsProviderMismatch(@TempDir @NotNull final Path directory) throws Exception {
        final ForkedDriverRequest request = new ForkedDriverRequest(
                "calc",
                "p.Other",
                List.of("--version"),
                directory.toString(),
                directory.resolve("ice").toString(),
                Map.of());

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> ForkedDriverTask.execute(request, loader, Cancellation.none()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("the forked compiler selected provider " + TestProviders.Calc.class.getName()
                            + " but the plugin selected p.Other");
        }
    }

    @Test
    @DisplayName("an unknown language is reported as a host-worker provider mismatch")
    void rejectsUnknownLanguage(@TempDir @NotNull final Path directory) throws Exception {
        final ForkedDriverRequest request = new ForkedDriverRequest(
                "missing",
                TestProviders.Calc.class.getName(),
                List.of("--version"),
                directory.toString(),
                directory.resolve("ice").toString(),
                Map.of());

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertThatThrownBy(() -> ForkedDriverTask.execute(request, loader, Cancellation.none()))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageStartingWith(
                            "the forked compiler does not see the provider the plugin selected: ");
        }
    }

    @Test
    @DisplayName("the task exposes the shared wire codecs")
    void exposesWireCodecs() {
        final ForkedDriverTask task = new ForkedDriverTask();

        assertAll(
                () -> assertThat(task.inputCodec()).isSameAs(ForkWire.REQUEST),
                () -> assertThat(task.outputCodec()).isSameAs(ForkWire.RESPONSE));
    }

    @Test
    @DisplayName("task execution rejects null boundary arguments")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNulls(@TempDir @NotNull final Path directory) throws Exception {
        final ForkedDriverTask task = new ForkedDriverTask();
        final ForkedDriverRequest request = request(directory, List.of("--version"), Map.of());

        try (URLClassLoader loader = TestProviders.realm(directory.resolve("realm"), TestProviders.Calc.class)) {
            assertAll(
                    () -> assertThatThrownBy(() -> task.run(null, null))
                            .isInstanceOf(NullPointerException.class)
                            .hasMessage("request"),
                    () -> assertThatThrownBy(() -> task.run(request, null))
                            .isInstanceOf(NullPointerException.class)
                            .hasMessage("context"),
                    () -> assertThatThrownBy(() -> ForkedDriverTask.execute(null, loader, Cancellation.none()))
                            .isInstanceOf(NullPointerException.class)
                            .hasMessage("request"),
                    () -> assertThatThrownBy(() -> ForkedDriverTask.execute(request, null, Cancellation.none()))
                            .isInstanceOf(NullPointerException.class)
                            .hasMessage("loader"),
                    () -> assertThatThrownBy(() -> ForkedDriverTask.execute(request, loader, null))
                            .isInstanceOf(NullPointerException.class)
                            .hasMessage("cancellation"));
        }
    }

    /**
     * Supplies a compiler fixture that emits one diagnostic past the output capture limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class LargeDiagnostic implements CompilerDriverProvider {

        /**
         * Creates a discoverable oversized-diagnostic fixture.
         */
        public LargeDiagnostic() {
        }

        /**
         * Returns the fixture language.
         *
         * @return {@code large}
         */
        @NotNull
        @Override
        public String language() {
            return "large";
        }

        /**
         * Creates the oversized-diagnostic compiler fixture.
         *
         * @return compiler for {@code .large} files
         */
        @NotNull
        @Override
        public CompilerDriver create() {
            return CompilerDriver.simple("large", "1.0.0")
                    .sourceExtension(".large")
                    .compileEach(ForkedDriverTaskTest::emitOversizedDiagnostic)
                    .anchor(ForkedDriverTaskTest.class)
                    .build();
        }
    }

    /**
     * Emits a single diagnostic whose message is one UTF-16 unit larger than a captured stream's limit.
     *
     * @param context active unit compilation context
     * @return no language-interface result
     */
    @NotNull
    private static UnitResult<Void> emitOversizedDiagnostic(@NotNull final UnitContext<Void> context) {
        context.diagnostics().emit(Diagnostic.error(context.source().span(), "x".repeat(2_097_153)));
        return UnitResult.none();
    }

    /**
     * Creates one source below the default calculator source root.
     *
     * @param directory project base directory
     * @param name source file name
     * @param content fixture compiler command
     * @return created source path
     * @throws Exception if the source cannot be written
     */
    @NotNull
    private static Path source(@NotNull final Path directory,
            @NotNull final String name,
            @NotNull final String content) throws Exception {
        final Path path = directory.resolve("src/main/calc").resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content, StandardCharsets.UTF_8);
        return path;
    }

    /**
     * Builds the standard calculator driver arguments for supplied sources.
     *
     * @param output output directory
     * @param cache cache directory
     * @param sources source operands
     * @return immutable driver arguments
     */
    @NotNull
    private static List<String> arguments(@NotNull final Path output,
            @NotNull final Path cache,
            @NotNull final Path... sources) {
        final List<String> arguments = new java.util.ArrayList<>();
        arguments.add("--output");
        arguments.add(output.toString());
        arguments.add("--cache-dir");
        arguments.add(cache.toString());
        arguments.add("--diagnostic-format");
        arguments.add("short");
        for (final Path source : sources) {
            arguments.add(source.toString());
        }
        return List.copyOf(arguments);
    }

    /**
     * Creates a request selecting the existing calculator fixture provider.
     *
     * @param directory project base directory
     * @param arguments driver arguments
     * @param environment invocation environment
     * @return immutable worker request
     */
    @NotNull
    private static ForkedDriverRequest request(@NotNull final Path directory,
            @NotNull final List<String> arguments,
            @NotNull final Map<String, String> environment) {
        return new ForkedDriverRequest(
                "calc",
                TestProviders.Calc.class.getName(),
                arguments,
                directory.toString(),
                directory.resolve("ice").toString(),
                environment);
    }
}

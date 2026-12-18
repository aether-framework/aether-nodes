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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.CompilerDriverProvider;
import de.splatgames.aether.nodes.driver.CompilerIdentity;
import de.splatgames.aether.nodes.driver.DriverInvocation;
import de.splatgames.aether.nodes.driver.DriverResult;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.source.SourceMap;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugin.logging.Log;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.ServiceConfigurationError;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/**
 * Runs one complete plugin goal against Maven-independent project seams.
 *
 * <p>The runner discovers and validates a provider, resolves existing source directories, derives reproducible
 * invocation state, runs the compiler driver in process or in a worker JVM, maps short diagnostics to Maven logging,
 * translates exit codes, and publishes successful output before Maven registers it. Driver output is staged below the
 * build directory so its private bookkeeping cannot delete another execution's output or reach Maven's packaged
 * directories. All iteration is
 * deterministic and bounded by provider, configuration, source-directory, diagnostic-output, or report size.
 *
 * <p>The operation is stateless and thread-safe. One call and its stream adapters remain confined to the caller's
 * thread. Maven exposes no cooperative cancellation signal, so in-process invocation uses
 * {@link de.splatgames.aether.nodes.control.Cancellation#NONE}; a worker run also uses that token and treats
 * interruption of the Maven thread as cancellation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NodesExecution {

    /**
     * Prevents construction of the stateless goal runner.
     */
    private NodesExecution() {
    }

    /**
     * Runs one goal and translates its result into Maven protocol outcomes.
     *
     * @param log Maven log destination
     * @param goal goal-specific paths and registration policy
     * @param settings immutable plugin settings
     * @param layout absolute project layout
     * @param outputs project output-registration seam
     * @param realm plugin class realm containing compiler providers
     * @param environment invocation environment snapshot
     * @throws NullPointerException if an argument, environment name, or environment value is {@code null}
     * @throws MojoExecutionException if selection, configuration, environment, output publication, cancellation, or
     *         infrastructure fails
     * @throws MojoFailureException if compilation reports errors
     * @throws VirtualMachineError if a fatal non-stack virtual-machine failure reaches the driver boundary
     */
    static void run(@NotNull final Log log,
            @NotNull final MojoGoal goal,
            @NotNull final MojoSettings settings,
            @NotNull final ProjectLayout layout,
            @NotNull final ProjectOutputs outputs,
            @NotNull final ClassLoader realm,
            @NotNull final Map<String, String> environment) throws MojoExecutionException, MojoFailureException {
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(goal, "goal");
        Objects.requireNonNull(settings, "settings");
        Objects.requireNonNull(layout, "layout");
        Objects.requireNonNull(outputs, "outputs");
        Objects.requireNonNull(realm, "realm");
        Objects.requireNonNull(environment, "environment");

        final long heapBytes;
        try {
            heapBytes = settings.fork() ? ForkHeap.parse(settings.forkHeap()) : 0L;
        } catch (final IllegalArgumentException failure) {
            throw new MojoExecutionException(failure.getMessage(), failure);
        }

        final ProviderSelection selection;
        try {
            selection = ProviderDiscovery.select(realm, settings.language());
        } catch (final ServiceConfigurationError | IllegalStateException failure) {
            throw new MojoExecutionException(
                    "cannot load the compiler providers on the plugin class path: " + failure.getMessage(),
                    failure);
        }
        final CompilerDriverProvider provider = switch (selection) {
            case ProviderSelection.Selected selected -> selected.provider();
            case ProviderSelection.Problem problem -> throw new MojoExecutionException(render(problem.diagnostic()));
        };
        final String providerName = provider.getClass().getName();
        final String language = provider.language();
        final CompilerDriver driver;
        try {
            driver = Objects.requireNonNull(provider.create(), "driver");
        } catch (final RuntimeException failure) {
            throw new MojoExecutionException(
                    "the compiler provider " + providerName + " for language " + language
                            + " failed to create its driver: " + failure,
                    failure);
        }
        final CompilerIdentity identity = driver.identity();
        final String driverLanguage = identity.language();
        if (!language.equals(driverLanguage)) {
            throw new MojoExecutionException(
                    "the compiler provider " + providerName + " declares language " + language
                            + " but its driver reports language " + driverLanguage);
        }

        final List<Path> configuredSources = settings.sourceDirectories().isEmpty()
                ? List.of(goal.defaultSourceDirectory(layout, language))
                : settings.sourceDirectories();
        final Set<Path> uniqueCandidates = new LinkedHashSet<>();
        for (final Path configuredSource : configuredSources) {
            uniqueCandidates.add(resolve(layout, configuredSource));
        }
        final List<Path> candidates = List.copyOf(uniqueCandidates);
        final List<Path> sources = new ArrayList<>();
        for (final Path candidate : candidates) {
            if (Files.isDirectory(candidate)) {
                sources.add(candidate);
            }
        }
        if (sources.isEmpty()) {
            log.info("No " + language + " sources in " + join(candidates) + "; nothing to compile");
            return;
        }

        final Path outputDirectory = settings.outputDirectory() == null
                ? goal.defaultOutputDirectory(settings.outputKind(), layout, language)
                : resolve(layout, settings.outputDirectory());
        final Path cacheDirectory = settings.cacheDirectory() == null
                ? layout.buildDirectory().resolve("aether-nodes").resolve("cache")
                : resolve(layout, settings.cacheDirectory());
        final String epoch;
        try {
            epoch = OutputTimestamp.sourceDateEpoch(settings.outputTimestamp());
        } catch (final IllegalArgumentException failure) {
            throw new MojoExecutionException(failure.getMessage(), failure);
        }
        final Map<String, String> invocationEnvironment = new TreeMap<>(environment);
        if (epoch != null) {
            invocationEnvironment.put("SOURCE_DATE_EPOCH", epoch);
        }
        final boolean stagedOutput = driver.options().contains(StandardOptions.OUTPUT);
        final Path driverOutputDirectory = stagedOutput
                ? stagingDirectory(layout, goal, language, outputDirectory, sources, settings.outputKind())
                : outputDirectory;
        final List<Path> previousOutputs;
        try {
            previousOutputs = stagedOutput ? outputFiles(driverOutputDirectory) : List.of();
        } catch (final IOException failure) {
            throw outputPublishingFailure(language, driverOutputDirectory, outputDirectory, failure);
        }
        final List<String> arguments = DriverArguments.build(
                driver.options(),
                settings,
                language,
                driverOutputDirectory,
                cacheDirectory,
                sources);
        if (settings.verbose()) {
            log.info("Aether Nodes compiler " + language + ' ' + identity.version() + " (" + providerName + ")");
            log.info("Driver arguments: " + String.join(" ", loggedArguments(
                    arguments, stagedOutput, outputDirectory)));
            if (settings.fork()) {
                log.info("Forking the " + language + " compiler with a " + settings.forkHeap() + " heap");
            }
        }

        final CompileOutcome outcome;
        if (settings.fork()) {
            final ForkedDriverRequest request = new ForkedDriverRequest(
                    language,
                    providerName,
                    arguments,
                    layout.basedir().toString(),
                    layout.buildDirectory().resolve("aether-nodes").toString(),
                    invocationEnvironment);
            outcome = ForkedCompilation.run(log, realm, request, settings.forkHeap(), heapBytes);
        } else {
            final LogLineWriter out = new LogLineWriter(log, false);
            final LogLineWriter err = new LogLineWriter(log, true);
            final DriverInvocation invocation = DriverInvocation.builder(arguments)
                    .workingDirectory(layout.basedir())
                    .environment(invocationEnvironment)
                    .stdout(out)
                    .stderr(err)
                    .iceReportDirectory(layout.buildDirectory().resolve("aether-nodes"))
                    .build();
            final DriverResult result;
            try {
                result = driver.run(invocation);
            } finally {
                try {
                    out.finish();
                } finally {
                    err.finish();
                }
            }
            outcome = CompileOutcome.of(result);
        }
        checkExit(outcome.exitCode(), outcome.errors(), outcome.iceReport(), language);
        if (stagedOutput) {
            try {
                publishOutput(driverOutputDirectory, outputDirectory, previousOutputs);
            } catch (final IOException failure) {
                throw outputPublishingFailure(language, driverOutputDirectory, outputDirectory, failure);
            }
        }
        logSuccess(log, language, outcome, outputDirectory);
        goal.register(settings.outputKind(), outputDirectory, outputs);
    }

    /**
     * Converts a driver status into Maven's build-failure distinction.
     *
     * @param code driver exit status
     * @param errors number of retained error and bug diagnostics
     * @param iceReport internal-error report path, or {@code null} when none was written
     * @param language selected language for user-facing context
     * @throws NullPointerException if {@code code} or {@code language} is {@code null}
     * @throws MojoFailureException for compilation failures
     * @throws MojoExecutionException for usage, environment, internal, cancellation, or unknown statuses
     */
    static void checkExit(@NotNull final ExitCode code,
            final int errors,
            @Nullable final Path iceReport,
            @NotNull final String language) throws MojoExecutionException, MojoFailureException {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(language, "language");
        switch (code) {
            case SUCCESS -> {
                return;
            }
            case COMPILATION_FAILED -> {
                final String detail;
                if (errors == 0) {
                    detail = "";
                } else if (errors == 1) {
                    detail = " with 1 error";
                } else {
                    detail = " with " + errors + " errors";
                }
                throw new MojoFailureException(language + " compilation failed" + detail);
            }
            case USAGE -> throw new MojoExecutionException(
                    "the " + language + " compiler rejected its configuration (exit code 2); see the errors above");
            case ENVIRONMENT -> throw new MojoExecutionException(
                    "the " + language
                            + " compiler failed with an I/O or environment error (exit code 3); see the errors above");
            case INTERNAL_ERROR -> {
                if (iceReport == null) {
                    throw new MojoExecutionException(
                            "internal error in the " + language
                                    + " compiler (exit code 4); no report could be written");
                }
                throw new MojoExecutionException(
                        "internal error in the " + language + " compiler (exit code 4); the report was written to "
                                + iceReport);
            }
            case CANCELLED -> throw new MojoExecutionException(
                    "the " + language + " compilation was cancelled (exit code 130)");
            default -> throw new MojoExecutionException(
                    "the " + language + " compiler ended with exit code " + code.code());
        }
    }

    /**
     * Derives the private driver-output directory for one stable plugin execution.
     *
     * <p>The driver owns transactional output bookkeeping below its output root. Staging keeps that bookkeeping out of
     * Maven-visible directories and gives executions with distinct sources separate stale-output lifecycles. Compiler
     * options and environment values are deliberately excluded so changing one execution's configuration still cleans
     * that execution's former output.
     *
     * @param layout absolute project layout
     * @param goal goal-specific execution policy
     * @param language selected compiler language
     * @param outputDirectory Maven-visible output directory
     * @param sources existing source directories in caller order
     * @param outputKind Maven output registration kind
     * @return absolute private output directory
     */
    @NotNull
    private static Path stagingDirectory(@NotNull final ProjectLayout layout,
            @NotNull final MojoGoal goal,
            @NotNull final String language,
            @NotNull final Path outputDirectory,
            @NotNull final List<Path> sources,
            @NotNull final OutputKindParameter outputKind) {
        final MessageDigest digest = sha256();
        updateDigest(digest, goal.goalName());
        updateDigest(digest, language);
        updateDigest(digest, outputDirectory.toString());
        updateDigest(digest, outputKind.name());
        updateDigest(digest, sources);
        return layout.buildDirectory()
                .resolve("aether-nodes")
                .resolve("plugin-output")
                .resolve(HexFormat.of().formatHex(digest.digest()));
    }

    /**
     * Obtains the JDK-mandated SHA-256 implementation.
     *
     * @return initialized SHA-256 digest
     * @throws IllegalStateException if the JDK omits mandatory SHA-256 support
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException failure) {
            throw new IllegalStateException("the JDK does not provide SHA-256", failure);
        }
    }

    /**
     * Appends one string to an unambiguous execution fingerprint.
     *
     * @param digest destination digest
     * @param value value to encode
     */
    private static void updateDigest(@NotNull final MessageDigest digest, @NotNull final String value) {
        final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        digest.update((byte) (bytes.length >>> 24));
        digest.update((byte) (bytes.length >>> 16));
        digest.update((byte) (bytes.length >>> 8));
        digest.update((byte) bytes.length);
        digest.update(bytes);
    }

    /**
     * Appends an ordered string list to an execution fingerprint.
     *
     * @param digest destination digest
     * @param values values in execution order
     */
    private static void updateDigest(@NotNull final MessageDigest digest, @NotNull final List<?> values) {
        updateDigest(digest, Integer.toString(values.size()));
        for (final Object value : values) {
            updateDigest(digest, value.toString());
        }
    }

    /**
     * Lists ordinary driver output files while excluding its private bookkeeping directory.
     *
     * @param directory driver-output root
     * @return sorted paths relative to {@code directory}
     * @throws IOException if the directory cannot be read
     */
    @NotNull
    private static List<Path> outputFiles(@NotNull final Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(directory)) {
            return paths
                    .filter(Files::isRegularFile)
                    .map(directory::relativize)
                    .filter(NodesExecution::isPublishedOutput)
                    .sorted()
                    .toList();
        }
    }

    /**
     * Determines whether a driver-relative path is a Maven-visible output rather than private metadata.
     *
     * @param path relative driver-output path
     * @return whether the path can be published to Maven's output directory
     */
    private static boolean isPublishedOutput(@NotNull final Path path) {
        return path.getNameCount() > 0 && !".aether-nodes".equals(path.getName(0).toString());
    }

    /**
     * Reconciles the staged compiler output with Maven's visible output directory.
     *
     * @param stagingDirectory private driver-output root
     * @param outputDirectory Maven-visible output root
     * @param previousOutputs files staged before the current driver run
     * @throws IOException if an output cannot be removed or copied
     */
    private static void publishOutput(@NotNull final Path stagingDirectory,
            @NotNull final Path outputDirectory,
            @NotNull final List<Path> previousOutputs) throws IOException {
        final List<Path> currentOutputs = outputFiles(stagingDirectory);
        final Set<Path> current = Set.copyOf(currentOutputs);
        for (final Path previous : previousOutputs) {
            if (!current.contains(previous)) {
                Files.deleteIfExists(outputDirectory.resolve(previous));
            }
        }
        for (final Path currentOutput : currentOutputs) {
            final Path destination = outputDirectory.resolve(currentOutput);
            Files.createDirectories(Objects.requireNonNull(destination.getParent(), "destination parent"));
            Files.copy(
                    stagingDirectory.resolve(currentOutput),
                    destination,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING,
                    java.nio.file.StandardCopyOption.COPY_ATTRIBUTES);
        }
    }

    /**
     * Converts an output publication I/O failure into Maven's execution-failure protocol.
     *
     * @param language selected compiler language
     * @param stagingDirectory private driver-output root
     * @param outputDirectory Maven-visible output root
     * @param failure underlying I/O failure
     * @return Maven execution failure
     */
    @NotNull
    private static MojoExecutionException outputPublishingFailure(@NotNull final String language,
            @NotNull final Path stagingDirectory,
            @NotNull final Path outputDirectory,
            @NotNull final IOException failure) {
        return new MojoExecutionException(
                "cannot publish " + language + " compiler output from " + stagingDirectory + " to " + outputDirectory
                        + ": " + failure.getMessage(),
                failure);
    }

    /**
     * Replaces the private staged output argument in verbose logs with the Maven-visible destination.
     *
     * @param arguments actual driver arguments
     * @param stagedOutput whether the driver receives a private output directory
     * @param outputDirectory Maven-visible output destination
     * @return immutable arguments suitable for user-facing logging
     */
    @NotNull
    private static List<String> loggedArguments(@NotNull final List<String> arguments,
            final boolean stagedOutput,
            @NotNull final Path outputDirectory) {
        if (!stagedOutput || arguments.size() < 2 || !StandardOptions.OUTPUT.longName().equals(arguments.getFirst())) {
            return arguments;
        }
        final List<String> logged = new ArrayList<>(arguments);
        logged.set(1, outputDirectory.toString());
        return List.copyOf(logged);
    }

    /**
     * Renders one locationless diagnostic in driver short format without its final line terminator.
     *
     * @param diagnostic diagnostic to render
     * @return one Maven exception message
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @NotNull
    static String render(@NotNull final Diagnostic diagnostic) {
        final String rendered = ShortRenderer.standard().renderToString(
                DiagnosticList.of(List.of(Objects.requireNonNull(diagnostic, "diagnostic"))),
                SourceMap.create());
        return rendered.endsWith("\n") ? rendered.substring(0, rendered.length() - 1) : rendered;
    }

    /**
     * Resolves a configured path against the project base and normalizes it.
     *
     * @param layout absolute project layout
     * @param configured configured absolute or relative path
     * @return absolute normalized path
     */
    @NotNull
    private static Path resolve(@NotNull final ProjectLayout layout, @NotNull final Path configured) {
        final Path resolved = configured.isAbsolute() ? configured : layout.basedir().resolve(configured);
        return resolved.toAbsolutePath().normalize();
    }

    /**
     * Joins candidate source paths in deterministic caller order.
     *
     * @param paths normalized candidate paths
     * @return comma-separated path text
     */
    @NotNull
    private static String join(@NotNull final List<Path> paths) {
        final List<String> text = new ArrayList<>(paths.size());
        for (final Path path : paths) {
            text.add(path.toString());
        }
        return String.join(", ", text);
    }

    /**
     * Logs the successful unit summary in one stable Maven information line.
     *
     * @param log Maven log destination
     * @param language selected language
     * @param outcome successful driver outcome
     * @param outputDirectory absolute output directory
     */
    private static void logSuccess(@NotNull final Log log,
            @NotNull final String language,
            @NotNull final CompileOutcome outcome,
            @NotNull final Path outputDirectory) {
        final String unitWord = outcome.units() == 1 ? "unit" : "units";
        log.info(language + ": " + outcome.units() + ' ' + unitWord + " (" + outcome.compiled() + " compiled, "
                + outcome.cached() + " cached) -> " + outputDirectory);
    }
}

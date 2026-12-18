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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.InterfaceReader;
import de.splatgames.aether.nodes.driver.build.InterfaceWriter;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitResult;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.cache.BuildCacheFactory;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.input.UnitId;
import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Supplies a tiny deterministic calculation language for facade tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FacadeFixtures {

    /**
     * Stable compiler identity that avoids code-source I/O in ordinary tests.
     */
    @NotNull
    static final CompilerIdentity IDENTITY = new CompilerIdentity(
            "calc", "1.0.0", Digest.of(new byte[] {1}));

    /**
     * User code registry used by the fixture compiler.
     */
    @NotNull
    static final CodeRegistry CODES = CodeRegistry.builder().addEnum(CalcCode.class).build();

    /**
     * Stateless integer interface codec.
     */
    @NotNull
    private static final InterfaceCodec<Integer> CODEC = new InterfaceCodec<>() {
        /**
         * Writes one integer.
         *
         * @param value integer interface
         * @param out active writer
         */
        @Override
        public void write(@NotNull final Integer value, @NotNull final InterfaceWriter out) {
            out.writeInt(value);
        }

        /**
         * Reads one integer.
         *
         * @param in active reader
         * @return decoded interface
         */
        @NotNull
        @Override
        public Integer read(@NotNull final InterfaceReader in) {
            return Math.toIntExact(in.readInt());
        }

        /**
         * Returns the fixture codec format.
         *
         * @return format version one
         */
        @Override
        public int formatVersion() {
            return 1;
        }
    };

    /**
     * Prevents construction of the fixture namespace.
     */
    private FacadeFixtures() {
    }

    /**
     * Creates a fully configured fixture driver with standard cache selection.
     *
     * @return immutable calculation driver
     */
    @NotNull
    static CompilerDriver driver() {
        return driverBuilder().build();
    }

    /**
     * Creates a fully configured fixture driver with a substituted cache factory.
     *
     * @param cache cache factory under test
     * @return immutable calculation driver
     */
    @NotNull
    static CompilerDriver driver(@NotNull final BuildCacheFactory cache) {
        return driverBuilder().cache(Objects.requireNonNull(cache, "cache")).build();
    }

    /**
     * Creates the dependency scanner, compiler and shared fixture configuration.
     *
     * @return reusable advanced builder
     */
    @NotNull
    private static CompilerDriver.Builder driverBuilder() {
        final Map<String, List<UnitId>> dependencies = new ConcurrentHashMap<>();
        final UnitScanner scanner = (unit, resolver, _) -> {
            final SortedSet<UnitId> found = new TreeSet<>();
            for (final String line : unit.text().asString().lines().toList()) {
                if (line.startsWith("use ")) {
                    final UnitId dependency = resolver.resolve(unit, line.substring(4));
                    if (dependency != null) {
                        found.add(dependency);
                    }
                }
            }
            dependencies.put(unit.name(), List.copyOf(found));
            return found;
        };
        final UnitCompiler<Integer> compiler = context -> {
            int total = 0;
            for (final String line : context.source().text().asString().lines().toList()) {
                if (line.startsWith("n ")) {
                    total += Integer.parseInt(line.substring(2));
                } else if (line.startsWith("warn ")) {
                    context.diagnostics().emit(Diagnostic.builder(
                            CalcCode.WARNING, Message.text(line.substring(5))).build());
                } else if (line.startsWith("err ")) {
                    context.diagnostics().emit(Diagnostic.builder(
                            CalcCode.ERROR, Message.text(line.substring(4))).build());
                } else if (line.startsWith("throw ")) {
                    throwFailure(line.substring(6));
                }
            }
            for (final UnitId dependency : dependencies.getOrDefault(context.source().name(), List.of())) {
                final Integer value = context.dependency(dependency);
                if (value != null) {
                    total += value;
                }
            }
            final OutputPath output = OutputPath.of(context.unitId().path() + ".out");
            context.outputs().writeString(output, "total=" + total + "\n");
            context.artifact(output, OutputKind.SOURCE);
            return UnitResult.of(total);
        };
        return CompilerDriver.builder(IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .scanner(scanner)
                .compiler(compiler, CODEC)
                .codes(CODES);
    }

    /**
     * Creates a fixture driver with a substituted compiler callback.
     *
     * @param compiler compiler under test
     * @return configured independent-unit driver
     */
    @NotNull
    static CompilerDriver driver(@NotNull final UnitCompiler<Void> compiler) {
        return CompilerDriver.builder(IDENTITY)
                .sources(InputScanner.extensions(".calc"))
                .compiler(Objects.requireNonNull(compiler, "compiler"), null)
                .codes(CODES)
                .build();
    }

    /**
     * Runs a driver with captured streams and one directory for work and ICE reports.
     *
     * @param driver configured driver
     * @param directory working directory
     * @param arguments raw arguments
     * @return result plus captured streams
     */
    @NotNull
    static Run invoke(@NotNull final CompilerDriver driver,
            @NotNull final Path directory,
            @NotNull final String @NotNull ... arguments) {
        final StringBuilder stdout = new StringBuilder();
        final StringBuilder stderr = new StringBuilder();
        final DriverInvocation invocation = DriverInvocation.builder(List.of(arguments))
                .workingDirectory(directory)
                .iceReportDirectory(directory.resolve("ice"))
                .environment(Map.of())
                .stdout(stdout)
                .stderr(stderr)
                .build();
        return new Run(driver.run(invocation), stdout.toString(), stderr.toString());
    }

    /**
     * Writes fixture files, creating parent directories as needed.
     *
     * @param directory base directory
     * @param files relative path to text mapping
     * @throws IOException if a file cannot be written
     */
    static void write(@NotNull final Path directory, @NotNull final Map<String, String> files) throws IOException {
        for (final Map.Entry<String, String> entry : files.entrySet()) {
            final Path path = directory.resolve(entry.getKey());
            final Path parent = path.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(path, entry.getValue());
        }
    }

    /**
     * Reads all regular output files below one directory in relative-name order.
     *
     * @param directory output directory
     * @return sorted copied output bytes
     * @throws IOException if output traversal or reading fails
     */
    @NotNull
    static SortedMap<String, byte[]> outputs(@NotNull final Path directory) throws IOException {
        final SortedMap<String, byte[]> result = new TreeMap<>();
        if (!Files.exists(directory)) {
            return Collections.unmodifiableSortedMap(result);
        }
        try (var paths = Files.walk(directory)) {
            for (final Path path : paths.filter(Files::isRegularFile).toList()) {
                result.put(relative(directory, path), Files.readAllBytes(path));
            }
        }
        return Collections.unmodifiableSortedMap(result);
    }

    /**
     * Throws the requested synthetic failure.
     *
     * @param type fixture failure keyword
     */
    private static void throwFailure(@NotNull final String type) {
        switch (type) {
            case "npe" -> throw new NullPointerException("synthetic");
            case "oom" -> throw new OutOfMemoryError("synthetic");
            case "internal" -> throw new InternalError("synthetic");
            default -> throw new IllegalStateException(type);
        }
    }

    /**
     * Converts a descendant path to a slash-separated relative name.
     *
     * @param root output root
     * @param path descendant file
     * @return portable relative name
     */
    @NotNull
    private static String relative(@NotNull final Path root, @NotNull final Path path) {
        final List<String> segments = new ArrayList<>();
        for (final Path segment : root.relativize(path)) {
            segments.add(segment.toString());
        }
        return String.join("/", segments);
    }

    /**
     * Captures one embedded driver invocation.
     *
     * @param result driver result
     * @param stdout requested output
     * @param stderr diagnostics output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Run(@NotNull DriverResult result, @NotNull String stdout, @NotNull String stderr) {

        /**
         * Validates captured values.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Run {
            Objects.requireNonNull(result, "result");
            Objects.requireNonNull(stdout, "stdout");
            Objects.requireNonNull(stderr, "stderr");
        }
    }

    /**
     * Declares fixture warning and error codes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum CalcCode implements DiagnosticCode {

        /**
         * Lint-bearing fixture warning.
         */
        WARNING("TC0001", Severity.WARNING, "fixture warning",
                new LintInfo("unused", LintLevel.WARN, "style")),

        /**
         * Ordinary fixture compilation error.
         */
        ERROR("TC0002", Severity.ERROR, "fixture error", null),

        /**
         * Sibling lint used to distinguish a member forbid from a group forbid.
         */
        UNUSED_IMPORT("TC0003", Severity.WARNING, "fixture unused import",
                new LintInfo("unused-import", LintLevel.WARN, "style"));

        /**
         * Fixture numeric code space.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("TC").build();

        /**
         * Stable code id.
         */
        @NotNull
        private final String id;

        /**
         * Default severity.
         */
        @NotNull
        private final Severity severity;

        /**
         * Short summary.
         */
        @NotNull
        private final String summary;

        /**
         * Optional lint metadata.
         */
        @Nullable
        private final LintInfo lint;

        /**
         * Creates one fixture code.
         *
         * @param id stable id
         * @param severity default severity
         * @param summary short summary
         * @param lint optional lint metadata
         */
        CalcCode(@NotNull final String id,
                @NotNull final Severity severity,
                @NotNull final String summary,
                @Nullable final LintInfo lint) {
            this.id = id;
            this.severity = severity;
            this.summary = summary;
            this.lint = lint;
        }

        /**
         * Returns the stable id.
         *
         * @return diagnostic id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the fixture code space.
         *
         * @return numeric test space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns default severity.
         *
         * @return configured severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return this.severity;
        }

        /**
         * Returns the short summary.
         *
         * @return configured summary
         */
        @NotNull
        @Override
        public String summary() {
            return this.summary;
        }

        /**
         * Returns optional lint metadata.
         *
         * @return lint metadata, or {@code null}
         */
        @Nullable
        @Override
        public LintInfo lint() {
            return this.lint;
        }
    }
}

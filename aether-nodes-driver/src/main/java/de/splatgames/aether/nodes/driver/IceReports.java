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

import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Writes bounded, deterministic internal-compiler-error details to collision-safe files.
 *
 * <p>Report bodies contain expanded arguments verbatim as JSON string literals and may therefore contain secrets. The
 * first successfully written path is retained for the enclosing run. Cause traversal is iterative, stops at identity
 * cycles, omits suppressed exceptions and follows at most 64 causes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class IceReports {

    /**
     * Formats UTC report timestamps without locale- or zone-dependent text.
     */
    @NotNull
    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter
            .ofPattern("yyyyMMdd'T'HHmmss'Z'", Locale.ROOT)
            .withZone(ZoneOffset.UTC);

    /**
     * Bounds collision attempts including the unsuffixed file.
     */
    private static final int MAX_FILE_ATTEMPTS = 100;

    /**
     * Bounds cause traversal after the root throwable.
     */
    private static final int MAX_CAUSES = 64;

    /**
     * Stores compiler identity header fields.
     */
    @NotNull
    private final CompilerIdentity identity;

    /**
     * Stores the framework content identity.
     */
    @NotNull
    private final String framework;

    /**
     * Stores the report directory.
     */
    @NotNull
    private final Path directory;

    /**
     * Supplies report timestamps and a deterministic test seam.
     */
    @NotNull
    private final Clock clock;

    /**
     * Stores raw arguments until expansion completes, then expanded arguments.
     */
    @NotNull
    private List<String> arguments = List.of();

    /**
     * Stores the first successfully completed report path.
     */
    @Nullable
    private Path firstReport;

    /**
     * Creates one run-local report writer.
     *
     * @param identity compiler identity
     * @param framework framework identity text
     * @param directory report directory
     * @param clock timestamp source
     * @throws NullPointerException if an argument is {@code null}
     */
    IceReports(@NotNull final CompilerIdentity identity,
            @NotNull final String framework,
            @NotNull final Path directory,
            @NotNull final Clock clock) {
        this.identity = Objects.requireNonNull(identity, "identity");
        this.framework = Objects.requireNonNull(framework, "framework");
        this.directory = Objects.requireNonNull(directory, "directory");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Replaces report arguments with a defensive copy after expansion.
     *
     * @param arguments raw or expanded argument text in encounter order
     * @throws NullPointerException if the list or an element is {@code null}
     */
    synchronized void arguments(@NotNull final List<String> arguments) {
        this.arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
    }

    /**
     * Creates a UTF-8 report using an exclusive collision-safe file name.
     *
     * @param subject unit or driver phase that failed
     * @param failure unexpected failure
     * @return newly written report path
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if the directory or report cannot be created or written after 100 file-name attempts
     */
    @NotNull
    synchronized Path report(@NotNull final String subject, @NotNull final Throwable failure) throws IOException {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(failure, "failure");
        Files.createDirectories(this.directory);
        final Instant instant = Instant.now(this.clock);
        final String stem = this.identity.language() + "-ice-" + TIMESTAMP.format(instant)
                + '-' + ProcessHandle.current().pid();
        FileAlreadyExistsException collision = null;
        for (int attempt = 1; attempt <= MAX_FILE_ATTEMPTS; attempt++) {
            final String suffix = attempt == 1 ? "" : "-" + attempt;
            final Path path = this.directory.resolve(stem + suffix + ".txt");
            try {
                try (BufferedWriter writer = Files.newBufferedWriter(
                        path,
                        StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE_NEW,
                        StandardOpenOption.WRITE)) {
                    this.writeBody(writer, subject, failure);
                }
            } catch (final FileAlreadyExistsException exception) {
                collision = exception;
                continue;
            }
            if (this.firstReport == null) {
                this.firstReport = path;
            }
            return path;
        }
        throw Objects.requireNonNull(collision, "collision");
    }

    /**
     * Returns the first report completed by this run.
     *
     * @return report path, or {@code null} if none completed
     */
    @Nullable
    synchronized Path firstReport() {
        return this.firstReport;
    }

    /**
     * Writes the exact report header, arguments and bounded stack trace.
     *
     * @param writer open UTF-8 report writer
     * @param subject failure subject
     * @param failure root failure
     * @throws IOException if writing fails
     */
    private void writeBody(@NotNull final BufferedWriter writer,
            @NotNull final String subject,
            @NotNull final Throwable failure) throws IOException {
        line(writer, "internal compiler error report");
        line(writer, "language: " + this.identity.language());
        line(writer, "version: " + this.identity.version());
        line(writer, "implementation: " + this.identity.implementationDigest().toHex());
        line(writer, "framework: " + this.framework);
        line(writer, "java.version: " + property("java.version"));
        line(writer, "java.vendor: " + property("java.vendor"));
        line(writer, "os.name: " + property("os.name"));
        line(writer, "os.arch: " + property("os.arch"));
        line(writer, "subject: " + subject);
        line(writer, "arguments:");
        for (final String argument : this.arguments) {
            line(writer, "  " + JsonWriter.compact().value(argument).toJson());
        }
        line(writer, "failure:");
        writeThrowable(writer, failure, false);
        final Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        seen.add(failure);
        Throwable cause = failure.getCause();
        int depth = 0;
        while (cause != null && depth < MAX_CAUSES && seen.add(cause)) {
            writeThrowable(writer, cause, true);
            cause = cause.getCause();
            depth++;
        }
    }

    /**
     * Writes one throwable and all of its stack frames.
     *
     * @param writer report writer
     * @param failure throwable to render
     * @param caused whether to prefix the throwable as a cause
     * @throws IOException if writing fails
     */
    private static void writeThrowable(@NotNull final BufferedWriter writer,
            @NotNull final Throwable failure,
            final boolean caused) throws IOException {
        line(writer, (caused ? "Caused by: " : "") + failure);
        for (final StackTraceElement frame : failure.getStackTrace()) {
            line(writer, "\tat " + frame);
        }
    }

    /**
     * Returns one environment property with a stable absent sentinel.
     *
     * @param name property name
     * @return property value or {@code unknown}
     */
    @NotNull
    private static String property(@NotNull final String name) {
        return System.getProperty(name, "unknown");
    }

    /**
     * Writes text followed by one LF, independent of the host platform.
     *
     * @param writer report writer
     * @param text line text
     * @throws IOException if writing fails
     */
    private static void line(@NotNull final BufferedWriter writer, @NotNull final String text) throws IOException {
        writer.write(text);
        writer.write('\n');
    }
}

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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CoderResult;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AccessDeniedException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Expands direct UTF-8 argument files and an optional options environment variable into one flat argument stream.
 *
 * <p>A lone {@code @} is literal and {@code @@text} becomes {@code @text}. A token {@code @path} read from the command
 * line or environment reads that file relative to the working directory when needed. Tokens inside files are never
 * recursively expanded. Each file is limited to 16,777,216 bytes and one expansion call accepts up to 67,108,864 file
 * bytes. Missing, unreadable, oversized, malformed, or nested files produce diagnostics rather than exceptions.
 *
 * <p>File I/O is blocking. Cancellation is checked before each file and every 65,536 decoded UTF-16 units while
 * tokenizing; it propagates as {@link de.splatgames.aether.nodes.control.CancelledException}. The utility is stateless
 * and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArgumentFileExpander {

    /**
     * Maximum bytes read from one argument file before rejecting it.
     */
    private static final int MAX_FILE_BYTES = 16_777_216;

    /**
     * Maximum cumulative argument-file bytes accepted by one call.
     */
    private static final int MAX_TOTAL_BYTES = 67_108_864;

    /**
     * Stream buffer used while enforcing the read bound.
     */
    private static final int READ_BUFFER_SIZE = 65_536;

    /**
     * Prevents construction of the static expansion utility.
     */
    private ArgumentFileExpander() {
    }

    /**
     * Expands command-line argument files without an options environment variable or cancellation token.
     *
     * @param args caller's original argument list
     * @param workingDirectory base used only for relative argument-file paths
     * @return immutable expanded arguments and diagnostics
     * @throws NullPointerException if an argument or argument-list element is {@code null}
     */
    @Blocking
    @NotNull
    public static ExpandedArguments expand(@NotNull final List<String> args,
            @NotNull final Path workingDirectory) {
        return expand(args, workingDirectory, Map.of(), null, Cancellation.NONE);
    }

    /**
     * Expands an optional environment stream followed by the caller's original arguments.
     *
     * <p>The environment stream uses spaces, tabs, CR, LF, and form feed as separators outside quotes. Quotes can occur
     * anywhere in a token; backslashes and number signs have no special meaning. An absent variable or one containing
     * only those separators contributes no tokens. Argument files use strict UTF-8; an initial BOM is removed and any
     * other U+FEFF is retained.
     *
     * @param args caller's original argument list
     * @param workingDirectory base used only for relative argument-file paths
     * @param environment environment-variable map
     * @param envOptionsVariable selected variable name, or {@code null} to disable environment options
     * @param cancellation cancellation token
     * @return immutable expanded arguments and diagnostics
     * @throws NullPointerException if a non-null argument or argument-list element is {@code null}
     * @throws IllegalArgumentException if {@code envOptionsVariable} is empty
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Blocking
    @NotNull
    public static ExpandedArguments expand(@NotNull final List<String> args,
            @NotNull final Path workingDirectory,
            @NotNull final Map<String, String> environment,
            @Nullable final String envOptionsVariable,
            @NotNull final Cancellation cancellation) {
        final List<String> copiedArgs = List.copyOf(Objects.requireNonNull(args, "args"));
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(cancellation, "cancellation");
        if (envOptionsVariable != null && envOptionsVariable.isEmpty()) {
            throw new IllegalArgumentException("environment options variable name must not be empty");
        }
        final List<RawArgument> input = new ArrayList<>();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        DiagnosticList environmentDiagnostics = DiagnosticList.empty();
        if (envOptionsVariable != null) {
            final String environmentText = environment.get(envOptionsVariable);
            if (environmentText != null) {
                final EnvironmentTokenizer.Result result =
                        EnvironmentTokenizer.tokenize(environmentText, envOptionsVariable);
                for (int index = 0; index < result.tokens().size(); index++) {
                    input.add(new RawArgument(
                            result.tokens().get(index),
                            new ValueOrigin.Environment(envOptionsVariable, index)));
                }
                environmentDiagnostics = result.diagnostics();
            }
        }
        for (int index = 0; index < copiedArgs.size(); index++) {
            input.add(new RawArgument(copiedArgs.get(index), new ValueOrigin.CommandLine(index)));
        }

        final List<String> expanded = new ArrayList<>();
        final List<ValueOrigin> origins = new ArrayList<>();
        long totalBytes = 0L;
        boolean totalExceeded = false;
        boolean environmentDiagnosticsAdded = environmentDiagnostics.isEmpty();
        for (final RawArgument argument : input) {
            if (!environmentDiagnosticsAdded && argument.origin() instanceof ValueOrigin.CommandLine) {
                diagnostics.addAll(environmentDiagnostics.all());
                environmentDiagnosticsAdded = true;
            }
            final String text = argument.text();
            if (text.length() <= 1 || text.charAt(0) != '@') {
                expanded.add(text);
                origins.add(argument.origin());
                continue;
            }
            if (text.charAt(1) == '@') {
                expanded.add(text.substring(1));
                origins.add(argument.origin());
                continue;
            }
            cancellation.checkCancelled();
            final String fileText = text.substring(1);
            if (totalExceeded) {
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText,
                        "argument files exceed 67108864 bytes in total",
                        argument.origin()));
                continue;
            }
            final Path writtenPath;
            try {
                writtenPath = Path.of(fileText);
            } catch (final InvalidPathException _) {
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText, "invalid path", argument.origin()));
                continue;
            }
            final Path resolved = writtenPath.isAbsolute()
                    ? writtenPath : workingDirectory.resolve(writtenPath);
            final byte[] bytes;
            try {
                final BasicFileAttributes attributes =
                        Files.readAttributes(resolved, BasicFileAttributes.class);
                if (!attributes.isRegularFile()) {
                    diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                            fileText, "not a regular file", argument.origin()));
                        continue;
                }
                final long remainingTotal = MAX_TOTAL_BYTES - totalBytes;
                final int readLimit = (int) Math.min((long) MAX_FILE_BYTES + 1L, remainingTotal + 1L);
                bytes = readBounded(resolved, readLimit);
            } catch (final NoSuchFileException _) {
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText, "file not found", argument.origin()));
                continue;
            } catch (final AccessDeniedException | SecurityException _) {
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText, "permission denied", argument.origin()));
                continue;
            } catch (final IOException exception) {
                final String message = exception.getMessage();
                final String reason = "I/O error: "
                        + (message == null ? exception.getClass().getSimpleName() : message);
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(fileText, reason, argument.origin()));
                continue;
            }
            if (bytes.length > MAX_FILE_BYTES) {
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText,
                        "file is larger than 16777216 bytes",
                        argument.origin()));
                continue;
            }
            if (totalBytes + bytes.length > MAX_TOTAL_BYTES) {
                totalExceeded = true;
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText,
                        "argument files exceed 67108864 bytes in total",
                        argument.origin()));
                continue;
            }
            totalBytes += bytes.length;
            final DecodeResult decoded = decode(bytes);
            if (decoded.error() != null) {
                diagnostics.add(CliDiagnostics.unreadableArgumentFile(
                        fileText, decoded.error(), argument.origin()));
                continue;
            }
            final String decodedText = Objects.requireNonNull(decoded.text(), "decoded text");
            final String withoutBom = !decodedText.isEmpty() && decodedText.charAt(0) == '﻿'
                    ? decodedText.substring(1) : decodedText;
            final ArgumentFileTokenizer.Result tokenized =
                    ArgumentFileTokenizer.tokenize(withoutBom, writtenPath, cancellation);
            for (final ArgumentFileTokenizer.Token token : tokenized.tokens()) {
                expanded.add(token.text());
                origins.add(new ValueOrigin.ArgumentFile(writtenPath, token.line(), token.index()));
            }
            diagnostics.addAll(tokenized.diagnostics().all());
        }
        if (!environmentDiagnosticsAdded) {
            diagnostics.addAll(environmentDiagnostics.all());
        }
        return new ExpandedArguments(expanded, origins, DiagnosticList.of(diagnostics));
    }

    /**
     * Reads no more than a caller-selected bound from a regular file.
     *
     * @param file file to read
     * @param limit maximum bytes returned
     * @return file prefix up to {@code limit} bytes
     * @throws IOException if reading fails
     */
    private static byte @NotNull [] readBounded(@NotNull final Path file, final int limit) throws IOException {
        final ByteArrayOutputStream output = new ByteArrayOutputStream(Math.min(limit, READ_BUFFER_SIZE));
        final byte[] buffer = new byte[READ_BUFFER_SIZE];
        try (InputStream input = Files.newInputStream(file)) {
            while (output.size() < limit) {
                final int remaining = limit - output.size();
                final int read = input.read(buffer, 0, Math.min(buffer.length, remaining));
                if (read < 0) {
                    break;
                }
                if (read == 0) {
                    final int single = input.read();
                    if (single < 0) {
                        break;
                    }
                    output.write(single);
                } else {
                    output.write(buffer, 0, read);
                }
            }
        }
        return output.toByteArray();
    }

    /**
     * Strictly decodes UTF-8 and retains the first malformed byte offset.
     *
     * @param bytes complete bounded file bytes
     * @return decoded text or one error reason
     */
    @NotNull
    private static DecodeResult decode(@NotNull final byte[] bytes) {
        final ByteBuffer input = ByteBuffer.wrap(bytes);
        final CharBuffer output = CharBuffer.allocate(bytes.length);
        final var decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        final CoderResult decoded = decoder.decode(input, output, true);
        if (decoded.isError()) {
            return new DecodeResult(null, "malformed UTF-8 at byte " + input.position());
        }
        final CoderResult flushed = decoder.flush(output);
        if (flushed.isError()) {
            try {
                flushed.throwException();
            } catch (final CharacterCodingException _) {
                return new DecodeResult(null, "malformed UTF-8 at byte " + input.position());
            }
        }
        output.flip();
        return new DecodeResult(output.toString(), null);
    }

    /**
     * Holds one original environment or command-line token and its origin.
     *
     * @param text token text
     * @param origin token origin
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RawArgument(@NotNull String text, @NotNull ValueOrigin origin) {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private RawArgument {
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(origin, "origin");
        }
    }

    /**
     * Holds either decoded text or a strict-decoding error.
     *
     * @param text decoded text, or {@code null} on failure
     * @param error concise failure reason, or {@code null} on success
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DecodeResult(@Nullable String text, @Nullable String error) {
    }
}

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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.internal.TempDirectories;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Copies a bounded reproduction bundle for a failed generated-code invocation.
 *
 * <p>Missing and non-regular declared inputs are skipped. Any I/O or security failure abandons and removes the partial
 * bundle. A completed bundle belongs to the caller and is never deleted by the framework.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InputPreservation {

    /**
     * Maximum number of declared regular files copied into one bundle.
     */
    private static final int MAX_FILES = 64;

    /**
     * Maximum total copied input bytes.
     */
    private static final long MAX_BYTES = 67_108_864L;

    /**
     * Transfer buffer size for limit-aware input copies.
     */
    private static final int COPY_BUFFER_BYTES = 8_192;

    /**
     * Maximum entries removed from a partial failed bundle.
     */
    private static final int CLEANUP_ENTRIES = 1_024;

    /**
     * Prevents construction of the static utility.
     */
    private InputPreservation() {
    }

    /**
     * Creates one unique reproduction directory below a caller-owned parent.
     *
     * @param directory preservation parent
     * @param invocation invocation whose inputs and command are retained
     * @param exec settled process result whose standard error is retained
     * @param arguments operation arguments before response-file substitution
     * @return completed path, or a failed marker when preservation could not finish
     * @throws NullPointerException if an argument or argument element is {@code null}
     */
    @NotNull
    static Preservation preserve(@NotNull final Path directory,
            @NotNull final Invocation invocation,
            @NotNull final ExecResult exec,
            @NotNull final List<String> arguments) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(invocation, "invocation");
        Objects.requireNonNull(exec, "exec");
        final List<String> argumentSnapshot = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        Path bundle = null;
        try {
            final Path parent = directory.toAbsolutePath().normalize();
            Files.createDirectories(parent);
            bundle = Files.createTempDirectory(parent, toolName(invocation) + '-');
            copyInputs(bundle, invocation.inputs());
            Files.writeString(bundle.resolve("command.txt"), commandText(invocation, argumentSnapshot),
                    StandardCharsets.UTF_8);
            Files.writeString(bundle.resolve("stderr.txt"), exec.stderr().utf8(), StandardCharsets.UTF_8);
            return new Preservation(bundle, false);
        } catch (final IOException | SecurityException exception) {
            if (bundle != null) {
                TempDirectories.deleteRecursively(bundle, CLEANUP_ENTRIES);
            }
            return new Preservation(null, true);
        }
    }

    /**
     * Copies unique regular inputs while applying count and byte limits.
     *
     * @param directory completed bundle directory
     * @param inputs absolute declared inputs
     * @throws IOException if metadata or copying fails
     * @throws SecurityException if the provider denies an operation
     */
    private static void copyInputs(@NotNull final Path directory, @NotNull final List<Path> inputs) throws IOException {
        final Set<String> issuedNames = new HashSet<>(Set.of("command.txt", "stderr.txt"));
        int files = 0;
        long bytes = 0;
        for (final Path input : inputs) {
            if (files == MAX_FILES) {
                break;
            }
            if (!Files.isRegularFile(input)) {
                continue;
            }
            final long remaining = MAX_BYTES - bytes;
            if (Files.size(input) > remaining) {
                continue;
            }
            final String name = uniqueName(fileName(input), issuedNames);
            final long copied = copyBounded(input, directory.resolve(name), remaining);
            if (copied < 0) {
                continue;
            }
            issuedNames.add(name);
            files++;
            bytes += copied;
        }
    }

    /**
     * Copies one input without allowing concurrent growth to exceed the remaining bundle budget.
     *
     * @param input source file
     * @param output new destination file
     * @param maximum maximum bytes that may be copied
     * @return copied byte count, or {@code -1} when the source grew beyond the bound
     * @throws IOException if opening, reading, writing, or cleanup fails
     */
    private static long copyBounded(@NotNull final Path input,
            @NotNull final Path output,
            final long maximum) throws IOException {
        final byte[] buffer = new byte[COPY_BUFFER_BYTES];
        boolean complete = false;
        try (InputStream source = Files.newInputStream(input);
             OutputStream target = Files.newOutputStream(
                     output, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
            long copied = 0;
            while (true) {
                final int allowance = (int) Math.min(buffer.length, maximum - copied + 1);
                final int count = source.read(buffer, 0, allowance);
                if (count < 0) {
                    complete = true;
                    return copied;
                }
                if (count > maximum - copied) {
                    return -1;
                }
                target.write(buffer, 0, count);
                copied += count;
            }
        } finally {
            if (!complete) {
                Files.deleteIfExists(output);
            }
        }
    }

    /**
     * Writes executable, prefix arguments, and operation arguments one per line.
     *
     * @param invocation source invocation
     * @param arguments operation arguments before response substitution
     * @return UTF-8 command description text
     */
    @NotNull
    private static String commandText(@NotNull final Invocation invocation,
            @NotNull final List<String> arguments) {
        final StringBuilder text = new StringBuilder(invocation.tool().executable().toString()).append('\n');
        for (final String argument : invocation.tool().prefixArguments()) {
            text.append(argument).append('\n');
        }
        for (final String argument : arguments) {
            text.append(argument).append('\n');
        }
        return text.toString();
    }

    /**
     * Derives a safe temporary-directory prefix from the invoked executable name.
     *
     * @param invocation source invocation
     * @return file name or a stable fallback
     */
    @NotNull
    private static String toolName(@NotNull final Invocation invocation) {
        final Path name = invocation.tool().executable().getFileName();
        final String text = name == null ? "tool" : name.toString();
        return text.length() < 3 ? text + "tool" : text;
    }

    /**
     * Derives a copied input file name.
     *
     * @param input absolute input path
     * @return file name or {@code input}
     */
    @NotNull
    private static String fileName(@NotNull final Path input) {
        final Path name = input.getFileName();
        if (name == null || name.toString().isEmpty()) {
            return "input";
        }
        return name.toString();
    }

    /**
     * Appends the first free numeric suffix before a file extension.
     *
     * @param name preferred file name
     * @param issued already reserved names
     * @return preferred or first free suffixed name
     */
    @NotNull
    private static String uniqueName(@NotNull final String name, @NotNull final Set<String> issued) {
        if (!issued.contains(name)) {
            return name;
        }
        final int dot = name.lastIndexOf('.');
        final String stem = dot > 0 ? name.substring(0, dot) : name;
        final String extension = dot > 0 ? name.substring(dot) : "";
        int suffix = 2;
        String candidate = stem + '-' + suffix + extension;
        while (issued.contains(candidate)) {
            suffix++;
            candidate = stem + '-' + suffix + extension;
        }
        return candidate;
    }

    /**
     * Reports whether preservation completed and where the bundle lives.
     *
     * @param path completed bundle path, or {@code null}
     * @param failed whether an I/O or security failure prevented preservation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Preservation(@Nullable Path path, boolean failed) {
    }
}

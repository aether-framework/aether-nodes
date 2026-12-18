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

package de.splatgames.aether.nodes.process.exec;

import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

/**
 * Implements deterministic child-process scripts using only JDK facilities.
 *
 * <p>The class path intentionally contains only test classes and the helper never references framework classes at run
 * time. Tokens are interpreted in order so tests can combine output, process trees, synchronization, and exit behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeTool {

    /**
     * Output write chunk.
     */
    private static final int CHUNK_BYTES = 8_192;

    /**
     * Prevents construction of the command-line helper.
     */
    private FakeTool() {
    }

    /**
     * Interprets script tokens in argument order.
     *
     * @param arguments deterministic script tokens
     * @throws Exception if a requested file or child launch operation fails
     */
    public static void main(@NotNull final String @NotNull [] arguments) throws Exception {
        int index = 0;
        while (index < arguments.length) {
            final String token = arguments[index];
            if (token.equals("echo-args")) {
                echoArguments(arguments, index + 1);
                return;
            } else if (token.startsWith("out:")) {
                writePattern(System.out, Long.parseLong(token.substring(4)), 'a');
            } else if (token.startsWith("err:")) {
                writePattern(System.err, Long.parseLong(token.substring(4)), 'A');
            } else if (token.startsWith("text-out:")) {
                writeText(System.out, token.substring(9));
            } else if (token.startsWith("text-err:")) {
                writeText(System.err, token.substring(9));
            } else if (token.equals("stdin-to-out")) {
                copy(System.in, System.out);
            } else if (token.startsWith("sleep:")) {
                Thread.sleep(Long.parseLong(token.substring(6)));
            } else if (token.equals("hang")) {
                Thread.sleep(Long.MAX_VALUE);
            } else if (token.equals("ignore-term")) {
                Runtime.getRuntime().addShutdownHook(new Thread(() -> sleepUnchecked(60_000L)));
            } else if (token.startsWith("term-message:")) {
                final String message = token.substring(13);
                Runtime.getRuntime().addShutdownHook(new Thread(() -> writeTextUnchecked(System.out, message)));
            } else if (token.startsWith("pid-file:")) {
                writePid(Path.of(token.substring(9)));
            } else if (token.startsWith("await-file:")) {
                awaitFile(Path.of(token.substring(11)));
            } else if (token.startsWith("spawn:")) {
                final int count = Integer.parseInt(token.substring(6));
                final int first = index + 1;
                final int end = first + count;
                if (end > arguments.length) {
                    System.err.println("spawn token exceeds script");
                    System.exit(98);
                }
                spawn(List.of(arguments).subList(first, end));
                index = end - 1;
            } else if (token.startsWith("print-env:")) {
                final String value = System.getenv(token.substring(10));
                System.out.println(value == null ? "<unset>" : value);
                System.out.flush();
            } else if (token.equals("print-cwd")) {
                System.out.println(Path.of("").toAbsolutePath().normalize());
                System.out.flush();
            } else if (token.startsWith("exit:")) {
                System.out.flush();
                System.err.flush();
                System.exit(Integer.parseInt(token.substring(5)));
            } else {
                System.err.println("unknown FakeTool token: " + token);
                System.err.flush();
                System.exit(98);
            }
            index++;
        }
    }

    /**
     * Writes every remaining argument as lowercase four-digit UTF-16 units and stops token interpretation.
     *
     * @param arguments complete command-line arguments
     * @param first first argument to encode
     */
    private static void echoArguments(@NotNull final String @NotNull [] arguments,
            final int first) {
        for (int argumentIndex = first; argumentIndex < arguments.length; argumentIndex++) {
            final String argument = arguments[argumentIndex];
            final StringBuilder line = new StringBuilder(argument.length() * 4);
            for (int index = 0; index < argument.length(); index++) {
                final int value = argument.charAt(index);
                line.append(Character.forDigit((value >>> 12) & 0xF, 16));
                line.append(Character.forDigit((value >>> 8) & 0xF, 16));
                line.append(Character.forDigit((value >>> 4) & 0xF, 16));
                line.append(Character.forDigit(value & 0xF, 16));
            }
            System.out.println(line);
        }
        System.out.flush();
    }

    /**
     * Writes a deterministic alphabet pattern without allocating the requested total size.
     *
     * @param output destination stream
     * @param bytes total byte count
     * @param first first ASCII letter
     * @throws IOException if writing fails
     */
    private static void writePattern(@NotNull final OutputStream output,
            final long bytes,
            final char first) throws IOException {
        final byte[] chunk = new byte[CHUNK_BYTES];
        long written = 0L;
        while (written < bytes) {
            final int length = (int) Math.min(chunk.length, bytes - written);
            for (int index = 0; index < length; index++) {
                chunk[index] = (byte) (first + (written + index) % 26L);
            }
            output.write(chunk, 0, length);
            written += length;
        }
        output.flush();
    }

    /**
     * Writes one UTF-8 line and flushes it.
     *
     * @param output destination stream
     * @param text line content
     */
    private static void writeText(@NotNull final OutputStream output, @NotNull final String text) {
        try {
            output.write((text + '\n').getBytes(StandardCharsets.UTF_8));
            output.flush();
        } catch (final IOException exception) {
            throw new IllegalStateException("cannot write FakeTool text", exception);
        }
    }

    /**
     * Writes one shutdown-hook line while suppressing a closed-pipe failure.
     *
     * @param output destination stream
     * @param text line content
     */
    private static void writeTextUnchecked(@NotNull final OutputStream output, @NotNull final String text) {
        try {
            output.write((text + '\n').getBytes(StandardCharsets.UTF_8));
            output.flush();
        } catch (final IOException exception) {
            // A forcible kill can close the inherited pipe during the hook.
        }
    }

    /**
     * Copies stdin to stdout in bounded chunks until EOF.
     *
     * @param input standard input
     * @param output standard output
     * @throws IOException if reading or writing fails
     */
    private static void copy(@NotNull final InputStream input, @NotNull final OutputStream output) throws IOException {
        final byte[] chunk = new byte[CHUNK_BYTES];
        int read = input.read(chunk);
        while (read >= 0) {
            if (read > 0) {
                output.write(chunk, 0, read);
            }
            read = input.read(chunk);
        }
        output.flush();
    }

    /**
     * Publishes the current pid through an atomic move.
     *
     * @param file destination file
     * @throws IOException if the pid cannot be published
     */
    private static void writePid(@NotNull final Path file) throws IOException {
        final Path absolute = file.toAbsolutePath();
        final Path parent = absolute.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final Path temporary = absolute.resolveSibling(
                absolute.getFileName() + ".tmp-" + ProcessHandle.current().pid());
        Files.writeString(temporary, Long.toString(ProcessHandle.current().pid()), StandardCharsets.US_ASCII);
        Files.move(temporary, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }

    /**
     * Waits at most ten seconds for a synchronization file.
     *
     * @param file awaited file
     * @throws InterruptedException if the helper is interrupted
     */
    private static void awaitFile(@NotNull final Path file) throws InterruptedException {
        final long deadline = System.nanoTime() + 10_000_000_000L;
        while (!Files.exists(file) && System.nanoTime() - deadline < 0L) {
            Thread.sleep(10L);
        }
        if (!Files.exists(file)) {
            System.exit(99);
        }
    }

    /**
     * Starts another FakeTool JVM that inherits all three standard streams.
     *
     * @param script child script tokens
     * @throws IOException if launch fails
     * @throws URISyntaxException if the test-classes code source is not a file URI
     */
    private static void spawn(@NotNull final List<String> script) throws IOException, URISyntaxException {
        final List<String> command = new ArrayList<>();
        command.add(javaExecutable().toString());
        command.add("-Xshare:auto");
        command.add("-XX:TieredStopAtLevel=1");
        command.add("-XX:+UseSerialGC");
        command.add("-Xmx64m");
        command.add("-cp");
        command.add(Path.of(FakeTool.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString());
        command.add(FakeTool.class.getName());
        command.addAll(script);
        new ProcessBuilder(command)
                .redirectInput(ProcessBuilder.Redirect.INHERIT)
                .redirectOutput(ProcessBuilder.Redirect.INHERIT)
                .redirectError(ProcessBuilder.Redirect.INHERIT)
                .start();
    }

    /**
     * Resolves the current JVM executable portably.
     *
     * @return absolute Java executable path
     */
    @NotNull
    private static Path javaExecutable() {
        final String executable = System.getProperty("os.name", "").startsWith("Windows") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toAbsolutePath().normalize();
    }

    /**
     * Keeps a shutdown hook alive while preserving interruption.
     *
     * @param milliseconds bounded delay
     */
    private static void sleepUnchecked(final long milliseconds) {
        try {
            Thread.sleep(milliseconds);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}

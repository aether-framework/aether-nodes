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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Differentially checks LLVM IR spellings by assembling and executing one module with {@code lli}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class LlvmLiteralDifferentialTest {

    @Test
    @DisplayName("LLVM literals expose exact bytes when lli 17 or newer is available on a non-Windows host")
    void generatedLiteralsMatchLli() throws IOException {
        assumeFalse(System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win"),
                "the oracle calls the POSIX write function");
        final String lli = findLli();
        assumeTrue(lli != null, "none of lli, lli-21 or lli-17 answered --version within 10 seconds");

        final SplittableRandom random = new SplittableRandom(0xE3);
        final StringBuilder globals = new StringBuilder(1_000_000);
        final StringBuilder body = new StringBuilder(300_000).append("define i32 @main() {\nentry:\n");
        final ByteArrayOutputStream expected = new ByteArrayOutputStream();
        int writeIndex = appendStringGlobals(globals, body, expected, random);
        writeIndex = appendRawBytes(globals, body, expected, writeIndex);
        writeIndex = appendDoubleGlobals(globals, body, expected, random, writeIndex);
        appendFloatGlobals(globals, body, expected, random, writeIndex);
        appendIdentifierGlobals(globals, random);
        appendMetadataStrings(globals);
        body.append("  ret i32 0\n}\n");
        final String module = "declare i64 @write(i32, ptr, i64)\n" + globals + body;

        final Path output = Path.of("target", "llvm-literal-output.bin");
        final Path errors = Path.of("target", "llvm-literal-errors.txt");
        Files.createDirectories(output.getParent());
        Files.deleteIfExists(output);
        Files.deleteIfExists(errors);
        final Process process = new ProcessBuilder(lli, "-")
                .redirectOutput(output.toFile())
                .redirectError(errors.toFile())
                .start();
        process.getOutputStream().write(module.getBytes(StandardCharsets.UTF_8));
        process.getOutputStream().close();
        final boolean finished = waitFor(process, 30);
        if (!finished) {
            process.destroyForcibly();
            throw new AssertionError("lli did not finish the generated module within 30 seconds");
        }
        final String error = Files.readString(errors, StandardCharsets.UTF_8);
        assertThat(process.exitValue()).as(error).isZero();
        assertThat(Files.readAllBytes(output)).containsExactly(expected.toByteArray());
        Files.deleteIfExists(output);
        Files.deleteIfExists(errors);
    }

    /**
     * Adds all BMP scalar values in chunks and seeded random valid strings.
     *
     * @param globals module-level constant definitions
     * @param body write calls in {@code main}
     * @param expected expected stdout bytes
     * @param random deterministic source
     * @return the next write-call index
     */
    private static int appendStringGlobals(@NotNull final StringBuilder globals,
                                           @NotNull final StringBuilder body,
                                           @NotNull final ByteArrayOutputStream expected,
                                           @NotNull final SplittableRandom random) {
        final List<String> values = new ArrayList<>();
        StringBuilder chunk = new StringBuilder(4_096);
        for (int codePoint = 0; codePoint <= Character.MAX_VALUE; codePoint++) {
            if (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                continue;
            }
            chunk.append((char) codePoint);
            if (chunk.length() == 4_096) {
                values.add(chunk.toString());
                chunk = new StringBuilder(4_096);
            }
        }
        if (!chunk.isEmpty()) {
            values.add(chunk.toString());
        }
        for (int sample = 0; sample < 200; sample++) {
            values.add(randomScalarString(random, random.nextInt(40)));
        }

        int writeIndex = 0;
        for (int index = 0; index < values.size(); index++) {
            final byte[] bytes = values.get(index).getBytes(StandardCharsets.UTF_8);
            globals.append("@s").append(index).append(" = private constant ")
                    .append(LlvmIrLiterals.cString(values.get(index), false)).append('\n');
            appendWrite(body, "@s" + index, bytes.length, writeIndex++);
            expected.writeBytes(bytes);
        }
        return writeIndex;
    }

    /**
     * Adds one global containing every possible raw byte.
     *
     * @param globals module-level constant definitions
     * @param body write calls in {@code main}
     * @param expected expected stdout bytes
     * @param writeIndex next write-call index
     * @return the following write-call index
     */
    private static int appendRawBytes(@NotNull final StringBuilder globals,
                                      @NotNull final StringBuilder body,
                                      @NotNull final ByteArrayOutputStream expected,
                                      final int writeIndex) {
        final byte[] bytes = new byte[256];
        for (int index = 0; index < bytes.length; index++) {
            bytes[index] = (byte) index;
        }
        globals.append("@raw = private constant ").append(LlvmIrLiterals.bytes(bytes)).append('\n');
        appendWrite(body, "@raw", bytes.length, writeIndex);
        expected.writeBytes(bytes);
        return writeIndex + 1;
    }

    /**
     * Adds 1,000 binary64 globals and their raw-memory write calls.
     *
     * @param globals module-level constant definitions
     * @param body write calls in {@code main}
     * @param expected expected stdout bytes
     * @param random deterministic source
     * @param firstWrite first write-call index
     * @return the next write-call index
     */
    private static int appendDoubleGlobals(@NotNull final StringBuilder globals,
                                           @NotNull final StringBuilder body,
                                           @NotNull final ByteArrayOutputStream expected,
                                           @NotNull final SplittableRandom random,
                                           final int firstWrite) {
        int writeIndex = firstWrite;
        for (int index = 0; index < 1_000; index++) {
            final long bits = switch (index) {
                case 0 -> 0L;
                case 1 -> Long.MIN_VALUE;
                case 2 -> 0x7FF8000000000001L;
                case 3 -> 0xFFF0000000000000L;
                default -> random.nextLong();
            };
            globals.append("@d").append(index).append(" = private constant double ")
                    .append(LlvmIrLiterals.floatingHex(Double.longBitsToDouble(bits))).append('\n');
            appendWrite(body, "@d" + index, Long.BYTES, writeIndex++);
            appendLittleEndian(expected, bits, Long.BYTES);
        }
        return writeIndex;
    }

    /**
     * Adds 1,000 binary32 globals and their raw-memory write calls.
     *
     * @param globals module-level constant definitions
     * @param body write calls in {@code main}
     * @param expected expected stdout bytes
     * @param random deterministic source
     * @param firstWrite first write-call index
     * @return the next write-call index
     */
    private static int appendFloatGlobals(@NotNull final StringBuilder globals,
                                          @NotNull final StringBuilder body,
                                          @NotNull final ByteArrayOutputStream expected,
                                          @NotNull final SplittableRandom random,
                                          final int firstWrite) {
        int writeIndex = firstWrite;
        for (int index = 0; index < 1_000; index++) {
            final int bits = switch (index) {
                case 0 -> 0;
                case 1 -> Integer.MIN_VALUE;
                case 2 -> 0x7FC00001;
                case 3 -> 0x7F800001;
                default -> random.nextInt();
            };
            globals.append("@f").append(index).append(" = private constant float ")
                    .append(LlvmIrLiterals.floatingHex(Float.intBitsToFloat(bits))).append('\n');
            appendWrite(body, "@f" + index, Integer.BYTES, writeIndex++);
            appendLittleEndian(expected, bits & 0xFFFFFFFFL, Integer.BYTES);
        }
        return writeIndex;
    }

    /**
     * Adds quoted and unquoted named globals to exercise identifier grammar.
     *
     * @param globals module-level definitions
     * @param random deterministic source
     */
    private static void appendIdentifierGlobals(@NotNull final StringBuilder globals,
                                                @NotNull final SplittableRandom random) {
        for (int index = 0; index < 500; index++) {
            final String name = switch (index) {
                case 0 -> ".L";
                case 1 -> "-leading";
                case 2 -> "a.b-c_1";
                default -> randomScalarString(random, random.nextInt(20)) + " name " + index;
            };
            globals.append(LlvmIrLiterals.identifier('@', name)).append(" = private global i8 0\n");
        }
    }

    /**
     * Adds metadata strings that require byte escapes for controls, quotation marks, backslashes and UTF-8 bytes.
     *
     * @param globals module-level definitions
     */
    private static void appendMetadataStrings(@NotNull final StringBuilder globals) {
        final String value = "a\u0000b\"\\ÿ\n😀";
        globals.append("!0 = !{").append(LlvmIrLiterals.metadataString(value)).append("}\n");
    }

    /**
     * Adds one POSIX write call using a globally defined byte address.
     *
     * @param body generated function body
     * @param global global identifier including {@code @}
     * @param length byte count to write
     * @param index unique SSA result suffix
     */
    private static void appendWrite(@NotNull final StringBuilder body, @NotNull final String global,
                                    final int length, final int index) {
        body.append("  %w").append(index).append(" = call i64 @write(i32 1, ptr ")
                .append(global).append(", i64 ").append(length).append(")\n");
    }

    /**
     * Appends the low-order bytes of one raw bit pattern in host little-endian order.
     *
     * @param out expected-byte destination
     * @param bits raw value
     * @param bytes number of low-order bytes
     */
    private static void appendLittleEndian(@NotNull final ByteArrayOutputStream out, final long bits, final int bytes) {
        for (int index = 0; index < bytes; index++) {
            out.write((int) (bits >>> (index * 8)) & 0xFF);
        }
    }

    /**
     * Creates a well-formed string from deterministic scalar values.
     *
     * @param random deterministic source
     * @param length number of scalar values
     * @return the generated string
     */
    @NotNull
    private static String randomScalarString(@NotNull final SplittableRandom random, final int length) {
        final StringBuilder value = new StringBuilder(length * 2);
        for (int index = 0; index < length; index++) {
            int codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            while (codePoint == 0
                    || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)) {
                codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            }
            value.appendCodePoint(codePoint);
        }
        return value.toString();
    }

    /**
     * Finds the first available supported LLVM interpreter.
     *
     * @return its command name, or {@code null} when none responds
     */
    @Nullable
    private static String findLli() {
        for (final String candidate : List.of("lli", "lli-21", "lli-17")) {
            try {
                final Process process = new ProcessBuilder(candidate, "--version").start();
                final boolean finished = waitFor(process, 10);
                if (!finished) {
                    process.destroyForcibly();
                } else if (process.exitValue() == 0) {
                    return candidate;
                }
            } catch (final IOException exception) {
                // The next known executable name may still be available.
            }
        }
        return null;
    }

    /**
     * Waits for one exact child process while preserving interruption.
     *
     * @param process the child started by the test
     * @param seconds positive timeout
     * @return whether it exited before the timeout
     */
    private static boolean waitFor(@NotNull final Process process, final int seconds) {
        try {
            return process.waitFor(seconds, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for an LLVM process", exception);
        }
    }
}

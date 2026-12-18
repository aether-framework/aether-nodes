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

package de.splatgames.aether.nodes.preprocess.token;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Differentially compares well-formed integer conditions with the installed GCC preprocessor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("external-cpp")
class IntegerConditionGccDifferentialTest {

    /**
     * Number of deterministic expressions compared in one external process.
     */
    private static final int CASES = 400;

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("400 seeded signed, unsigned, radix, and shift conditions agree with gcc on PATH")
    void agreesWithGccOnPath() throws IOException, InterruptedException {
        final List<String> expressions = expressions();
        final String source = source(expressions);
        final Path directory = Files.createTempDirectory("aether-condition-gcc-");
        final Path file = directory.resolve("conditions.c");
        try {
            Files.writeString(file, source, StandardCharsets.UTF_8);
            final List<String> gcc = preprocess(file);
            final MiniCpp.Run token = MiniCpp.run(MiniCpp.directiveBuilder(), source, Map.of());
            final List<String> actual = outputSpellings(token.output());

            assertThat(MiniCpp.codes(token.diagnostics())).allSatisfy(
                    code -> assertThat(code).isEqualTo("AN0428"));
            assertThat(actual).containsExactlyElementsOf(gcc);
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(directory);
        }
    }

    /**
     * Generates deterministic expressions covering signed and unsigned arithmetic, all integer radices, negative
     * divisors, and implementation-defined shift counts without deriving the expected answer in Java.
     *
     * @return immutable expression list
     */
    @NotNull
    private static List<String> expressions() {
        final Random random = new Random(0x5A17_2026L);
        final ArrayList<String> result = new ArrayList<>(CASES);
        for (int index = 0; index < CASES; index++) {
            final int signed = random.nextInt(2_001) - 1_000;
            final String decimal = Integer.toString(random.nextInt(1_000) + 1);
            final String hexadecimal = "0x" + Integer.toUnsignedString(random.nextInt(1_024) + 1, 16);
            final String octal = "0" + Integer.toUnsignedString(random.nextInt(512) + 1, 8);
            final String negativeDivisor = "-" + (random.nextInt(31) + 1);
            final int shift = switch (random.nextInt(5)) {
                case 0 -> -64;
                case 1 -> -1;
                case 2 -> 64;
                case 3 -> 70;
                default -> 127;
            };
            final String expression = switch (index % 12) {
                case 0 -> "(" + signed + " + " + hexadecimal + ") < " + octal;
                case 1 -> "(" + signed + " - " + hexadecimal + "u) < " + decimal + "u";
                case 2 -> "(" + decimal + " / " + negativeDivisor + ") >= " + hexadecimal;
                case 3 -> "(" + decimal + " % " + negativeDivisor + ") != " + octal;
                case 4 -> "(3 << " + shift + ") == 0";
                case 5 -> "((" + hexadecimal + "u | " + hexadecimal + ") ^ " + octal + ") > "
                        + decimal + "u";
                case 6 -> "(" + signed + " < 0) && (" + hexadecimal + " > " + octal + ")";
                case 7 -> "(" + signed + " > 0) || (" + hexadecimal + "u == " + decimal + "u)";
                case 8 -> "(" + signed + " ? " + hexadecimal + "u : " + octal + ") >= " + hexadecimal;
                case 9 -> "!(" + hexadecimal + " == " + octal + ")";
                case 10 -> "(3 >> " + shift + ") > " + octal;
                default -> "-" + decimal + "u > " + hexadecimal + "u";
            };
            result.add(expression);
        }
        return List.copyOf(result);
    }

    /**
     * Builds one C preprocessing file with an observable marker per condition.
     *
     * @param expressions generated expressions
     * @return complete source text
     */
    @NotNull
    private static String source(@NotNull final List<String> expressions) {
        final StringBuilder result = new StringBuilder(expressions.size() * 80);
        for (int index = 0; index < expressions.size(); index++) {
            result.append("#if ").append(expressions.get(index)).append('\n')
                    .append('T').append(index).append('\n')
                    .append("#else\n")
                    .append('F').append(index).append('\n')
                    .append("#endif\n");
        }
        return result.toString();
    }

    /**
     * Runs one bounded GCC preprocessing process and returns its non-empty output lines.
     *
     * @param file source file
     * @return selected marker lines
     * @throws IOException if GCC starts but its output cannot be read
     * @throws InterruptedException if the test thread is interrupted
     */
    @NotNull
    private static List<String> preprocess(@NotNull final Path file)
            throws IOException, InterruptedException {
        final Process process;
        try {
            process = new ProcessBuilder("gcc", "-w", "-E", "-P", "-std=c2x", file.toString())
                    .redirectErrorStream(true)
                    .start();
        } catch (final IOException missing) {
            assumeTrue(false, "gcc is not available on PATH");
            throw missing;
        }
        final ByteArrayOutputStream output = new ByteArrayOutputStream();
        final AtomicReference<IOException> readFailure = new AtomicReference<>();
        final Thread reader = new Thread(() -> {
            try (InputStream stream = process.getInputStream()) {
                stream.transferTo(output);
            } catch (final IOException failure) {
                readFailure.set(failure);
            }
        }, "gcc-condition-output");
        reader.setDaemon(true);
        reader.start();
        final boolean exited = process.waitFor(60, TimeUnit.SECONDS);
        if (!exited) {
            process.destroyForcibly();
            assertThat(process.waitFor(60, TimeUnit.SECONDS)).isTrue();
        }
        reader.join(60_000);
        if (reader.isAlive()) {
            reader.interrupt();
            reader.join(500);
        }

        assertThat(exited).as("gcc terminated within 30 seconds").isTrue();
        assertThat(reader.isAlive()).as("gcc output reader terminated").isFalse();
        assertThat(readFailure.get()).isNull();
        assertThat(process.exitValue()).isZero();
        return output.toString(StandardCharsets.UTF_8).lines()
                .map(String::trim)
                .filter(line -> !line.isEmpty())
                .toList();
    }

    /**
     * Returns non-EOF token spellings from one preprocessor result.
     *
     * @param tokens expanded output
     * @return marker spellings
     */
    @NotNull
    private static List<String> outputSpellings(@NotNull final ExpandedTokens tokens) {
        final ArrayList<String> result = new ArrayList<>(tokens.size() - 1);
        for (int index = 0; index < tokens.size() - 1; index++) {
            result.add(tokens.text(index));
        }
        return List.copyOf(result);
    }
}

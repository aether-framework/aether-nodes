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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Differentially checks JavaScript spellings in one strict-mode Node.js process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class NodeLiteralDifferentialTest {

    /**
     * Strict-mode reserved words and global spellings that generated names must not shadow.
     */
    @NotNull
    private static final List<String> MARKED_NAMES = List.of(
            "await", "break", "case", "catch", "class", "const", "continue", "debugger", "default", "delete",
            "do", "else", "enum", "export", "extends", "false", "finally", "for", "function", "if", "import",
            "in", "instanceof", "new", "null", "return", "super", "switch", "this", "throw", "true", "try",
            "typeof", "var", "void", "while", "with", "yield", "let", "static", "implements", "interface",
            "package", "private", "protected", "public", "arguments", "eval", "undefined", "NaN", "Infinity");

    @Test
    @DisplayName("JavaScript literals execute exactly when the Node.js toolchain is available")
    void generatedLiteralsMatchNode() throws IOException {
        assumeTrue(nodeAvailable(), "node --version did not succeed within 10 seconds");

        final SplittableRandom random = new SplittableRandom(0xE3);
        final StringBuilder script = new StringBuilder(1_000_000);
        script.append("\"use strict\";\n")
                .append("const buffer = new ArrayBuffer(8);\n")
                .append("const view = new DataView(buffer);\n")
                .append("function bits(v) { view.setFloat64(0, v, false); return view.getBigUint64(0, false); }\n");
        appendAllCodeUnits(script);
        appendRandomStrings(script, random);
        appendNumbers(script, random);
        appendBigInts(script, random);
        appendIdentifiers(script, random);
        script.append("process.stdout.write('ok');\n");

        final Path errors = Path.of("target", "node-literal-errors.txt");
        Files.deleteIfExists(errors);
        final Process process = new ProcessBuilder("node")
                .redirectError(errors.toFile())
                .start();
        process.getOutputStream().write(script.toString().getBytes(StandardCharsets.UTF_8));
        process.getOutputStream().close();
        final boolean finished = waitFor(process, 20);
        if (!finished) {
            process.destroyForcibly();
            throw new AssertionError("node did not finish the generated literal oracle within 20 seconds");
        }
        final String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        final String error = Files.readString(errors, StandardCharsets.UTF_8);
        assertThat(process.exitValue()).as(error).isZero();
        assertThat(output).isEqualTo("ok");
        Files.deleteIfExists(errors);
    }

    /**
     * Adds all 65,536 UTF-16 units in bounded chunks under both escaping modes.
     *
     * @param script the strict-mode oracle
     */
    private static void appendAllCodeUnits(@NotNull final StringBuilder script) {
        int chunkNumber = 0;
        for (int start = 0; start <= Character.MAX_VALUE; start += 4_096) {
            final StringBuilder value = new StringBuilder(4_096);
            final int end = Math.min(start + 4_096, Character.MAX_VALUE + 1);
            for (int codeUnit = start; codeUnit < end; codeUnit++) {
                value.append((char) codeUnit);
            }
            for (final boolean asciiOnly : new boolean[] {false, true}) {
                final String variable = "s" + chunkNumber++;
                script.append("const ").append(variable).append('=')
                        .append(JsLiterals.string(value.toString(), asciiOnly))
                        .append(";if(").append(variable).append(".length!==").append(value.length())
                        .append(")throw new Error('string length');")
                        .append("for(let i=0;i<").append(variable).append(".length;i++){if(")
                        .append(variable).append(".charCodeAt(i)!==i+").append(start)
                        .append(")throw new Error('string unit');}\n");
            }
        }
    }

    /**
     * Adds seeded arbitrary UTF-16 strings and literal expected code-unit lists.
     *
     * @param script the strict-mode oracle
     * @param random the deterministic source
     */
    private static void appendRandomStrings(@NotNull final StringBuilder script,
                                            @NotNull final SplittableRandom random) {
        for (int sample = 0; sample < 2_000; sample++) {
            final int length = random.nextInt(25);
            final StringBuilder value = new StringBuilder(length);
            final StringBuilder expected = new StringBuilder();
            for (int index = 0; index < length; index++) {
                final char codeUnit = switch (random.nextInt(7)) {
                    case 0 -> (char) random.nextInt(0x20, 0x7F);
                    case 1 -> (char) random.nextInt(0x20);
                    case 2 -> '\\';
                    case 3 -> 'u';
                    case 4 -> (char) random.nextInt(0xD800, 0xDC00);
                    case 5 -> (char) random.nextInt(0xDC00, 0xE000);
                    default -> (char) random.nextInt(Character.MAX_VALUE + 1);
                };
                value.append(codeUnit);
                if (index > 0) {
                    expected.append(',');
                }
                expected.append((int) codeUnit);
            }
            for (final boolean asciiOnly : new boolean[] {false, true}) {
                final String literal = JsLiterals.string(value.toString(), asciiOnly);
                script.append("if(Array.from({length:").append(literal).append(".length},(_,i)=>")
                        .append(literal).append(".charCodeAt(i)).join(',')!==")
                        .append(JsLiterals.string(expected.toString()))
                        .append(")throw new Error('random string ").append(sample).append("');\n");
            }
        }
    }

    /**
     * Adds exact raw-bit assertions for selected and seeded binary64 patterns.
     *
     * @param script the strict-mode oracle
     * @param random the deterministic source
     */
    private static void appendNumbers(@NotNull final StringBuilder script, @NotNull final SplittableRandom random) {
        final List<Long> bits = new ArrayList<>();
        bits.add(0L);
        bits.add(Long.MIN_VALUE);
        bits.add(0x7FF0000000000000L);
        bits.add(0xFFF0000000000000L);
        bits.add(0x7FF8000000000000L);
        for (int sample = bits.size(); sample < 3_000; sample++) {
            bits.add(random.nextLong());
        }
        for (int index = 0; index < bits.size(); index++) {
            final long raw = bits.get(index);
            final double value = Double.longBitsToDouble(raw);
            final long expected = Double.isNaN(value) ? 0x7FF8000000000000L : raw;
            script.append("if(bits(").append(JsLiterals.number(value)).append(")!==0x")
                    .append(Long.toUnsignedString(expected, 16)).append("n)throw new Error('number ")
                    .append(index).append("');\n");
        }
    }

    /**
     * Adds signed 64-bit BigInt assertions.
     *
     * @param script the strict-mode oracle
     * @param random the deterministic source
     */
    private static void appendBigInts(@NotNull final StringBuilder script, @NotNull final SplittableRandom random) {
        for (int sample = 0; sample < 1_000; sample++) {
            final long value = switch (sample) {
                case 0 -> Long.MIN_VALUE;
                case 1 -> Long.MAX_VALUE;
                default -> random.nextLong();
            };
            script.append("if(").append(JsLiterals.bigInt(value)).append("!==BigInt('")
                    .append(value).append("'))throw new Error('bigint ").append(sample).append("');\n");
        }
    }

    /**
     * Adds every marked name and 2,000 escaped random names as strict-mode local bindings.
     *
     * @param script the strict-mode oracle
     * @param random the deterministic source
     */
    private static void appendIdentifiers(@NotNull final StringBuilder script,
                                          @NotNull final SplittableRandom random) {
        final List<String> names = new ArrayList<>(MARKED_NAMES);
        final String alphabet = "$ 2deleteletNaNundefinedπ\u0000‍\uD800";
        for (int sample = 0; sample < 2_000; sample++) {
            final StringBuilder name = new StringBuilder();
            final int length = random.nextInt(12);
            for (int index = 0; index < length; index++) {
                name.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            names.add(name.append('#').append(sample).toString());
        }

        script.append("function identifiers(){let total=0;");
        for (int index = 0; index < names.size(); index++) {
            final String identifier = JsLiterals.identifier(names.get(index));
            script.append("let ").append(identifier).append('=').append(index).append(';')
                    .append("total+=").append(identifier).append(';');
        }
        final int expected = names.size() * (names.size() - 1) / 2;
        script.append("return total;}if(identifiers()!==").append(expected)
                .append(")throw new Error('identifiers');\n");
    }

    /**
     * Checks whether Node.js can be launched and answers promptly.
     *
     * @return whether {@code node --version} exits successfully within ten seconds
     */
    private static boolean nodeAvailable() {
        try {
            final Process process = new ProcessBuilder("node", "--version").start();
            final boolean finished = waitFor(process, 10);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (final IOException exception) {
            return false;
        }
    }

    /**
     * Waits for a process while preserving interruption as an assertion failure.
     *
     * @param process the exact child process started by the test
     * @param seconds the positive timeout
     * @return whether the process exited before the timeout
     */
    private static boolean waitFor(@NotNull final Process process, final int seconds) {
        try {
            return process.waitFor(seconds, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for a toolchain process", exception);
        }
    }
}

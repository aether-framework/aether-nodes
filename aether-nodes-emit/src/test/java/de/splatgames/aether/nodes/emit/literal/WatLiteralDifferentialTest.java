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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.SplittableRandom;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Differentially checks WebAssembly text spellings with {@code wat2wasm} and Node.js execution.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class WatLiteralDifferentialTest {

    /**
     * Number of raw patterns checked for each WebAssembly floating type.
     */
    private static final int FLOAT_SAMPLES = 3_000;

    @Test
    @DisplayName("WAT strings and floats assemble and execute exactly when wat2wasm and Node.js are available")
    void generatedLiteralsMatchToolchains() throws IOException {
        assumeTrue(toolAvailable("wat2wasm"), "wat2wasm --version did not succeed within 10 seconds");
        assumeTrue(toolAvailable("node"), "node --version did not succeed within 10 seconds");

        final SplittableRandom random = new SplittableRandom(0xE3);
        final ByteArrayOutputStream dataBytes = new ByteArrayOutputStream();
        final StringBuilder dataSegments = new StringBuilder(200_000);
        appendDataSegments(dataSegments, dataBytes, random);
        final int[] f32Bits = randomInts(random);
        final long[] f64Bits = randomLongs(random);
        final StringBuilder functions = new StringBuilder(700_000);
        appendFloatingFunctions(functions, f32Bits, f64Bits);
        appendPlainIdentifiers(functions);
        final int pages = Math.max(1, (dataBytes.size() + 65_535) / 65_536);
        final String wat = "(module\n(memory (export \"memory\") " + pages + ")\n"
                + dataSegments + functions + ")\n";

        final Path wasm = Path.of("target", "wat-literal-module.wasm");
        final Path output = Path.of("target", "wat-literal-output.bin");
        final Path assemblerErrors = Path.of("target", "wat-literal-assembler-errors.txt");
        final Path nodeErrors = Path.of("target", "wat-literal-node-errors.txt");
        Files.createDirectories(wasm.getParent());
        Files.deleteIfExists(wasm);
        Files.deleteIfExists(output);
        Files.deleteIfExists(assemblerErrors);
        Files.deleteIfExists(nodeErrors);
        final Process assembler = new ProcessBuilder("wat2wasm", "-", "-o", wasm.toString())
                .redirectError(assemblerErrors.toFile())
                .start();
        assembler.getOutputStream().write(wat.getBytes(StandardCharsets.UTF_8));
        assembler.getOutputStream().close();
        final boolean assembled = waitFor(assembler, 30);
        if (!assembled) {
            assembler.destroyForcibly();
            throw new AssertionError("wat2wasm did not finish the generated module within 30 seconds");
        }
        final String assemblerError = Files.readString(assemblerErrors, StandardCharsets.UTF_8);
        assertThat(assembler.exitValue()).as(assemblerError).isZero();

        final String nodeScript = nodeScript(wasm, dataBytes.size());
        final Process node = new ProcessBuilder("node", "-e", nodeScript)
                .redirectOutput(output.toFile())
                .redirectError(nodeErrors.toFile())
                .start();
        final boolean executed = waitFor(node, 30);
        if (!executed) {
            node.destroyForcibly();
            throw new AssertionError("node did not finish the generated WebAssembly oracle within 30 seconds");
        }
        final String nodeError = Files.readString(nodeErrors, StandardCharsets.UTF_8);
        assertThat(node.exitValue()).as(nodeError).isZero();

        final ByteArrayOutputStream expected = new ByteArrayOutputStream();
        expected.writeBytes(dataBytes.toByteArray());
        for (int index = 0; index < FLOAT_SAMPLES; index++) {
            appendLittleEndian(expected, f32Bits[index] & 0xFFFFFFFFL, Integer.BYTES);
            appendLittleEndian(expected, f64Bits[index], Long.BYTES);
        }
        assertThat(Files.readAllBytes(output)).containsExactly(expected.toByteArray());
        Files.deleteIfExists(wasm);
        Files.deleteIfExists(output);
        Files.deleteIfExists(assemblerErrors);
        Files.deleteIfExists(nodeErrors);
    }

    /**
     * Adds raw-byte and valid UTF-8 data segments with consecutive offsets.
     *
     * @param wat destination for data declarations
     * @param expected concatenated expected memory prefix
     * @param random deterministic source
     */
    private static void appendDataSegments(@NotNull final StringBuilder wat,
                                           @NotNull final ByteArrayOutputStream expected,
                                           @NotNull final SplittableRandom random) {
        final byte[] allBytes = new byte[256];
        for (int index = 0; index < allBytes.length; index++) {
            allBytes[index] = (byte) index;
        }
        appendData(wat, expected, WatLiterals.string(allBytes), allBytes);
        for (int sample = 0; sample < 200; sample++) {
            final byte[] bytes = new byte[random.nextInt(65)];
            random.nextBytes(bytes);
            appendData(wat, expected, WatLiterals.string(bytes), bytes);
        }
        for (int sample = 0; sample < 200; sample++) {
            final String value = randomScalarString(random, random.nextInt(40));
            final byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
            appendData(wat, expected, WatLiterals.string(value), bytes);
        }
    }

    /**
     * Adds one data declaration at the next expected-memory offset.
     *
     * @param wat destination for the declaration
     * @param expected memory bytes already accumulated
     * @param literal generated text string including quotation marks
     * @param bytes exact payload
     */
    private static void appendData(@NotNull final StringBuilder wat,
                                   @NotNull final ByteArrayOutputStream expected,
                                   @NotNull final String literal,
                                   @NotNull final byte @NotNull [] bytes) {
        wat.append("(data (i32.const ").append(expected.size()).append(") ").append(literal).append(")\n");
        expected.writeBytes(bytes);
    }

    /**
     * Adds exported reinterpretation functions for all raw floating patterns.
     *
     * @param wat destination for function declarations
     * @param f32Bits binary32 patterns
     * @param f64Bits binary64 patterns
     */
    private static void appendFloatingFunctions(@NotNull final StringBuilder wat,
                                                @NotNull final int @NotNull [] f32Bits,
                                                @NotNull final long @NotNull [] f64Bits) {
        for (int index = 0; index < FLOAT_SAMPLES; index++) {
            wat.append("(func (export \"f32_").append(index)
                    .append("\") (result i32) (i32.reinterpret_f32 (f32.const ")
                    .append(WatLiterals.f32(f32Bits[index])).append(")))\n")
                    .append("(func (export \"f64_").append(index)
                    .append("\") (result i64) (i64.reinterpret_f64 (f64.const ")
                    .append(WatLiterals.f64(f64Bits[index])).append(")))\n");
        }
    }

    /**
     * Adds plain identifiers accepted by the locally available pre-3.0 WAT parser.
     *
     * @param wat destination for declarations
     */
    private static void appendPlainIdentifiers(@NotNull final StringBuilder wat) {
        final String alphabet = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
                + "!#$%&'*+-./:<=>?@\\^_`|~";
        for (int index = 0; index < alphabet.length(); index++) {
            wat.append("(func ").append(WatLiterals.identifier("id" + alphabet.charAt(index) + "verified"))
                    .append(")\n");
        }
        final SplittableRandom random = new SplittableRandom(0xE3A11);
        for (int sample = 0; sample < 500; sample++) {
            final StringBuilder name = new StringBuilder("id");
            for (int index = 0; index < 12; index++) {
                name.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            name.append(sample);
            wat.append("(func ").append(WatLiterals.identifier(name.toString())).append(")\n");
        }
    }

    /**
     * Creates the Node.js program that writes memory and reinterpreted export results as little-endian bytes.
     *
     * @param wasm compiled module path
     * @param dataLength number of initialized bytes to emit
     * @return the complete JavaScript program
     */
    @NotNull
    private static String nodeScript(@NotNull final Path wasm, final int dataLength) {
        return "const fs=require('fs');"
                + "WebAssembly.instantiate(fs.readFileSync('" + wasm + "')).then(r=>{"
                + "const e=r.instance.exports;const out=Buffer.alloc(" + (dataLength + FLOAT_SAMPLES * 12) + ");"
                + "Buffer.from(e.memory.buffer,0," + dataLength + ").copy(out,0);"
                + "let p=" + dataLength + ";for(let i=0;i<" + FLOAT_SAMPLES + ";i++){"
                + "out.writeUInt32LE(e['f32_'+i]()>>>0,p);p+=4;"
                + "out.writeBigUInt64LE(BigInt.asUintN(64,e['f64_'+i]()),p);p+=8;}"
                + "process.stdout.write(out);}).catch(e=>{console.error(e);process.exitCode=1;});";
    }

    /**
     * Creates deterministic binary32 patterns including signed zero, infinities and NaN payloads.
     *
     * @param random deterministic source
     * @return exactly {@link #FLOAT_SAMPLES} raw patterns
     */
    private static int @NotNull [] randomInts(@NotNull final SplittableRandom random) {
        final int[] values = new int[FLOAT_SAMPLES];
        values[0] = 0;
        values[1] = Integer.MIN_VALUE;
        values[2] = 0x7F800000;
        values[3] = 0xFF800000;
        values[4] = 0x7FC00000;
        values[5] = 0x7FC00001;
        values[6] = 0x7F800001;
        for (int index = 7; index < values.length; index++) {
            values[index] = random.nextInt();
        }
        return values;
    }

    /**
     * Creates deterministic binary64 patterns including signed zero, infinities, NaN payloads and subnormal values.
     *
     * @param random deterministic source
     * @return exactly {@link #FLOAT_SAMPLES} raw patterns
     */
    private static long @NotNull [] randomLongs(@NotNull final SplittableRandom random) {
        final long[] values = new long[FLOAT_SAMPLES];
        values[0] = 0;
        values[1] = Long.MIN_VALUE;
        values[2] = 0x7FF0000000000000L;
        values[3] = 0xFFF0000000000000L;
        values[4] = 0x7FF8000000000000L;
        values[5] = 0x7FF8000000000001L;
        values[6] = 0x7FF0000000000001L;
        for (int index = 7; index < values.length; index++) {
            final long randomBits = random.nextLong();
            if ((index - 7) % 3 == 0) {
                long mantissa = randomBits & 0xFFFFFFFFFFFFFL;
                if (mantissa == 0) {
                    mantissa = 1;
                }
                values[index] = (randomBits & Long.MIN_VALUE) | mantissa;
            } else {
                values[index] = randomBits;
            }
        }
        return values;
    }

    /**
     * Creates one well-formed deterministic Unicode string.
     *
     * @param random deterministic source
     * @param length scalar-value count
     * @return the generated value
     */
    @NotNull
    private static String randomScalarString(@NotNull final SplittableRandom random, final int length) {
        final StringBuilder value = new StringBuilder(length * 2);
        for (int index = 0; index < length; index++) {
            int codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            while (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE) {
                codePoint = random.nextInt(Character.MAX_CODE_POINT + 1);
            }
            value.appendCodePoint(codePoint);
        }
        return value.toString();
    }

    /**
     * Appends low-order bytes in WebAssembly's little-endian memory order.
     *
     * @param out expected output
     * @param bits raw pattern
     * @param bytes number of bytes
     */
    private static void appendLittleEndian(@NotNull final ByteArrayOutputStream out, final long bits, final int bytes) {
        for (int index = 0; index < bytes; index++) {
            out.write((int) (bits >>> (index * 8)) & 0xFF);
        }
    }

    /**
     * Checks one external tool version command.
     *
     * @param command executable name
     * @return whether it exits successfully within ten seconds
     */
    private static boolean toolAvailable(@NotNull final String command) {
        try {
            final Process process = new ProcessBuilder(command, "--version").start();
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
     * Waits for one exact child process while preserving interruption.
     *
     * @param process child process
     * @param seconds positive timeout
     * @return whether it exited before the timeout
     */
    private static boolean waitFor(@NotNull final Process process, final int seconds) {
        try {
            return process.waitFor(seconds, TimeUnit.SECONDS);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for a WebAssembly toolchain process", exception);
        }
    }
}

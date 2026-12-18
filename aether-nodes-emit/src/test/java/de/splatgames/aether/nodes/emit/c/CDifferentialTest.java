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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Differentially executes table-driven generated C under gcc and clang optimization and UB-sanitizer modes.
 *
 * <p>One generated source program per compiler contains static operand tables and loops rather than one statement per
 * random case. Checked-operation traps use {@code longjmp}; no test intentionally invokes {@code abort()} or a
 * sanitizer signal, because those paths create host-handled core dumps. Every compiler and program process is
 * redirected, bounded and forcibly destroyed on timeout by {@link CToolchain}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("toolchain")
class CDifferentialTest {

    /**
     * Number of arithmetic operand triples exercised for every exact-width integer type.
     */
    private static final int ARITHMETIC_CASES = 400;

    /**
     * Number of non-trapping cases exercised for each checked operation and exact-width integer type.
     */
    private static final int CHECKED_CASES_PER_OPERATION = 60;

    /**
     * Number of random raw floating patterns exercised per precision.
     */
    private static final int FLOATING_CASES = 1_000;

    /**
     * Number of strict UTF-8 strings compiled in the table-driven byte suite.
     */
    private static final int STRING_CASES = 200;

    /**
     * Number of distinct mangled names compiled as declarations.
     */
    private static final int NAME_CASES = 500;

    /**
     * Odd multiplier that accumulates each table result in defined unsigned arithmetic.
     */
    private static final long HASH_MULTIPLIER = 0x9E37_79B9_7F4A_7C15L;

    /**
     * Switch value for checked addition.
     */
    private static final int CHECKED_ADD = 0;

    /**
     * Switch value for checked subtraction.
     */
    private static final int CHECKED_SUBTRACT = 1;

    /**
     * Switch value for checked multiplication.
     */
    private static final int CHECKED_MULTIPLY = 2;

    /**
     * Switch value for checked division.
     */
    private static final int CHECKED_DIVIDE = 3;

    /**
     * Switch value for ordinary division.
     */
    private static final int DIVIDE = 4;

    /**
     * Switch value for remainder.
     */
    private static final int REMAINDER = 5;

    /**
     * Frozen C11 and C23 keyword corpus included in mangled declarations.
     */
    @NotNull
    private static final List<String> KEYWORDS = List.of(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else", "enum",
            "extern", "float", "for", "goto", "if", "inline", "int", "long", "register", "restrict", "return",
            "short", "signed", "sizeof", "static", "struct", "switch", "typedef", "union", "unsigned", "void",
            "volatile", "while", "alignas", "alignof", "bool", "constexpr", "false", "nullptr", "static_assert",
            "thread_local", "true", "typeof", "typeof_unqual", "asm");

    @Test
    @DisplayName("generated C agrees with Java in C11, GNU17 and C2x when gcc is available on a non-Windows host")
    void agreesWithGcc(@NotNull @TempDir final Path tempDirectory) throws IOException {
        assumeNonWindows();
        final String compiler = CToolchain.findCompiler("gcc");
        Assumptions.assumeTrue(compiler != null, "gcc did not answer --version within 10 seconds");
        final GeneratedProgram program = generateProgram();
        final Path source = tempDirectory.resolve("differential-gcc.c");
        Files.writeString(source, program.source(), StandardCharsets.UTF_8);

        compileAndRun(compiler, source, program.expected(), tempDirectory, "gcc-c11",
                List.of("-std=c11", "-O0", "-Wall", "-Wextra", "-pedantic", "-Werror"));
        compileAndRun(compiler, source, program.expected(), tempDirectory, "gcc-gnu17",
                List.of("-std=gnu17", "-O2", "-Wall", "-Wextra", "-Werror"));
        compileAndRun(compiler, source, program.expected(), tempDirectory, "gcc-c2x-ubsan",
                List.of("-std=c2x", "-O2", "-fsanitize=undefined", "-fsanitize-undefined-trap-on-error"));
        verifiesLineDirectiveRoundTrip(compiler, tempDirectory);
    }

    @Test
    @DisplayName("generated C agrees with Java under trap-mode UBSan when clang is available on a non-Windows host")
    void agreesWithClang(@NotNull @TempDir final Path tempDirectory) throws IOException {
        assumeNonWindows();
        final String compiler = CToolchain.findCompiler("clang", "clang-21", "clang-17");
        Assumptions.assumeTrue(compiler != null, "clang did not answer --version within 10 seconds");
        final GeneratedProgram program = generateProgram();
        final Path source = tempDirectory.resolve("differential-clang.c");
        Files.writeString(source, program.source(), StandardCharsets.UTF_8);

        compileAndRun(compiler, source, program.expected(), tempDirectory, "clang-c2x-ubsan",
                List.of("-std=c2x", "-O2", "-Wall", "-Wextra", "-pedantic", "-Werror",
                        "-fsanitize=undefined", "-fsanitize-trap=undefined"));
    }

    /**
     * Skips the external-program test on Windows, where stdout text mode can translate bytes.
     */
    private static void assumeNonWindows() {
        final String operatingSystem = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        Assumptions.assumeFalse(operatingSystem.contains("win"), "generated C program uses POSIX binary stdout");
    }

    /**
     * Compiles the shared source once for one flag profile, runs it once and compares exact output.
     *
     * @param compiler the responsive compiler command
     * @param source the generated C source
     * @param expected the exact expected program stdout
     * @param directory the temporary working directory
     * @param stem the distinct compiler-profile stem
     * @param flags compiler flags preceding source and output arguments
     * @throws IOException if a process cannot start or redirected output cannot be read
     */
    private static void compileAndRun(@NotNull final String compiler, @NotNull final Path source,
                                      @NotNull final String expected, @NotNull final Path directory,
                                      @NotNull final String stem, @NotNull final List<String> flags)
            throws IOException {
        final Path binary = directory.resolve(stem);
        final List<String> command = new ArrayList<>();
        command.add(compiler);
        command.addAll(flags);
        command.add(source.toString());
        command.add("-o");
        command.add(binary.toString());
        final CToolchain.Result compilation = CToolchain.run(command, directory, stem + "-compile");
        assertThat(compilation.exitCode()).as(compilation.stderr()).isZero();

        final CToolchain.Result execution = CToolchain.run(List.of(binary.toString()), directory, stem + "-run");
        assertThat(execution.exitCode()).as(execution.stderr()).isZero();
        assertThat(execution.stdout()).isEqualTo(expected);
    }

    /**
     * Verifies that escaped UTF-8 presumed names survive gcc's diagnostic location mapping.
     *
     * @param compiler the responsive gcc command
     * @param directory the temporary working directory
     * @throws IOException if the compiler cannot start or redirected output cannot be read
     */
    private static void verifiesLineDirectiveRoundTrip(@NotNull final String compiler,
                                                       @NotNull final Path directory) throws IOException {
        final String presumedName = "we\"ird\\name??/é.lang";
        final String sourceText = CPrelude.standard().text()
                + CLineDirectives.directive(7, presumedName) + "\n"
                + "int f(void) { return an_undefined_name; }\n";
        final Path source = directory.resolve("line-directive.c");
        Files.writeString(source, sourceText, StandardCharsets.UTF_8);
        final CToolchain.Result result = CToolchain.run(
                List.of(compiler, "-std=c11", "-fsyntax-only", source.toString()),
                directory,
                "line-directive");

        assertThat(result.exitCode()).isNotZero();
        assertThat(result.stderr()).contains(presumedName + ":7:");
    }

    /**
     * Generates one table-driven C source and its literal expected output.
     *
     * @return the immutable source/expectation pair
     */
    @NotNull
    private static GeneratedProgram generateProgram() {
        final StringBuilder source = new StringBuilder(300_000);
        final StringBuilder expected = new StringBuilder(700_000);
        source.append(CPrelude.standard().withTrapFunction("test_trap").text())
                .append("#include <setjmp.h>\n")
                .append("#include <stdio.h>\n")
                .append("static jmp_buf test_env;\n")
                .append("static volatile int test_return;\n")
                .append("static volatile int test_traps;\n")
                .append("void test_trap(void) { if (test_return) { test_traps++; return; } ")
                .append("longjmp(test_env, 1); }\n")
                .append("static void print_u64(uint64_t value) { ")
                .append("printf(\"%016llx\\n\", (unsigned long long)value); }\n")
                .append("static void print_bytes(const unsigned char *value, size_t length) { ")
                .append("for (size_t i = 0; i < length; i++) { printf(\"%02x\", (unsigned)value[i]); } ")
                .append("putchar('\\n'); }\n")
                .append("static void print_f32(float value) { uint32_t bits; ")
                .append("memcpy(&bits, &value, sizeof bits); print_u64((uint64_t)bits); }\n")
                .append("static void print_f64(double value) { uint64_t bits; ")
                .append("memcpy(&bits, &value, sizeof bits); print_u64(bits); }\n");

        final SplittableRandom random = new SplittableRandom(0xC0FFEE4L);
        for (final CIntType type : CIntType.values()) {
            appendArithmeticSuite(source, expected, type, random.split());
            appendCheckedSuite(source, expected, type, random.split());
            appendTrapSuite(source, expected, type);
        }
        appendByteSuite(source, expected, random.split());
        appendFloatingSuite(source, expected, random.split());
        appendNameSuite(source, expected, random.split());
        appendMain(source, expected);
        return new GeneratedProgram(source.toString(), expected.toString());
    }

    /**
     * Appends operand tables, one loop function and literal expectations for one integer type.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     * @param type the exact-width integer type
     * @param random the deterministic per-type random source
     */
    private static void appendArithmeticSuite(@NotNull final StringBuilder source,
                                              @NotNull final StringBuilder expected,
                                              @NotNull final CIntType type,
                                              @NotNull final SplittableRandom random) {
        final long[] left = new long[ARITHMETIC_CASES];
        final long[] right = new long[ARITHMETIC_CASES];
        final long[] counts = new long[ARITHMETIC_CASES];
        final long[] hashes = new long[10];
        for (int index = 0; index < ARITHMETIC_CASES; index++) {
            left[index] = caseValue(type, index, random);
            right[index] = divisorValue(type, index, random);
            counts[index] = countValue(type, index, random);
            updateArithmeticHashes(hashes, type, left[index], right[index], counts[index]);
        }
        for (final long hash : hashes) {
            appendHexLine(expected, hash);
        }
        final String suffix = type.suffix();
        appendIntegerArray(source, type, "left_" + suffix, left);
        appendIntegerArray(source, type, "right_" + suffix, right);
        appendCountArray(source, "count_" + suffix, counts);
        final CAtom leftAtom = CAtom.variable("a");
        final CAtom rightAtom = CAtom.variable("b");
        final CAtom countAtom = CAtom.variable("c");
        source.append("static void run_").append(suffix).append("(void) {\n");
        for (int index = 0; index < 10; index++) {
            source.append("    uint64_t result_").append(index).append(" = 0;\n");
        }
        source.append("    for (size_t i = 0; i < ").append(ARITHMETIC_CASES).append("; i++) {\n")
                .append("        ").append(type.spelling()).append(" a = left_").append(suffix).append("[i];\n")
                .append("        ").append(type.spelling()).append(" b = right_").append(suffix).append("[i];\n")
                .append("        int64_t c = count_").append(suffix).append("[i];\n");
        appendHashedExpression(source, type, 0, CArithmetic.wrappingAdd(type, leftAtom, rightAtom));
        appendHashedExpression(source, type, 1, CArithmetic.wrappingSubtract(type, leftAtom, rightAtom));
        appendHashedExpression(source, type, 2, CArithmetic.wrappingMultiply(type, leftAtom, rightAtom));
        appendHashedExpression(source, type, 3, CArithmetic.wrappingNegate(type, leftAtom));
        appendHashedExpression(source, type, 4, CArithmetic.shiftLeft(type, leftAtom, countAtom));
        appendHashedExpression(source, type, 5, CArithmetic.shiftRightLogical(type, leftAtom, countAtom));
        appendHashedExpression(source, type, 6, CArithmetic.shiftRightArithmetic(type, leftAtom, countAtom));
        appendHashedExpression(source, type, 7, CArithmetic.divide(type, leftAtom, rightAtom));
        appendHashedExpression(source, type, 8, CArithmetic.remainder(type, leftAtom, rightAtom));
        appendHashedExpression(source, type, 9,
                CArithmetic.wrappingAdd(type, leftAtom, CAtom.literal(type, 1)));
        source.append("    }\n");
        for (int index = 0; index < 10; index++) {
            source.append("    print_u64(result_").append(index).append(");\n");
        }
        source.append("}\n");
    }

    /**
     * Appends a fixed-width static integer array with values spelled by the production literal helper.
     *
     * @param source the generated C source
     * @param type the element type
     * @param name the valid array identifier
     * @param values the exact element values
     */
    private static void appendIntegerArray(@NotNull final StringBuilder source, @NotNull final CIntType type,
                                           @NotNull final String name, @NotNull final long @NotNull [] values) {
        source.append("static const ").append(type.spelling()).append(' ').append(name)
                .append('[').append(values.length).append("] = {");
        for (final long value : values) {
            source.append(CLiterals.integer(type, value)).append(',');
        }
        source.append("};\n");
    }

    /**
     * Appends a signed 64-bit shift-count array.
     *
     * @param source the generated C source
     * @param name the valid array identifier
     * @param values the exact count values
     */
    private static void appendCountArray(@NotNull final StringBuilder source, @NotNull final String name,
                                         @NotNull final long @NotNull [] values) {
        source.append("static const int64_t ").append(name).append('[').append(values.length).append("] = {");
        for (final long value : values) {
            source.append(CLiterals.integer(CIntType.INT64, value)).append(',');
        }
        source.append("};\n");
    }

    /**
     * Accumulates one loop-body expression in defined unsigned arithmetic.
     *
     * @param source the generated C source
     * @param type the result type
     * @param index the distinct result accumulator index
     * @param expression the generated arithmetic expression
     */
    private static void appendHashedExpression(@NotNull final StringBuilder source, @NotNull final CIntType type,
                                               final int index, @NotNull final String expression) {
        source.append("        result_").append(index).append(" = result_").append(index)
                .append(" * UINT64_C(").append(Long.toUnsignedString(HASH_MULTIPLIER)).append(") + (uint64_t)(")
                .append(type.unsignedCounterpart().spelling()).append(")(").append(expression).append(");\n");
    }

    /**
     * Accumulates the ten Java-oracle result patterns corresponding to one arithmetic table row.
     *
     * @param hashes the per-operation unsigned accumulators
     * @param type the exact-width operation type
     * @param left the left operand in type representation
     * @param right the non-zero right operand in type representation
     * @param count the arbitrary signed 64-bit shift count
     */
    private static void updateArithmeticHashes(@NotNull final long @NotNull [] hashes, @NotNull final CIntType type,
                                               final long left, final long right, final long count) {
        final long mask = mask(type);
        final long leftPattern = left & mask;
        final long rightPattern = right & mask;
        final int shift = (int) (count & (type.bits() - 1L));
        hashes[0] = updateHash(hashes[0], leftPattern + rightPattern & mask);
        hashes[1] = updateHash(hashes[1], leftPattern - rightPattern & mask);
        hashes[2] = updateHash(hashes[2], leftPattern * rightPattern & mask);
        hashes[3] = updateHash(hashes[3], -leftPattern & mask);
        hashes[4] = updateHash(hashes[4], leftPattern << shift & mask);
        hashes[5] = updateHash(hashes[5], leftPattern >>> shift & mask);
        hashes[6] = updateHash(hashes[6], signedValue(type, leftPattern) >> shift & mask);
        hashes[7] = updateHash(hashes[7], divide(type, leftPattern, rightPattern) & mask);
        hashes[8] = updateHash(hashes[8], remainder(type, leftPattern, rightPattern) & mask);
        hashes[9] = updateHash(hashes[9], leftPattern + 1 & mask);
    }

    /**
     * Updates one unsigned result accumulator using Java's two's-complement long arithmetic.
     *
     * @param hash the previous unsigned accumulator pattern
     * @param value the next result pattern
     * @return the updated unsigned accumulator pattern
     */
    private static long updateHash(final long hash, final long value) {
        return hash * HASH_MULTIPLIER + value;
    }

    /**
     * Appends non-trapping edge and random results for every checked operation.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     * @param type the exact-width operation type
     * @param random the deterministic per-type random source
     */
    private static void appendCheckedSuite(@NotNull final StringBuilder source,
                                           @NotNull final StringBuilder expected,
                                           @NotNull final CIntType type,
                                           @NotNull final SplittableRandom random) {
        final List<CheckedCase> cases = checkedCases(type, random);
        final long[] left = new long[cases.size()];
        final long[] right = new long[cases.size()];
        final int[] operations = new int[cases.size()];
        for (int index = 0; index < cases.size(); index++) {
            final CheckedCase checkedCase = cases.get(index);
            left[index] = checkedCase.left();
            right[index] = checkedCase.right();
            operations[index] = checkedCase.operation();
            final BigInteger result = checkedResult(type, checkedCase.left(), checkedCase.right(),
                    checkedCase.operation());
            if (result == null) {
                throw new AssertionError("non-trapping checked case unexpectedly overflows");
            }
            appendHexLine(expected, result.longValue() & mask(type));
        }
        final String suffix = type.suffix();
        appendIntegerArray(source, type, "checked_left_" + suffix, left);
        appendIntegerArray(source, type, "checked_right_" + suffix, right);
        source.append("static const int checked_operation_").append(suffix).append('[').append(cases.size())
                .append("] = {");
        for (final int operation : operations) {
            source.append(operation).append(',');
        }
        source.append("};\n");
        final CAtom leftAtom = CAtom.variable("a");
        final CAtom rightAtom = CAtom.variable("b");
        source.append("static void checked_").append(suffix).append("(void) {\n")
                .append("    for (size_t index = 0; index < ").append(cases.size()).append("; index++) {\n")
                .append("        ").append(type.spelling()).append(" a = checked_left_")
                .append(suffix).append("[index];\n")
                .append("        ").append(type.spelling()).append(" b = checked_right_")
                .append(suffix).append("[index];\n")
                .append("        switch (checked_operation_").append(suffix).append("[index]) {\n");
        appendTrapCase(source, CHECKED_ADD, type, CArithmetic.checkedAdd(type, leftAtom, rightAtom));
        appendTrapCase(source, CHECKED_SUBTRACT, type, CArithmetic.checkedSubtract(type, leftAtom, rightAtom));
        appendTrapCase(source, CHECKED_MULTIPLY, type, CArithmetic.checkedMultiply(type, leftAtom, rightAtom));
        appendTrapCase(source, CHECKED_DIVIDE, type, CArithmetic.checkedDivide(type, leftAtom, rightAtom));
        source.append("            default: return;\n")
                .append("        }\n")
                .append("    }\n}\n");
    }

    /**
     * Builds the checked-operation corpus with boundary values followed by deterministic legal operands.
     *
     * @param type the exact-width operation type
     * @param random the deterministic per-type random source
     * @return the ordered non-trapping checked-operation cases
     */
    @NotNull
    private static List<CheckedCase> checkedCases(@NotNull final CIntType type,
                                                  @NotNull final SplittableRandom random) {
        final List<CheckedCase> cases = new ArrayList<>(4 * CHECKED_CASES_PER_OPERATION);
        for (int operation = CHECKED_ADD; operation <= CHECKED_DIVIDE; operation++) {
            for (int index = 0; index < CHECKED_CASES_PER_OPERATION; index++) {
                final CheckedCase checkedCase = index < 8
                        ? checkedEdgeCase(type, operation, index)
                        : randomCheckedCase(type, operation, random);
                cases.add(checkedCase);
            }
        }
        return cases;
    }

    /**
     * Returns one legal checked-operation boundary case.
     *
     * @param type the exact-width operation type
     * @param operation the checked-operation switch value
     * @param index the edge-case position
     * @return one case whose exact result remains representable
     */
    @NotNull
    private static CheckedCase checkedEdgeCase(@NotNull final CIntType type, final int operation, final int index) {
        final long minimum = minimum(type);
        final long maximum = maximum(type);
        return switch (operation) {
            case CHECKED_ADD -> switch (index) {
                case 0 -> new CheckedCase(operation, 0, 0);
                case 1 -> new CheckedCase(operation, maximum, 0);
                case 2 -> new CheckedCase(operation, maximum - 1, 1);
                case 3 -> new CheckedCase(operation, minimum, 0);
                case 4 -> new CheckedCase(operation, minimum + 1, type.signed() ? -1 : 0);
                case 5 -> new CheckedCase(operation, 1, 1);
                case 6 -> new CheckedCase(operation, maximum - 2, 2);
                default -> new CheckedCase(operation, 2, maximum - 2);
            };
            case CHECKED_SUBTRACT -> checkedSubtractEdgeCase(type, index, minimum, maximum);
            case CHECKED_MULTIPLY -> checkedMultiplyEdgeCase(type, index, minimum, maximum);
            case CHECKED_DIVIDE -> checkedDivideEdgeCase(type, index, minimum, maximum);
            default -> throw new IllegalArgumentException("not a checked operation: " + operation);
        };
    }

    /**
     * Returns one legal subtraction boundary case for either signedness.
     *
     * @param type the exact-width operation type
     * @param index the edge-case position
     * @param minimum the type minimum
     * @param maximum the type maximum
     * @return one non-trapping subtraction case
     */
    @NotNull
    private static CheckedCase checkedSubtractEdgeCase(@NotNull final CIntType type, final int index,
                                                       final long minimum, final long maximum) {
        if (!type.signed()) {
            return switch (index) {
                case 0 -> new CheckedCase(CHECKED_SUBTRACT, 0, 0);
                case 1 -> new CheckedCase(CHECKED_SUBTRACT, maximum, 0);
                case 2 -> new CheckedCase(CHECKED_SUBTRACT, 5, 5);
                case 3 -> new CheckedCase(CHECKED_SUBTRACT, 1, 1);
                case 4 -> new CheckedCase(CHECKED_SUBTRACT, maximum, 1);
                case 5 -> new CheckedCase(CHECKED_SUBTRACT, 2, 1);
                case 6 -> new CheckedCase(CHECKED_SUBTRACT, maximum, maximum);
                default -> new CheckedCase(CHECKED_SUBTRACT, 1, 0);
            };
        }
        return switch (index) {
            case 0 -> new CheckedCase(CHECKED_SUBTRACT, 0, 0);
            case 1 -> new CheckedCase(CHECKED_SUBTRACT, maximum, 0);
            case 2 -> new CheckedCase(CHECKED_SUBTRACT, minimum, 0);
            case 3 -> new CheckedCase(CHECKED_SUBTRACT, minimum + 1, 1);
            case 4 -> new CheckedCase(CHECKED_SUBTRACT, maximum - 1, -1);
            case 5 -> new CheckedCase(CHECKED_SUBTRACT, 1, -1);
            case 6 -> new CheckedCase(CHECKED_SUBTRACT, -1, 1);
            default -> new CheckedCase(CHECKED_SUBTRACT, minimum + 2, 2);
        };
    }

    /**
     * Returns one legal multiplication boundary case for either signedness.
     *
     * @param type the exact-width operation type
     * @param index the edge-case position
     * @param minimum the type minimum
     * @param maximum the type maximum
     * @return one non-trapping multiplication case
     */
    @NotNull
    private static CheckedCase checkedMultiplyEdgeCase(@NotNull final CIntType type, final int index,
                                                       final long minimum, final long maximum) {
        if (!type.signed()) {
            return switch (index) {
                case 0 -> new CheckedCase(CHECKED_MULTIPLY, 0, maximum);
                case 1 -> new CheckedCase(CHECKED_MULTIPLY, 1, maximum);
                case 2 -> new CheckedCase(CHECKED_MULTIPLY, maximum, 1);
                case 3 -> new CheckedCase(CHECKED_MULTIPLY, maximum >>> 1, 2);
                case 4 -> new CheckedCase(CHECKED_MULTIPLY, 5, 5);
                case 5 -> new CheckedCase(CHECKED_MULTIPLY, 1, 0);
                case 6 -> new CheckedCase(CHECKED_MULTIPLY, 2, 2);
                default -> new CheckedCase(CHECKED_MULTIPLY, maximum >>> 2, 4);
            };
        }
        return switch (index) {
            case 0 -> new CheckedCase(CHECKED_MULTIPLY, 0, maximum);
            case 1 -> new CheckedCase(CHECKED_MULTIPLY, 1, maximum);
            case 2 -> new CheckedCase(CHECKED_MULTIPLY, -1, -maximum);
            case 3 -> new CheckedCase(CHECKED_MULTIPLY, minimum, 1);
            case 4 -> new CheckedCase(CHECKED_MULTIPLY, minimum + 1, 1);
            case 5 -> new CheckedCase(CHECKED_MULTIPLY, 2, maximum / 2);
            case 6 -> new CheckedCase(CHECKED_MULTIPLY, -2, -(maximum / 2));
            default -> new CheckedCase(CHECKED_MULTIPLY, -1, 1);
        };
    }

    /**
     * Returns one legal division boundary case for either signedness.
     *
     * @param type the exact-width operation type
     * @param index the edge-case position
     * @param minimum the type minimum
     * @param maximum the type maximum
     * @return one non-trapping division case
     */
    @NotNull
    private static CheckedCase checkedDivideEdgeCase(@NotNull final CIntType type, final int index,
                                                     final long minimum, final long maximum) {
        if (!type.signed()) {
            return switch (index) {
                case 0 -> new CheckedCase(CHECKED_DIVIDE, 0, 1);
                case 1 -> new CheckedCase(CHECKED_DIVIDE, maximum, 1);
                case 2 -> new CheckedCase(CHECKED_DIVIDE, maximum, 2);
                case 3 -> new CheckedCase(CHECKED_DIVIDE, 5, 5);
                case 4 -> new CheckedCase(CHECKED_DIVIDE, 1, 1);
                case 5 -> new CheckedCase(CHECKED_DIVIDE, 0, maximum);
                case 6 -> new CheckedCase(CHECKED_DIVIDE, maximum, maximum);
                default -> new CheckedCase(CHECKED_DIVIDE, 2, 1);
            };
        }
        return switch (index) {
            case 0 -> new CheckedCase(CHECKED_DIVIDE, minimum, 1);
            case 1 -> new CheckedCase(CHECKED_DIVIDE, maximum, 1);
            case 2 -> new CheckedCase(CHECKED_DIVIDE, minimum + 1, -1);
            case 3 -> new CheckedCase(CHECKED_DIVIDE, maximum, -1);
            case 4 -> new CheckedCase(CHECKED_DIVIDE, 0, 1);
            case 5 -> new CheckedCase(CHECKED_DIVIDE, 1, -1);
            case 6 -> new CheckedCase(CHECKED_DIVIDE, -1, 1);
            default -> new CheckedCase(CHECKED_DIVIDE, minimum, 2);
        };
    }

    /**
     * Generates one random checked-operation case whose exact result is representable.
     *
     * @param type the exact-width operation type
     * @param operation the checked-operation switch value
     * @param random the deterministic random source
     * @return one non-trapping checked-operation case
     */
    @NotNull
    private static CheckedCase randomCheckedCase(@NotNull final CIntType type, final int operation,
                                                 @NotNull final SplittableRandom random) {
        for (int attempt = 0; attempt < 10_000; attempt++) {
            final long left = randomCheckedOperand(type, operation, random);
            final long randomRight = randomCheckedOperand(type, operation, random);
            final long right = operation == CHECKED_DIVIDE && (randomRight & mask(type)) == 0 ? 1 : randomRight;
            final CheckedCase checkedCase = new CheckedCase(operation, left, right);
            if (checkedResult(type, left, right, operation) != null) {
                return checkedCase;
            }
        }
        throw new AssertionError("could not generate a non-trapping checked case");
    }

    /**
     * Returns a random operand shaped so checked multiplication has plentiful legal rows.
     *
     * @param type the exact-width operation type
     * @param operation the checked-operation switch value
     * @param random the deterministic random source
     * @return an in-range operand representation
     */
    private static long randomCheckedOperand(@NotNull final CIntType type, final int operation,
                                             @NotNull final SplittableRandom random) {
        if (operation != CHECKED_MULTIPLY) {
            return narrow(type, random.nextLong());
        }
        final int shift = Math.max(1, Math.min(type.bits() / 3, 20));
        final long limit = 1L << shift;
        final long value = random.nextLong(-limit, limit + 1);
        return type.signed() ? value : Math.abs(value);
    }

    /**
     * Appends checked-operation overflows and zero divisors that must reach the custom longjmp trap.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     * @param type the exact-width operation type
     */
    private static void appendTrapSuite(@NotNull final StringBuilder source,
                                        @NotNull final StringBuilder expected,
                                        @NotNull final CIntType type) {
        final long minimum = minimum(type);
        final long maximum = maximum(type);
        final List<TrapCase> cases = new ArrayList<>();
        cases.add(new TrapCase(CHECKED_ADD, maximum, 1));
        cases.add(new TrapCase(CHECKED_SUBTRACT, type.signed() ? minimum : 0, 1));
        cases.add(new TrapCase(CHECKED_MULTIPLY, type.signed() ? minimum : maximum, type.signed() ? -1 : 2));
        cases.add(new TrapCase(CHECKED_DIVIDE, type.signed() ? minimum : 1, type.signed() ? -1 : 0));
        cases.add(new TrapCase(DIVIDE, 1, 0));
        cases.add(new TrapCase(REMAINDER, 1, 0));
        if (type.signed()) {
            cases.add(new TrapCase(CHECKED_ADD, minimum, -1));
            cases.add(new TrapCase(CHECKED_SUBTRACT, maximum, -1));
            cases.add(new TrapCase(CHECKED_MULTIPLY, -1, minimum));
        } else if (type.bits() == 64) {
            cases.add(new TrapCase(CHECKED_MULTIPLY, 1L << 32, 1L << 32));
        }
        final long[] left = new long[cases.size()];
        final long[] right = new long[cases.size()];
        final int[] operations = new int[cases.size()];
        for (int index = 0; index < cases.size(); index++) {
            final TrapCase trapCase = cases.get(index);
            left[index] = trapCase.left();
            right[index] = trapCase.right();
            operations[index] = trapCase.operation();
        }
        final String suffix = type.suffix();
        appendIntegerArray(source, type, "trap_left_" + suffix, left);
        appendIntegerArray(source, type, "trap_right_" + suffix, right);
        source.append("static const int trap_operation_").append(suffix).append('[').append(cases.size())
                .append("] = {");
        for (final int operation : operations) {
            source.append(operation).append(',');
        }
        source.append("};\n");
        final CAtom leftAtom = CAtom.variable("a");
        final CAtom rightAtom = CAtom.variable("b");
        source.append("static void traps_").append(suffix).append("(void) {\n")
                .append("    for (volatile int index = 0; index < ").append(cases.size()).append("; index++) {\n")
                .append("        if (setjmp(test_env) == 0) {\n")
                .append("            ").append(type.spelling()).append(" a = trap_left_")
                .append(suffix).append("[index];\n")
                .append("            ").append(type.spelling()).append(" b = trap_right_")
                .append(suffix).append("[index];\n")
                .append("            switch (trap_operation_").append(suffix).append("[index]) {\n");
        appendTrapCase(source, CHECKED_ADD, type, CArithmetic.checkedAdd(type, leftAtom, rightAtom));
        appendTrapCase(source, CHECKED_SUBTRACT, type, CArithmetic.checkedSubtract(type, leftAtom, rightAtom));
        appendTrapCase(source, CHECKED_MULTIPLY, type, CArithmetic.checkedMultiply(type, leftAtom, rightAtom));
        appendTrapCase(source, CHECKED_DIVIDE, type, CArithmetic.checkedDivide(type, leftAtom, rightAtom));
        appendTrapCase(source, DIVIDE, type, CArithmetic.divide(type, leftAtom, rightAtom));
        appendTrapCase(source, REMAINDER, type, CArithmetic.remainder(type, leftAtom, rightAtom));
        source.append("            default: return;\n")
                .append("            }\n")
                .append("        } else { puts(\"trap\"); }\n")
                .append("    }\n}\n");
        for (final TrapCase trapCase : cases) {
            if (trapCase.operation() <= CHECKED_DIVIDE
                    && checkedResult(type, trapCase.left(), trapCase.right(), trapCase.operation()) != null) {
                throw new AssertionError("trapping checked case is in range");
            }
            expected.append("trap\n");
        }
    }

    /**
     * Appends one operation switch case whose result makes an unexpected normal return observable.
     *
     * @param source the generated C source
     * @param operation the switch operation value
     * @param type the result type
     * @param expression the generated operation call
     */
    private static void appendTrapCase(@NotNull final StringBuilder source, final int operation,
                                       @NotNull final CIntType type, @NotNull final String expression) {
        source.append("            case ").append(operation).append(": print_u64((uint64_t)(")
                .append(type.unsignedCounterpart().spelling()).append(")(").append(expression)
                .append(")); break;\n");
    }

    /**
     * Appends all-byte strings, every character constant and table-driven hostile UTF-8 strings.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     * @param random the deterministic random-string source
     */
    private static void appendByteSuite(@NotNull final StringBuilder source,
                                        @NotNull final StringBuilder expected,
                                        @NotNull final SplittableRandom random) {
        final byte[] allBytes = new byte[256];
        for (int index = 0; index < allBytes.length; index++) {
            allBytes[index] = (byte) index;
        }
        source.append("static const unsigned char all_bytes[] = ").append(CLiterals.string(allBytes)).append(";\n")
                .append("static const unsigned char characters[256] = {");
        for (final byte value : allBytes) {
            source.append(CLiterals.character(value)).append(',');
        }
        source.append("};\n");
        final List<byte[]> stringBytes = new ArrayList<>(STRING_CASES);
        for (int index = 0; index < STRING_CASES; index++) {
            final byte[] bytes = randomString(index, random).getBytes(StandardCharsets.UTF_8);
            stringBytes.add(bytes);
            source.append("static const unsigned char random_string_").append(index).append("[] = ")
                    .append(CLiterals.string(bytes)).append(";\n");
        }
        source.append("static const unsigned char *const random_strings[").append(STRING_CASES).append("] = {");
        for (int index = 0; index < STRING_CASES; index++) {
            source.append("random_string_").append(index).append(',');
        }
        source.append("};\nstatic const size_t random_string_lengths[").append(STRING_CASES).append("] = {");
        for (int index = 0; index < STRING_CASES; index++) {
            source.append("sizeof random_string_").append(index).append(" - 1,");
        }
        source.append("};\nstatic void run_bytes(void) {\n")
                .append("    print_bytes(all_bytes, sizeof all_bytes - 1);\n")
                .append("    for (size_t i = 0; i < ").append(STRING_CASES)
                .append("; i++) { print_bytes(random_strings[i], random_string_lengths[i]); }\n")
                .append("    print_bytes(characters, sizeof characters);\n")
                .append("}\n");
        appendBytesLine(expected, allBytes);
        for (final byte[] bytes : stringBytes) {
            appendBytesLine(expected, bytes);
        }
        appendBytesLine(expected, allBytes);
    }

    /**
     * Builds one deterministic well-formed string containing hostile C tokens and periodic long-piece coverage.
     *
     * @param index the string-table index
     * @param random the deterministic random source
     * @return the generated Java string
     */
    @NotNull
    private static String randomString(final int index, @NotNull final SplittableRandom random) {
        final StringBuilder text = new StringBuilder();
        text.append("??/??=*/\\").append((char) 0).append('"').appendCodePoint(0x2028).appendCodePoint(0x1F600);
        final int length = index % 19 == 0 ? 700 : random.nextInt(8, 96);
        while (text.length() < length) {
            switch (random.nextInt(8)) {
                case 0 -> text.append('?');
                case 1 -> text.append('\\');
                case 2 -> text.append('"');
                case 3 -> text.append((char) 0);
                case 4 -> text.append('é');
                case 5 -> text.appendCodePoint(0x2028);
                case 6 -> text.appendCodePoint(0x1F600 + random.nextInt(16));
                default -> text.append((char) random.nextInt(0x20, 0x7F));
            }
        }
        return text.toString();
    }

    /**
     * Appends fixed constant-expression and random payload-preserving floating arrays.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     * @param random the deterministic random-bit source
     */
    private static void appendFloatingSuite(@NotNull final StringBuilder source,
                                            @NotNull final StringBuilder expected,
                                            @NotNull final SplittableRandom random) {
        final double[] fixedDoubles = {
                0.0, -0.0, Double.MIN_VALUE, Double.MIN_NORMAL, Double.MAX_VALUE,
                0.1, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NaN};
        final float[] fixedFloats = {
                0.0f, -0.0f, Float.MIN_VALUE, Float.MIN_NORMAL, Float.MAX_VALUE,
                0.1f, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NaN};
        final long[] doubleBits = new long[FLOATING_CASES];
        final int[] floatBits = new int[FLOATING_CASES];
        source.append("static const double fixed_doubles[] = {");
        for (final double value : fixedDoubles) {
            source.append(CLiterals.doubleLiteral(value)).append(',');
            appendHexLine(expected, Double.doubleToRawLongBits(value));
        }
        source.append("};\nstatic const float fixed_floats[] = {");
        for (final float value : fixedFloats) {
            source.append(CLiterals.floatLiteral(value)).append(',');
            appendHexLine(expected, Integer.toUnsignedLong(Float.floatToRawIntBits(value)));
        }
        source.append("};\nstatic void run_floating(void) {\n")
                .append("    for (size_t i = 0; i < sizeof fixed_doubles / sizeof fixed_doubles[0]; i++) ")
                .append("{ print_f64(fixed_doubles[i]); }\n")
                .append("    for (size_t i = 0; i < sizeof fixed_floats / sizeof fixed_floats[0]; i++) ")
                .append("{ print_f32(fixed_floats[i]); }\n")
                .append("    double random_doubles[] = {");
        for (int index = 0; index < FLOATING_CASES; index++) {
            final long bits = randomFloating64(index, random);
            doubleBits[index] = bits;
            source.append(CLiterals.doubleLiteral(Double.longBitsToDouble(bits))).append(',');
        }
        source.append("};\n    float random_floats[] = {");
        for (int index = 0; index < FLOATING_CASES; index++) {
            final int bits = randomFloating32(index, random);
            floatBits[index] = bits;
            source.append(CLiterals.floatLiteral(Float.intBitsToFloat(bits))).append(',');
        }
        source.append("};\n")
                .append("    for (size_t i = 0; i < ").append(FLOATING_CASES)
                .append("; i++) { print_f64(random_doubles[i]); }\n")
                .append("    for (size_t i = 0; i < ").append(FLOATING_CASES)
                .append("; i++) { print_f32(random_floats[i]); }\n")
                .append("}\n");
        for (final long bits : doubleBits) {
            appendHexLine(expected, bits);
        }
        for (final int bits : floatBits) {
            appendHexLine(expected, Integer.toUnsignedLong(bits));
        }
    }

    /**
     * Appends distinct mangled declarations, including every reserved keyword and random escaped guest names.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     * @param random the deterministic guest-name source
     */
    private static void appendNameSuite(@NotNull final StringBuilder source,
                                        @NotNull final StringBuilder expected,
                                        @NotNull final SplittableRandom random) {
        final Set<String> guests = new LinkedHashSet<>(KEYWORDS);
        for (int index = 0; guests.size() < NAME_CASES; index++) {
            guests.add(randomName(index, random));
        }
        final List<String> identifiers = guests.stream().map(CNames::mangle).toList();
        int value = 0;
        for (final String identifier : identifiers) {
            source.append("static const int64_t ").append(identifier).append(" = ").append(value++).append(";\n");
        }
        source.append("static const int64_t name_values[").append(NAME_CASES).append("] = {");
        for (final String identifier : identifiers) {
            source.append(identifier).append(',');
        }
        source.append("};\nstatic void run_names(void) { int64_t sum = 0; ")
                .append("for (size_t i = 0; i < ").append(NAME_CASES)
                .append("; i++) { sum += name_values[i]; } print_u64((uint64_t)sum); }\n");
        appendHexLine(expected, (long) NAME_CASES * (NAME_CASES - 1) / 2);
    }

    /**
     * Builds one unique guest name with C-identifier escape edge cases.
     *
     * @param index the unique name suffix
     * @param random the deterministic guest-name source
     * @return one arbitrary guest identifier
     */
    @NotNull
    private static String randomName(final int index, @NotNull final SplittableRandom random) {
        final StringBuilder name = new StringBuilder("name_" + index + '_');
        final int length = random.nextInt(4, 20);
        for (int position = 0; position < length; position++) {
            switch (random.nextInt(9)) {
                case 0 -> name.append('_');
                case 1 -> name.append('u');
                case 2 -> name.append((char) random.nextInt('0', '9' + 1));
                case 3 -> name.append((char) random.nextInt('a', 'z' + 1));
                case 4 -> name.append('-');
                case 5 -> name.append(' ');
                case 6 -> name.append('é');
                case 7 -> name.appendCodePoint(0x1F600 + random.nextInt(16));
                default -> name.append('\uD800');
            }
        }
        return name.toString();
    }

    /**
     * Appends the main driver, custom-return trap check, wrapping-loop regression and inert-comment probe.
     *
     * @param source the generated C source
     * @param expected the Java oracle output
     */
    private static void appendMain(@NotNull final StringBuilder source, @NotNull final StringBuilder expected) {
        source.append("int main(void) {\n");
        for (final CIntType type : CIntType.values()) {
            source.append("    run_").append(type.suffix()).append("();\n")
                    .append("    checked_").append(type.suffix()).append("();\n")
                    .append("    traps_").append(type.suffix()).append("();\n");
        }
        source.append("    run_bytes();\n")
                .append("    run_floating();\n")
                .append("    run_names();\n")
                .append("    test_return = 1;\n")
                .append("    int32_t returned = an_div_i32(5, 0);\n")
                .append("    printf(\"%d\\n\", returned);\n")
                .append("    printf(\"%d\\n\", test_traps);\n")
                .append("    test_return = 0;\n")
                .append("    int loops = 0;\n")
                .append("    int32_t start = INT32_MAX;\n")
                .append("    for (int32_t i = INT32_MAX; i >= start; i = ")
                .append(CArithmetic.wrappingAdd(
                        CIntType.INT32, CAtom.variable("i"), CAtom.literal(CIntType.INT32, 1)))
                .append(") { loops++; if (loops == 6) { break; } }\n")
                .append("    printf(\"%d\\n\", loops);\n")
                .append("    int comment_sum = 1;\n    ")
                .append(CComments.block("*/ x = 1; /* ??/ \\ line\n")).append("\n")
                .append("    comment_sum++;\n")
                .append("    printf(\"%d\\n\", comment_sum);\n")
                .append("    return 0;\n}\n");
        expected.append("0\n1\n1\n");
        expected.append("2\n");
    }

    /**
     * Returns a deterministic in-range operand with edge cases in the first rows.
     *
     * @param type the exact-width type
     * @param index the table row
     * @param random the deterministic random source
     * @return an in-range Java representation
     */
    private static long caseValue(@NotNull final CIntType type, final int index,
                                  @NotNull final SplittableRandom random) {
        return switch (index) {
            case 0 -> minimum(type);
            case 1 -> maximum(type);
            case 2 -> 0;
            case 3 -> 1;
            case 4 -> type.signed() ? -1 : maximum(type);
            case 5 -> 2;
            default -> narrow(type, random.nextLong());
        };
    }

    /**
     * Returns a deterministic non-zero divisor with division edges in the first rows.
     *
     * @param type the exact-width type
     * @param index the table row
     * @param random the deterministic random source
     * @return a non-zero in-range Java representation
     */
    private static long divisorValue(@NotNull final CIntType type, final int index,
                                     @NotNull final SplittableRandom random) {
        final long candidate = switch (index) {
            case 0 -> type.signed() ? -1 : 2;
            case 1, 2 -> 1;
            case 3, 4 -> 2;
            case 5 -> type.signed() ? -2 : 3;
            default -> narrow(type, random.nextLong());
        };
        return (candidate & mask(type)) == 0 ? 1 : candidate;
    }

    /**
     * Returns deterministic signed 64-bit shift counts including negative and wide values.
     *
     * @param type the operation width
     * @param index the table row
     * @param random the deterministic random source
     * @return the arbitrary count
     */
    private static long countValue(@NotNull final CIntType type, final int index,
                                   @NotNull final SplittableRandom random) {
        return switch (index) {
            case 0 -> -1;
            case 1 -> 64;
            case 2 -> 0;
            case 3 -> 1;
            case 4 -> type.bits() - 1L;
            case 5 -> 0x1_0000_0001L;
            default -> random.nextLong();
        };
    }

    /**
     * Narrows arbitrary bits to the Java representation accepted by a selected C type.
     *
     * @param type the exact-width type
     * @param value arbitrary bits
     * @return a signed value, non-negative narrow unsigned value, or raw UINT64 pattern
     */
    private static long narrow(@NotNull final CIntType type, final long value) {
        final long pattern = value & mask(type);
        return type.signed() ? signedValue(type, pattern) : pattern;
    }

    /**
     * Interprets an N-bit pattern as a signed two's-complement value.
     *
     * @param type the width source
     * @param pattern the low N bits
     * @return the sign-extended Java value
     */
    private static long signedValue(@NotNull final CIntType type, final long pattern) {
        if (type.bits() == 64) {
            return pattern;
        }
        final int shift = Long.SIZE - type.bits();
        return pattern << shift >> shift;
    }

    /**
     * Computes division under the emitted signed or unsigned semantics.
     *
     * @param type the operation type
     * @param leftPattern the dividend's N-bit pattern
     * @param rightPattern the non-zero divisor's N-bit pattern
     * @return the Java result representation
     */
    private static long divide(@NotNull final CIntType type, final long leftPattern, final long rightPattern) {
        if (type.signed()) {
            return signedValue(type, leftPattern) / signedValue(type, rightPattern);
        }
        return type.bits() == 64
                ? Long.divideUnsigned(leftPattern, rightPattern)
                : leftPattern / rightPattern;
    }

    /**
     * Computes remainder under the emitted signed or unsigned semantics.
     *
     * @param type the operation type
     * @param leftPattern the dividend's N-bit pattern
     * @param rightPattern the non-zero divisor's N-bit pattern
     * @return the Java result representation
     */
    private static long remainder(@NotNull final CIntType type, final long leftPattern, final long rightPattern) {
        if (type.signed()) {
            return signedValue(type, leftPattern) % signedValue(type, rightPattern);
        }
        return type.bits() == 64
                ? Long.remainderUnsigned(leftPattern, rightPattern)
                : leftPattern % rightPattern;
    }

    /**
     * Computes the exact result of a checked operation, or {@code null} when it must trap.
     *
     * @param type the selected exact-width type
     * @param left the left operand in the type's Java representation
     * @param right the right operand in the type's Java representation
     * @param operation the checked-operation switch value
     * @return the in-range exact result, or {@code null} for division by zero or overflow
     */
    @Nullable
    private static BigInteger checkedResult(@NotNull final CIntType type, final long left, final long right,
                                            final int operation) {
        final BigInteger leftValue = exactValue(type, left);
        final BigInteger rightValue = exactValue(type, right);
        if (operation == CHECKED_DIVIDE && rightValue.signum() == 0) {
            return null;
        }
        final BigInteger result = switch (operation) {
            case CHECKED_ADD -> leftValue.add(rightValue);
            case CHECKED_SUBTRACT -> leftValue.subtract(rightValue);
            case CHECKED_MULTIPLY -> leftValue.multiply(rightValue);
            case CHECKED_DIVIDE -> leftValue.divide(rightValue);
            default -> throw new IllegalArgumentException("not a checked operation: " + operation);
        };
        return isInRange(type, result) ? result : null;
    }

    /**
     * Converts an API representation into the exact signed or unsigned integer value it denotes.
     *
     * @param type the selected exact-width type
     * @param value the API representation
     * @return the exact mathematical integer value
     */
    @NotNull
    private static BigInteger exactValue(@NotNull final CIntType type, final long value) {
        if (type.signed() || type.bits() < 64) {
            return BigInteger.valueOf(value);
        }
        return new BigInteger(Long.toUnsignedString(value));
    }

    /**
     * Reports whether an exact value is representable by the selected C type.
     *
     * @param type the selected exact-width type
     * @param value the mathematical integer value
     * @return whether the value is in the selected type's range
     */
    private static boolean isInRange(@NotNull final CIntType type, @NotNull final BigInteger value) {
        final BigInteger upper = BigInteger.ONE.shiftLeft(type.bits()).subtract(BigInteger.ONE);
        if (!type.signed()) {
            return value.signum() >= 0 && value.compareTo(upper) <= 0;
        }
        final BigInteger lower = BigInteger.ONE.shiftLeft(type.bits() - 1).negate();
        return value.compareTo(lower) >= 0 && value.compareTo(upper.shiftRight(1)) <= 0;
    }

    /**
     * Returns the N-bit value mask.
     *
     * @param type the exact-width type
     * @return all ones in the low N bits
     */
    private static long mask(@NotNull final CIntType type) {
        return type.bits() == 64 ? -1L : (1L << type.bits()) - 1;
    }

    /**
     * Returns the minimum value represented through the Java API.
     *
     * @param type the exact-width type
     * @return the signed minimum or zero
     */
    private static long minimum(@NotNull final CIntType type) {
        if (!type.signed()) {
            return 0;
        }
        return type.bits() == 64 ? Long.MIN_VALUE : -(1L << type.bits() - 1);
    }

    /**
     * Returns the maximum value represented through the Java API.
     *
     * @param type the exact-width type
     * @return the signed maximum, narrow unsigned maximum or raw UINT64 all-ones pattern
     */
    private static long maximum(@NotNull final CIntType type) {
        if (type.bits() == 64) {
            return type.signed() ? Long.MAX_VALUE : -1L;
        }
        return type.signed() ? (1L << type.bits() - 1) - 1 : (1L << type.bits()) - 1;
    }

    /**
     * Produces random binary64 bits with regular subnormal and NaN-payload coverage.
     *
     * @param index the deterministic case index
     * @param random the deterministic random source
     * @return raw binary64 bits
     */
    private static long randomFloating64(final int index, @NotNull final SplittableRandom random) {
        return switch (index % 3) {
            case 0 -> random.nextLong() & 0x800F_FFFF_FFFF_FFFFL;
            case 1 -> 0x7FF0_0000_0000_0001L | random.nextLong() & 0x000F_FFFF_FFFF_FFFFL;
            default -> random.nextLong();
        };
    }

    /**
     * Produces random binary32 bits with regular subnormal and NaN-payload coverage.
     *
     * @param index the deterministic case index
     * @param random the deterministic random source
     * @return raw binary32 bits
     */
    private static int randomFloating32(final int index, @NotNull final SplittableRandom random) {
        return switch (index % 3) {
            case 0 -> random.nextInt() & 0x807F_FFFF;
            case 1 -> 0x7F80_0001 | random.nextInt() & 0x007F_FFFF;
            default -> random.nextInt();
        };
    }

    /**
     * Appends one unsigned 64-bit pattern as sixteen lower-case hexadecimal digits and LF.
     *
     * @param expected the expected-output destination
     * @param value the raw output pattern
     */
    private static void appendHexLine(@NotNull final StringBuilder expected, final long value) {
        final String digits = Long.toHexString(value);
        expected.append("0".repeat(16 - digits.length())).append(digits).append('\n');
    }

    /**
     * Appends one byte array as lower-case hexadecimal pairs and LF.
     *
     * @param expected the expected-output destination
     * @param bytes the exact byte sequence
     */
    private static void appendBytesLine(@NotNull final StringBuilder expected, @NotNull final byte @NotNull [] bytes) {
        final char[] hex = "0123456789abcdef".toCharArray();
        for (final byte value : bytes) {
            final int unsigned = Byte.toUnsignedInt(value);
            expected.append(hex[unsigned >>> 4]).append(hex[unsigned & 0xF]);
        }
        expected.append('\n');
    }

    /**
     * Describes one generated checked operation whose exact result remains in range.
     *
     * @param operation the checked-operation switch value
     * @param left the left operand in the type's Java representation
     * @param right the right operand in the type's Java representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CheckedCase(int operation, long left, long right) {
    }

    /**
     * Describes one generated operation that must enter the custom trap function.
     *
     * @param operation the generated operation switch value
     * @param left the left operand in the type's Java representation
     * @param right the right operand in the type's Java representation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TrapCase(int operation, long left, long right) {
    }

    /**
     * Holds generated C source and exact expected stdout.
     *
     * @param source the complete table-driven C translation unit
     * @param expected exact expected stdout
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record GeneratedProgram(@NotNull String source, @NotNull String expected) {
    }
}

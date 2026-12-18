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

import javax.tools.ToolProvider;
import java.lang.constant.ClassDesc;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Differentially checks generated Java spellings by compiling and executing one in-memory source unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("jdk-compiler")
class JavacLiteralDifferentialTest {

    /**
     * Maximum number of returned values per generated method, safely below the JVM method-size limit.
     */
    private static final int ORACLE_CHUNK = 1_000;

    /**
     * Number of seeded random values checked for each integral type.
     */
    private static final int RANDOM_INTEGRAL_SAMPLES = 1_000;

    /**
     * Number of seeded random bit patterns checked for each floating type.
     */
    private static final int RANDOM_FLOATING_SAMPLES = 3_000;

    /**
     * Java keywords, literal tokens and restricted identifiers exercised as generated local names.
     */
    @NotNull
    private static final List<String> RESERVED_NAMES = List.of(
            "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const",
            "continue", "default", "do", "double", "else", "enum", "extends", "false", "final", "finally",
            "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "null", "package", "private", "protected", "public", "return", "short", "static",
            "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "true", "try",
            "void", "volatile", "while", "_", "var", "yield", "record", "sealed", "permits");

    @Test
    @DisplayName("generated Java literals names and imports compile and evaluate exactly when javac is available")
    void generatedSourceMatchesJavac() throws Throwable {
        assumeTrue(ToolProvider.getSystemJavaCompiler() != null, "the running image has no system javac");

        final SplittableRandom random = new SplittableRandom(0xE3);
        final List<String> expectedStrings = new ArrayList<>();
        final List<String> expressionValues = expressionValues();
        final int[] integers = integerValues(random);
        final long[] longs = longValues(random);
        final long[] doubleBits = doublePatterns(random);
        final int[] floatBits = floatPatterns(random);
        final List<String> names = randomNames(random);
        final StringBuilder source = new StringBuilder(2_000_000);
        source.append("package de.splatgames.aether.nodes.emit.literal;\n");

        final JavaImports imports = JavaImports.forPackage("de.splatgames.aether.nodes.emit.literal");
        final String listType = imports.reference(ClassDesc.of("java.util.List"));
        final String awtListType = imports.reference(ClassDesc.of("java.awt.List"));
        final String entryType = imports.reference(ClassDesc.of("java.util.Map"), List.of("Entry"));
        for (final String declaration : imports.declarations()) {
            source.append(declaration).append('\n');
        }
        source.append("public final class LiteralProbe {\n")
                .append("private LiteralProbe() {}\n");
        appendStringOracle(source, expectedStrings, random);
        appendExpressionOracles(source, expressionValues, "é".repeat(70_000));
        appendCharacterOracles(source);
        appendIntegerOracle(source, integers);
        appendLongOracle(source, longs);
        appendDoubleOracle(source, doubleBits);
        appendFloatOracle(source, floatBits);
        appendNameOracle(source, names);
        source.append("static Class<?>[] importTypes() { return new Class<?>[] {")
                .append(listType).append(".class, ")
                .append(awtListType).append(".class, ")
                .append(entryType).append(".class}; }\n")
                .append("}\n");

        final Map<String, byte[]> classes = InMemoryJavac.compile(source.toString());
        final byte[] bytes = classes.get("de.splatgames.aether.nodes.emit.literal.LiteralProbe");
        assertThat(bytes).isNotNull();
        final MethodHandles.Lookup hidden = MethodHandles.lookup().defineHiddenClass(bytes, true);
        final Class<?> probe = hidden.lookupClass();

        final List<String> actualStrings = invokeStringChunks(hidden, probe, "strings", expectedStrings.size());
        assertThat(actualStrings).containsExactlyElementsOf(expectedStrings);
        for (int index = 0; index < expressionValues.size(); index++) {
            final String actual = (String) hidden.findStatic(
                    probe, "expression" + index, MethodType.methodType(String.class)).invokeExact();
            assertThat(actual).isEqualTo(expressionValues.get(index));
        }
        final String asciiOnlyExpression = (String) hidden.findStatic(
                probe, "asciiOnlyExpression", MethodType.methodType(String.class)).invokeExact();
        assertThat(asciiOnlyExpression).isEqualTo("é".repeat(70_000));
        assertCharacterOracles(hidden, probe);

        final int[] actualInts = invokeIntChunks(hidden, probe, "integers", integers.length);
        final long[] actualLongs = invokeLongChunks(hidden, probe, "longs", longs.length);
        final long[] actualDoubles = invokeLongChunks(hidden, probe, "doubles", doubleBits.length);
        final int[] actualFloats = invokeIntChunks(hidden, probe, "floats", floatBits.length);
        assertThat(actualInts).containsExactly(subtracted(integers));
        assertThat(actualLongs).containsExactly(subtracted(longs));
        assertThat(actualDoubles).containsExactly(doubleBits);
        assertThat(actualFloats).containsExactly(floatBits);

        final int nameSum = (int) hidden.findStatic(
                probe, "names", MethodType.methodType(int.class)).invokeExact();
        assertThat(nameSum).isEqualTo(names.size() * (names.size() - 1) / 2);
        final Class<?>[] imported = (Class<?>[]) hidden.findStatic(
                probe, "importTypes", MethodType.methodType(Class[].class)).invokeExact();
        assertThat(imported).containsExactly(java.util.List.class, java.awt.List.class, Map.Entry.class);
    }

    /**
     * Adds all UTF-16 units in chunks plus seeded random strings in both Unicode modes.
     *
     * @param source the generated compilation unit
     * @param expected the values expected at run time
     * @param random the deterministic source
     */
    private static void appendStringOracle(@NotNull final StringBuilder source,
                                           @NotNull final List<String> expected,
                                           @NotNull final SplittableRandom random) {
        final List<String> values = new ArrayList<>();
        for (int start = 0; start <= Character.MAX_VALUE; start += 4_096) {
            final StringBuilder chunk = new StringBuilder(4_096);
            final int end = Math.min(start + 4_096, Character.MAX_VALUE + 1);
            for (int codeUnit = start; codeUnit < end; codeUnit++) {
                chunk.append((char) codeUnit);
            }
            values.add(chunk.toString());
        }
        for (int sample = 0; sample < 2_000; sample++) {
            values.add(randomUtf16String(random, random.nextInt(25)));
        }

        final List<String> literals = new ArrayList<>(values.size() * 2);
        for (final boolean asciiOnly : new boolean[] {false, true}) {
            for (final String value : values) {
                literals.add(JavaLiterals.string(value, asciiOnly));
                expected.add(value);
            }
        }
        for (int start = 0, method = 0; start < literals.size(); start += ORACLE_CHUNK, method++) {
            final int end = Math.min(start + ORACLE_CHUNK, literals.size());
            source.append("static String[] strings").append(method).append("() { return new String[] {");
            for (int index = start; index < end; index++) {
                source.append(literals.get(index)).append(',');
            }
            source.append("}; }\n");
        }
    }

    /**
     * Adds split-expression methods in both escaping modes and two at-limit switch labels that javac accepts as
     * constants.
     *
     * @param source the generated compilation unit
     * @param values oversized and boundary values to evaluate
     * @param asciiOnlyValue oversized non-ASCII value to emit through ASCII-only escaping
     */
    private static void appendExpressionOracles(@NotNull final StringBuilder source,
                                                @NotNull final List<String> values,
                                                @NotNull final String asciiOnlyValue) {
        for (int index = 0; index < values.size(); index++) {
            source.append("static String expression").append(index).append("() { return ")
                    .append(JavaLiterals.stringExpression(values.get(index))).append("; }\n");
        }
        source.append("static String asciiOnlyExpression() { return ")
                .append(JavaLiterals.stringExpression(asciiOnlyValue, true)).append("; }\n");
        final String unitsAtLimit = "a".repeat(JavaLiterals.MAX_CONSTANT_LENGTH);
        final String bytesAtLimit = "\u0000".repeat(32_767) + 'a';
        source.append("static int constantCaseA(String value) { return switch (value) { case ")
                .append(JavaLiterals.string(unitsAtLimit)).append(" -> 1; default -> 0; }; }\n")
                .append("static int constantCaseB(String value) { return switch (value) { case ")
                .append(JavaLiterals.string(bytesAtLimit)).append(" -> 1; default -> 0; }; }\n");
    }

    /**
     * Adds chunked methods containing every possible Java character literal.
     *
     * @param source the generated compilation unit
     */
    private static void appendCharacterOracles(@NotNull final StringBuilder source) {
        int method = 0;
        for (int start = 0; start <= Character.MAX_VALUE; start += ORACLE_CHUNK) {
            final int end = Math.min(start + ORACLE_CHUNK, Character.MAX_VALUE + 1);
            source.append("static char[] characters").append(method++).append("() { return new char[] {");
            for (int value = start; value < end; value++) {
                source.append(JavaLiterals.character((char) value)).append(',');
            }
            source.append("}; }\n");
        }
    }

    /**
     * Adds subtraction contexts for signed integer literals.
     *
     * @param source the generated compilation unit
     * @param values input values
     */
    private static void appendIntegerOracle(@NotNull final StringBuilder source,
                                            @NotNull final int @NotNull [] values) {
        for (int start = 0, method = 0; start < values.length; start += ORACLE_CHUNK, method++) {
            final int end = Math.min(start + ORACLE_CHUNK, values.length);
            source.append("static int[] integers").append(method).append("() { return new int[] {");
            for (int index = start; index < end; index++) {
                source.append("0 - ").append(JavaLiterals.intLiteral(values[index])).append(',');
            }
            source.append("}; }\n");
        }
    }

    /**
     * Adds subtraction contexts for signed long literals.
     *
     * @param source the generated compilation unit
     * @param values input values
     */
    private static void appendLongOracle(@NotNull final StringBuilder source, @NotNull final long @NotNull [] values) {
        for (int start = 0, method = 0; start < values.length; start += ORACLE_CHUNK, method++) {
            final int end = Math.min(start + ORACLE_CHUNK, values.length);
            source.append("static long[] longs").append(method).append("() { return new long[] {");
            for (int index = start; index < end; index++) {
                source.append("0L - ").append(JavaLiterals.longLiteral(values[index])).append(',');
            }
            source.append("}; }\n");
        }
    }

    /**
     * Adds binary64 expressions observed through raw bits.
     *
     * @param source the generated compilation unit
     * @param bits raw binary64 patterns
     */
    private static void appendDoubleOracle(@NotNull final StringBuilder source, @NotNull final long @NotNull [] bits) {
        for (int start = 0, method = 0; start < bits.length; start += ORACLE_CHUNK, method++) {
            final int end = Math.min(start + ORACLE_CHUNK, bits.length);
            source.append("static long[] doubles").append(method).append("() { return new long[] {");
            for (int index = start; index < end; index++) {
                source.append("Double.doubleToRawLongBits(")
                        .append(JavaLiterals.doubleLiteral(Double.longBitsToDouble(bits[index]))).append("),");
            }
            source.append("}; }\n");
        }
    }

    /**
     * Adds binary32 expressions observed through raw bits.
     *
     * @param source the generated compilation unit
     * @param bits raw binary32 patterns
     */
    private static void appendFloatOracle(@NotNull final StringBuilder source, @NotNull final int @NotNull [] bits) {
        for (int start = 0, method = 0; start < bits.length; start += ORACLE_CHUNK, method++) {
            final int end = Math.min(start + ORACLE_CHUNK, bits.length);
            source.append("static int[] floats").append(method).append("() { return new int[] {");
            for (int index = start; index < end; index++) {
                source.append("Float.floatToRawIntBits(")
                        .append(JavaLiterals.floatLiteral(Float.intBitsToFloat(bits[index]))).append("),");
            }
            source.append("}; }\n");
        }
    }

    /**
     * Adds unique escaped local declarations whose values are summed at run time.
     *
     * @param source the generated compilation unit
     * @param names unique guest names
     */
    private static void appendNameOracle(@NotNull final StringBuilder source, @NotNull final List<String> names) {
        source.append("static int names() { int total = 0;");
        for (int index = 0; index < names.size(); index++) {
            final String identifier = JavaNames.identifier(names.get(index));
            source.append("int ").append(identifier).append('=').append(index).append(';')
                    .append("total += ").append(identifier).append(';');
        }
        source.append("return total; }\n");
    }

    /**
     * Invokes every generated character chunk and compares each unit literally.
     *
     * @param lookup the hidden-class lookup
     * @param probe the hidden class
     * @throws Throwable if method-handle lookup or invocation fails
     */
    private static void assertCharacterOracles(@NotNull final MethodHandles.Lookup lookup,
                                               @NotNull final Class<?> probe) throws Throwable {
        int expected = 0;
        int method = 0;
        while (expected <= Character.MAX_VALUE) {
            final char[] actual = (char[]) lookup.findStatic(
                    probe, "characters" + method++, MethodType.methodType(char[].class)).invokeExact();
            for (final char value : actual) {
                if (value != (char) expected) {
                    throw new AssertionError("character literal mismatch at U+" + Integer.toHexString(expected));
                }
                expected++;
            }
        }
    }

    /**
     * Invokes all generated string-array chunks in declaration order.
     *
     * @param lookup the hidden-class lookup
     * @param probe the hidden class
     * @param prefix generated method-name prefix
     * @param length total expected element count
     * @return all returned strings in order
     * @throws Throwable if method-handle lookup or invocation fails
     */
    @NotNull
    private static List<String> invokeStringChunks(@NotNull final MethodHandles.Lookup lookup,
                                                   @NotNull final Class<?> probe,
                                                   @NotNull final String prefix,
                                                   final int length) throws Throwable {
        final List<String> result = new ArrayList<>(length);
        for (int start = 0, method = 0; start < length; start += ORACLE_CHUNK, method++) {
            final String[] chunk = (String[]) lookup.findStatic(
                    probe, prefix + method, MethodType.methodType(String[].class)).invokeExact();
            result.addAll(List.of(chunk));
        }
        return result;
    }

    /**
     * Invokes all generated integer-array chunks in declaration order.
     *
     * @param lookup the hidden-class lookup
     * @param probe the hidden class
     * @param prefix generated method-name prefix
     * @param length total expected element count
     * @return all returned values in order
     * @throws Throwable if method-handle lookup or invocation fails
     */
    private static int @NotNull [] invokeIntChunks(@NotNull final MethodHandles.Lookup lookup,
                                                   @NotNull final Class<?> probe,
                                                   @NotNull final String prefix,
                                                   final int length) throws Throwable {
        final int[] result = new int[length];
        for (int start = 0, method = 0; start < length; start += ORACLE_CHUNK, method++) {
            final int[] chunk = (int[]) lookup.findStatic(
                    probe, prefix + method, MethodType.methodType(int[].class)).invokeExact();
            System.arraycopy(chunk, 0, result, start, chunk.length);
        }
        return result;
    }

    /**
     * Invokes all generated long-array chunks in declaration order.
     *
     * @param lookup the hidden-class lookup
     * @param probe the hidden class
     * @param prefix generated method-name prefix
     * @param length total expected element count
     * @return all returned values in order
     * @throws Throwable if method-handle lookup or invocation fails
     */
    private static long @NotNull [] invokeLongChunks(@NotNull final MethodHandles.Lookup lookup,
                                                     @NotNull final Class<?> probe,
                                                     @NotNull final String prefix,
                                                     final int length) throws Throwable {
        final long[] result = new long[length];
        for (int start = 0, method = 0; start < length; start += ORACLE_CHUNK, method++) {
            final long[] chunk = (long[]) lookup.findStatic(
                    probe, prefix + method, MethodType.methodType(long[].class)).invokeExact();
            System.arraycopy(chunk, 0, result, start, chunk.length);
        }
        return result;
    }

    /**
     * Creates oversized and boundary values for split-expression evaluation.
     *
     * @return deterministic values covering unit, byte and surrogate-pair limits
     */
    @NotNull
    private static List<String> expressionValues() {
        return List.of(
                "a".repeat(65_535),
                "\u0000".repeat(32_768),
                "é".repeat(70_000),
                "😀".repeat(21_845),
                "x".repeat(65_534));
    }

    /**
     * Creates integral edge cases followed by 1,000 deterministic random values.
     *
     * @param random the deterministic source
     * @return the edge cases and random integer values
     */
    private static int @NotNull [] integerValues(@NotNull final SplittableRandom random) {
        final int[] values = new int[RANDOM_INTEGRAL_SAMPLES + 4];
        values[0] = Integer.MIN_VALUE;
        values[1] = Integer.MAX_VALUE;
        values[2] = 0;
        values[3] = -1;
        for (int index = 4; index < values.length; index++) {
            values[index] = random.nextInt();
        }
        return values;
    }

    /**
     * Creates integral edge cases followed by 1,000 deterministic random values.
     *
     * @param random the deterministic source
     * @return the edge cases and random long values
     */
    private static long @NotNull [] longValues(@NotNull final SplittableRandom random) {
        final long[] values = new long[RANDOM_INTEGRAL_SAMPLES + 4];
        values[0] = Long.MIN_VALUE;
        values[1] = Long.MAX_VALUE;
        values[2] = 0;
        values[3] = -1;
        for (int index = 4; index < values.length; index++) {
            values[index] = random.nextLong();
        }
        return values;
    }

    /**
     * Creates binary64 edge cases and 3,000 random patterns, exactly one third of them subnormal.
     *
     * @param random the deterministic source
     * @return the edge cases and random binary64 patterns
     */
    private static long @NotNull [] doublePatterns(@NotNull final SplittableRandom random) {
        final long[] values = new long[RANDOM_FLOATING_SAMPLES + 8];
        values[0] = 0;
        values[1] = Long.MIN_VALUE;
        values[2] = 0x7FF0000000000000L;
        values[3] = 0xFFF0000000000000L;
        values[4] = 0x7FF8000000000000L;
        values[5] = 0x7FF8000000000001L;
        values[6] = 0xFFF8000000000001L;
        values[7] = 0x7FF0000000000001L;
        for (int sample = 0; sample < RANDOM_FLOATING_SAMPLES; sample++) {
            final long randomBits = random.nextLong();
            if (sample % 3 == 0) {
                long mantissa = randomBits & 0xFFFFFFFFFFFFFL;
                if (mantissa == 0) {
                    mantissa = 1;
                }
                values[sample + 8] = (randomBits & Long.MIN_VALUE) | mantissa;
            } else {
                values[sample + 8] = randomBits;
            }
        }
        return values;
    }

    /**
     * Creates binary32 edge cases and 3,000 random patterns, exactly one third of them subnormal.
     *
     * @param random the deterministic source
     * @return the edge cases and random binary32 patterns
     */
    private static int @NotNull [] floatPatterns(@NotNull final SplittableRandom random) {
        final int[] values = new int[RANDOM_FLOATING_SAMPLES + 8];
        values[0] = 0;
        values[1] = Integer.MIN_VALUE;
        values[2] = 0x7F800000;
        values[3] = 0xFF800000;
        values[4] = 0x7FC00000;
        values[5] = 0x7FC00001;
        values[6] = 0xFFC00001;
        values[7] = 0x7F800001;
        for (int sample = 0; sample < RANDOM_FLOATING_SAMPLES; sample++) {
            final int randomBits = random.nextInt();
            if (sample % 3 == 0) {
                int mantissa = randomBits & 0x7FFFFF;
                if (mantissa == 0) {
                    mantissa = 1;
                }
                values[sample + 8] = (randomBits & Integer.MIN_VALUE) | mantissa;
            } else {
                values[sample + 8] = randomBits;
            }
        }
        return values;
    }

    /**
     * Creates an arbitrary UTF-16 string biased toward lexical hazards and malformed surrogate shapes.
     *
     * @param random the deterministic source
     * @param length exact UTF-16 length
     * @return a string of the requested length
     */
    @NotNull
    private static String randomUtf16String(@NotNull final SplittableRandom random, final int length) {
        final StringBuilder value = new StringBuilder(length);
        while (value.length() < length) {
            switch (random.nextInt(8)) {
                case 0 -> value.append((char) random.nextInt(0x20, 0x7F));
                case 1 -> value.append((char) random.nextInt(0x20));
                case 2 -> value.append('\\');
                case 3 -> value.append('u');
                case 4 -> value.append((char) random.nextInt(0xD800, 0xDC00));
                case 5 -> value.append((char) random.nextInt(0xDC00, 0xE000));
                case 6 -> {
                    if (value.length() + 1 < length) {
                        value.appendCodePoint(random.nextInt(Character.MIN_SUPPLEMENTARY_CODE_POINT,
                                Character.MAX_CODE_POINT + 1));
                    } else {
                        value.append((char) random.nextInt(Character.MAX_VALUE + 1));
                    }
                }
                default -> value.append((char) random.nextInt(Character.MAX_VALUE + 1));
            }
        }
        return value.toString();
    }

    /**
     * Creates every reserved name plus 2,000 unique guest names biased toward escapes and reserved fragments.
     *
     * @param random the deterministic source
     * @return all reserved names followed by the unique random names
     */
    @NotNull
    private static List<String> randomNames(@NotNull final SplittableRandom random) {
        final List<String> names = new ArrayList<>(RESERVED_NAMES);
        final String alphabet = "$ 2classrecordvarπ\u0000​\uD800";
        for (int sample = 0; sample < 2_000; sample++) {
            final StringBuilder name = new StringBuilder();
            final int length = random.nextInt(12);
            for (int index = 0; index < length; index++) {
                name.append(alphabet.charAt(random.nextInt(alphabet.length())));
            }
            name.append('#').append(sample);
            names.add(name.toString());
        }
        return names;
    }

    /**
     * Computes Java subtraction results independently from source spelling.
     *
     * @param values original values
     * @return {@code 0 - value} for each input
     */
    private static int @NotNull [] subtracted(@NotNull final int @NotNull [] values) {
        final int[] result = new int[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = -values[index];
        }
        return result;
    }

    /**
     * Computes Java long subtraction results independently from source spelling.
     *
     * @param values original values
     * @return {@code 0L - value} for each input
     */
    private static long @NotNull [] subtracted(@NotNull final long @NotNull [] values) {
        final long[] result = new long[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = -values[index];
        }
        return result;
    }
}

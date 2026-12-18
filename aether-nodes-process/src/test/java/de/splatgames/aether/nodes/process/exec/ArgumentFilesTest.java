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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies literal argument-file forms and round trips through independent tokenizer ports.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ArgumentFilesTest {

    /**
     * Valid argument characters covering every writer escape and retained metacharacter.
     */
    @NotNull
    private static final String ARGUMENT_ALPHABET = "ab \\\"'$`\t\r\n\f\u000B#@😀";

    @Test
    @DisplayName("GNU response files quote and escape the pinned argument list")
    void writesGnuLiteral() {
        final String actual = ArgumentFiles.gnuResponseFile(List.of(
                "-o", "a b", "q\"t", "back\\slash\\", "it's$HOME`x`", "nl\nline"));
        assertThat(actual).isEqualTo("\"-o\"\n"
                + "\"a b\"\n"
                + "\"q\\\"t\"\n"
                + "\"back\\\\slash\\\\\"\n"
                + "\"it's$HOME`x`\"\n"
                + "\"nl\nline\"\n");
    }

    @Test
    @DisplayName("Java argument files match the worker launcher's pinned bytes")
    void writesJavaLiteral() {
        final String actual = ArgumentFiles.javaArgumentFile(List.of(
                "-cp", "/a b/c'd\"e", "x\\y", "a\nb", "", "ü"));
        assertThat(actual).isEqualTo("\"-cp\"\n"
                + "\"/a b/c'd\\\"e\"\n"
                + "\"x\\\\y\"\n"
                + "\"a\\nb\"\n"
                + "\"\"\n"
                + "\"ü\"\n");
    }

    @Test
    @DisplayName("GNU writer rejects tokenizer traps and invalid text by index without values")
    void rejectsInvalidGnuArguments() {
        final List<String> nullElement = new ArrayList<>();
        nullElement.add(null);
        assertAll(
                () -> assertThat(ArgumentFiles.gnuResponseFile(List.of())).isEmpty(),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArgumentFiles.gnuResponseFile(List.of("ok", "")))
                        .withMessageContaining("argument 1").withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArgumentFiles.gnuResponseFile(List.of("ok", "@secret-file")))
                        .withMessageContaining("argument 1").withMessageContaining("nested response file")
                        .withMessageNotContaining("secret-file"),
                () -> assertThat(ArgumentFiles.gnuResponseFile(List.of("a@b"))).isEqualTo("\"a@b\"\n"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArgumentFiles.gnuResponseFile(List.of("secret\0value")))
                        .withMessage("argument 0 contains NUL").withMessageNotContaining("secret"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArgumentFiles.gnuResponseFile(List.of("secret\uD800value")))
                        .withMessage("argument 0 contains an unpaired surrogate")
                        .withMessageNotContaining("secret"),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFiles.gnuResponseFile(null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFiles.gnuResponseFile(nullElement))
                        .withMessage("arguments contains null"));
    }

    @Test
    @DisplayName("Java writer keeps every launcher-sensitive token literal")
    void writesJavaEdgeCases() {
        final List<String> arguments = List.of(
                "", "#x", "@y", "\\", "x\\", "line\nfeed", "carriage\rreturn", "\t", "\f", "\u000B",
                "'", "\"");
        final String text = ArgumentFiles.javaArgumentFile(arguments);
        assertAll(
                () -> assertThat(text).isEqualTo("\"\"\n"
                        + "\"#x\"\n"
                        + "\"@y\"\n"
                        + "\"\\\\\"\n"
                        + "\"x\\\\\"\n"
                        + "\"line\\nfeed\"\n"
                        + "\"carriage\\rreturn\"\n"
                        + "\"\t\"\n"
                        + "\"\f\"\n"
                        + "\"\u000B\"\n"
                        + "\"'\"\n"
                        + "\"\\\"\"\n"),
                () -> assertThat(ReferenceTokenizers.javaLauncher(text)).isEqualTo(arguments));
    }

    @Test
    @DisplayName("Java writer rejects NUL and unpaired surrogates but accepts an empty list")
    void rejectsInvalidJavaArguments() {
        final List<String> nullElement = new ArrayList<>();
        nullElement.add(null);
        assertAll(
                () -> assertThat(ArgumentFiles.javaArgumentFile(List.of())).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFiles.javaArgumentFile(null))
                        .withMessage("arguments"),
                () -> assertThatNullPointerException().isThrownBy(() -> ArgumentFiles.javaArgumentFile(nullElement))
                        .withMessage("arguments contains null"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArgumentFiles.javaArgumentFile(List.of("ok", "secret\0value")))
                        .withMessage("argument 1 contains NUL").withMessageNotContaining("secret"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ArgumentFiles.javaArgumentFile(List.of("ok", "secret\uDC00value")))
                        .withMessage("argument 1 contains an unpaired surrogate")
                        .withMessageNotContaining("secret"));
    }

    @Test
    @DisplayName("writers round-trip ten thousand deterministic lists through every target tokenizer")
    void roundTripsThroughReferenceTokenizers() {
        final Random random = new Random(0xA26F_11E5L);
        for (int iteration = 0; iteration < 10_000; iteration++) {
            final int count = random.nextInt(7);
            final List<String> javaArguments = new ArrayList<>(count);
            final List<String> gnuArguments = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                final String argument = randomArgument(random, false);
                javaArguments.add(argument);
                gnuArguments.add(argument.isEmpty() || argument.charAt(0) == '@' ? "x" + argument : argument);
            }
            final String gnu = ArgumentFiles.gnuResponseFile(gnuArguments);
            final String java = ArgumentFiles.javaArgumentFile(javaArguments);
            final int caseIndex = iteration;
            assertAll(
                    () -> assertThat(ReferenceTokenizers.llvmGnu(gnu))
                            .as("LLVM iteration %s", caseIndex).isEqualTo(gnuArguments),
                    () -> assertThat(ReferenceTokenizers.libibertyGcc12(gnu))
                            .as("GCC 12 iteration %s", caseIndex).isEqualTo(gnuArguments),
                    () -> assertThat(ReferenceTokenizers.libibertyCurrent(gnu))
                            .as("current libiberty iteration %s", caseIndex).isEqualTo(gnuArguments),
                    () -> assertThat(ReferenceTokenizers.javaLauncher(java))
                            .as("Java iteration %s", caseIndex).isEqualTo(javaArguments));
        }
    }

    @Test
    @DisplayName("reference tokenizer ports reproduce the observed lossy edge cases")
    void tokenizerPortsReproduceObservedEdges() {
        assertAll(
                () -> assertThat(ReferenceTokenizers.llvmGnu("\"\"")).isEmpty(),
                () -> assertThat(ReferenceTokenizers.libibertyGcc12("\"\"")).containsExactly(""),
                () -> assertThat(ReferenceTokenizers.libibertyCurrent("\"\"")).containsExactly(""),
                () -> assertThat(ReferenceTokenizers.llvmGnu("\"nl\nline\""))
                        .containsExactly("nl\nline"),
                () -> assertThat(ReferenceTokenizers.javaLauncher("a#b\n")).isEmpty(),
                () -> assertThat(ReferenceTokenizers.javaLauncher("\"x\\")).isEmpty(),
                () -> assertThat(ReferenceTokenizers.javaLauncher("\"@x\" @y \"@@z\""))
                        .containsExactly("@x", "@y", "@@z"),
                () -> assertThat(ReferenceTokenizers.javaLauncher("\"open"))
                        .containsExactly("open"),
                () -> assertThat(ReferenceTokenizers.libibertyGcc12("\"a\\q\""))
                        .containsExactly("aq"),
                () -> assertThat(ReferenceTokenizers.libibertyCurrent("\"a\\q\""))
                        .containsExactly("a\\q"));
    }

    /**
     * Generates one well-formed bounded argument.
     *
     * @param random seeded source
     * @param nonEmpty whether at least one character is required
     * @return generated argument without NUL or unpaired surrogates
     */
    @NotNull
    private static String randomArgument(@NotNull final Random random, final boolean nonEmpty) {
        final int length = nonEmpty ? 1 + random.nextInt(8) : random.nextInt(9);
        final StringBuilder result = new StringBuilder(length);
        int offset = 0;
        while (offset < length) {
            final int alphabetOffset = random.nextInt(ARGUMENT_ALPHABET.length());
            final char character = ARGUMENT_ALPHABET.charAt(alphabetOffset);
            if (Character.isHighSurrogate(character) && alphabetOffset + 1 < ARGUMENT_ALPHABET.length()
                    && Character.isLowSurrogate(ARGUMENT_ALPHABET.charAt(alphabetOffset + 1))) {
                result.append(character).append(ARGUMENT_ALPHABET.charAt(alphabetOffset + 1));
            } else if (!Character.isSurrogate(character)) {
                result.append(character);
            }
            offset++;
        }
        return result.toString();
    }
}

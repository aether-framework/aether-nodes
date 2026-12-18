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

package de.splatgames.aether.nodes.format.cst;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.format.comment.CommentTestLanguage;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes formatter totality, verification and verbatim-region preservation over a small language alphabet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FormatterFuzzTest {

    /**
     * Maximum raw input bytes expanded by one fuzz invocation.
     */
    private static final int MAX_BYTES = 4_096;

    /**
     * Shared verified test formatter.
     */
    @NotNull
    private static final Formatter FORMATTER = Formatter.create(
            new TestFormatter(),
            FormatOptions.builder(CommentTestLanguage.comments())
                    .verifyWith(CommentTestLanguage::parse)
                    .build());

    @FuzzTest
    @DisplayName("generated source always formats and clean trees retain comments and tokens exactly once")
    void formattingNeverThrows(@NotNull final byte[] data) {
        final String input = decode(data);
        final SyntaxTree tree = CommentTestLanguage.parse(input);
        final FormatResult result = FORMATTER.format(tree);

        for (final SyntaxNode child : tree.root().children()) {
            if (child.containsError()) {
                assertThat(result.text()).contains(child.text());
            }
        }
        if (!tree.root().containsError()) {
            assertThat(result.problems().stream().map(problem -> problem.code().id()).toList())
                    .doesNotContain("AN0901", "AN0902", "AN0904", "AN0905");
        }
    }

    @Test
    @DisplayName("the fuzz formatter verifies clean incomplete lists and own-line operand comments")
    void verifiesCleanRecoveryShapes() {
        final SyntaxTree missingBracket = CommentTestLanguage.parse("a=[a,1");
        final SyntaxTree commentedOperand = CommentTestLanguage.parse("a=1+\n/*c*/#c\n#c\n1");
        final FormatResult listResult = FORMATTER.format(missingBracket);
        final FormatResult commentResult = FORMATTER.format(commentedOperand);

        assertAll(
                () -> assertThat(missingBracket.root().containsError()).isFalse(),
                () -> assertThat(codes(listResult)).doesNotContain("AN0904", "AN0905"),
                () -> assertThat(commentedOperand.root().containsError()).isFalse(),
                () -> assertThat(codes(commentResult)).doesNotContain("AN0904", "AN0905"));
    }

    @Test
    @DisplayName("committed seeds cover an error node, comments and a bracketed list")
    void committedSeedsReachTheirShapes() throws IOException {
        final String error = decode(seed("error-node"));
        final String comments = decode(seed("comments"));
        final String list = decode(seed("list"));
        final String missingBracket = decode(seed("missing-bracket"));
        final FormatResult result = FORMATTER.format(CommentTestLanguage.parse(missingBracket));

        assertAll(
                () -> assertThat(error).isEqualTo("=a"),
                () -> assertThat(CommentTestLanguage.parse(error).root().containsError()).isTrue(),
                () -> assertThat(comments).isEqualTo("#c\na=1/*c*/"),
                () -> assertThat(list).isEqualTo("a=[1,1]"),
                () -> assertThat(missingBracket).isEqualTo("a=[1"),
                () -> assertThat(result.problems().stream().map(problem -> problem.code().id()).toList())
                        .doesNotContain("AN0905"));
    }

    /**
     * Maps fuzz bytes to bounded source fragments.
     *
     * @param data raw fuzz input
     * @return generated source text
     */
    @NotNull
    private static String decode(@NotNull final byte[] data) {
        Objects.requireNonNull(data, "data");
        final int length = Math.min(data.length, MAX_BYTES);
        final StringBuilder text = new StringBuilder(length);
        for (int index = 0; index < length; index++) {
            text.append(switch (Byte.toUnsignedInt(data[index]) % 11) {
                case 0 -> "a";
                case 1 -> "1";
                case 2 -> "=";
                case 3 -> "+";
                case 4 -> ",";
                case 5 -> "[";
                case 6 -> "]";
                case 7 -> "#c\n";
                case 8 -> "/*c*/";
                case 9 -> " ";
                default -> "\n";
            });
        }
        return text.toString();
    }

    /**
     * Loads one seed beside the fuzz target without a Jazzer driver implementation.
     *
     * @param name seed resource name
     * @return exact seed bytes
     * @throws IOException if the committed resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "FormatterFuzzTestInputs/formattingNeverThrows/" + name;
        try (final InputStream input = Objects.requireNonNull(
                FormatterFuzzTest.class.getResourceAsStream(path), path)) {
            return input.readAllBytes();
        }
    }

    /**
     * Returns format problem identifiers in their established result order.
     *
     * @param result completed formatting result
     * @return problem identifiers
     */
    @NotNull
    private static List<String> codes(@NotNull final FormatResult result) {
        return result.problems().stream().map(problem -> problem.code().id()).toList();
    }
}

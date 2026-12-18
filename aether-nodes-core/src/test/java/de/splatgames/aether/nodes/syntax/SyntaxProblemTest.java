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

package de.splatgames.aether.nodes.syntax;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-problem validation, value semantics and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SyntaxProblemTest {

    @Test
    @DisplayName("rejects each null component by its record component name")
    void rejectsNullComponents() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SyntaxProblem(null, TextRange.empty(0), "message"))
                        .withMessage("code"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SyntaxProblem(SyntaxCodes.LOSSLESS_MISMATCH, null, "message"))
                        .withMessage("range"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new SyntaxProblem(
                                SyntaxCodes.LOSSLESS_MISMATCH, TextRange.empty(0), null))
                        .withMessage("message"));
    }

    @Test
    @DisplayName("rejects a blank rendered message")
    void rejectsBlankMessage() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SyntaxProblem(SyntaxCodes.LOSSLESS_MISMATCH, TextRange.empty(0), " \t"))
                .withMessage("message must not be blank");
    }

    @Test
    @DisplayName("compares every component and renders a literal one-line form")
    void hasStructuralValueSemantics() {
        final SyntaxProblem first = new SyntaxProblem(
                SyntaxCodes.LOSSLESS_MISMATCH, TextRange.of(2, 4), "first message");
        final SyntaxProblem same = new SyntaxProblem(
                SyntaxCodes.LOSSLESS_MISMATCH, TextRange.of(2, 4), "first message");
        final SyntaxProblem other = new SyntaxProblem(
                SyntaxCodes.LOSSLESS_MISMATCH, TextRange.of(2, 4), "second message");

        assertAll(
                () -> assertThat(first).isEqualTo(same).hasSameHashCodeAs(same),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(first.toString()).isEqualTo("AN0301@2..4 first message"));
    }

    @Test
    @DisplayName("different messages keep same-code same-range problem hashes distributed")
    void hashesDifferingMessagesApart() {
        final List<Integer> hashes = new ArrayList<>();
        for (int index = 0; index < 64; index++) {
            final SyntaxProblem problem = new SyntaxProblem(
                    SyntaxCodes.LOSSLESS_MISMATCH, TextRange.empty(0), "message " + index);
            if (!hashes.contains(problem.hashCode())) {
                hashes.add(problem.hashCode());
            }
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(60);
    }
}

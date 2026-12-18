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

package de.splatgames.aether.nodes.combinator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies definition-exception ordering, bounded messages and serialization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GrammarDefinitionExceptionTest {

    @Test
    @DisplayName("one problem is the complete exception message")
    void formatsOneProblem() {
        final GrammarDefinitionException failure = new GrammarDefinitionException(List.of("reference r is never set"));

        assertAll(
                () -> assertThat(failure.getMessage()).isEqualTo("reference r is never set"),
                () -> assertThat(failure.problems()).containsExactly("reference r is never set"));
    }

    @Test
    @DisplayName("many problems list the first eight and summarize the remainder")
    void boundsManyProblemMessage() {
        final List<String> problems = new ArrayList<>();
        for (int index = 1; index <= 9; index++) {
            problems.add("p" + index);
        }

        final GrammarDefinitionException failure = new GrammarDefinitionException(problems);

        assertAll(
                () -> assertThat(failure.getMessage())
                        .isEqualTo("9 grammar problems: p1; p2; p3; p4; p5; p6; p7; p8; and 1 more"),
                () -> assertThat(failure.problems()).containsExactly(
                        "p1", "p2", "p3", "p4", "p5", "p6", "p7", "p8", "p9"),
                () -> assertThatThrownBy(() -> failure.problems().add("p10"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("constructor rejects empty, null and null-containing problem lists")
    @SuppressWarnings("DataFlowIssue")
    void validatesProblems() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new GrammarDefinitionException(null))
                        .withMessage("problems"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> new GrammarDefinitionException(List.of()))
                        .withMessage("grammar problems must not be empty"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new GrammarDefinitionException(java.util.Arrays.asList("p1", null)))
                        .withMessage("problems[1]"));
    }

    @Test
    @DisplayName("Java serialization preserves the immutable problem list")
    void serializesProblems() throws Exception {
        final GrammarDefinitionException original = new GrammarDefinitionException(List.of("p1", "p2"));
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(original);
        }

        final GrammarDefinitionException copy;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = (GrammarDefinitionException) input.readObject();
        }

        assertAll(
                () -> assertThat(copy.getMessage()).isEqualTo("2 grammar problems: p1; p2"),
                () -> assertThat(copy.problems()).containsExactly("p1", "p2"));
    }
}

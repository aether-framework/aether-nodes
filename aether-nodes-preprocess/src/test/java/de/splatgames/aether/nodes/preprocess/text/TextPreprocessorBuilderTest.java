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

package de.splatgames.aether.nodes.preprocess.text;

import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies text-preprocessor builder defaults, validation, and snapshot independence.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TextPreprocessorBuilderTest {

    @Test
    @DisplayName("builder defaults preserve text and use error full textual policies")
    void appliesDocumentedDefaults() {
        final TextFixtures.Run plain = TextFixtures.run(
                TextPreprocessor.builder().build(), "${X}\n", Map.of());
        final TextPreprocessor substituting = TextPreprocessor.builder()
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextFixtures.Run unknown = TextFixtures.run(substituting, "${X}\n", Map.of());
        final TextPreprocessor full = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextFixtures.Run expanded = TextFixtures.run(full, "@define X x\n${X}\n", Map.of());
        final TextPreprocessor textual = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("define", TextDirectives.define())
                .directive("include", TextDirectives.include())
                .substitution(SubstitutionSyntax.delimited("${", "}"))
                .build();
        final TextFixtures.Run included = TextFixtures.run(
                textual,
                "@include \"a.cfg\"\n${X}\n",
                Map.of("/a.cfg", "@define X 1\n"));

        assertAll(
                () -> assertThat(plain.result().text().asString()).isEqualTo("${X}\n"),
                () -> assertThat(TextFixtures.codeIds(plain.diagnostics())).isEmpty(),
                () -> assertThat(TextFixtures.codeIds(unknown.diagnostics())).containsExactly("AN0448"),
                () -> assertThat(expanded.root().map().size()).isEqualTo(3),
                () -> assertThat(included.result().macros().find("X")).isNotNull(),
                () -> assertThat(TextFixtures.codeIds(included.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("handlers and conditionals require directive syntax")
    void requiresDirectiveSyntax() {
        assertThatIllegalStateException()
                .isThrownBy(() -> TextPreprocessor.builder()
                        .directive("x", (context, line) -> DirectiveOutcome.done())
                        .build())
                .withMessage("directive handlers require a directive syntax");
        assertThatIllegalStateException()
                .isThrownBy(() -> TextPreprocessor.builder()
                        .conditionals(
                                ConditionalKeywords.of("if", "elif", "else", "endif"),
                                (context, line) -> Condition.of(true))
                        .build())
                .withMessage("directive handlers require a directive syntax");
    }

    @Test
    @DisplayName("directive names are validated and cannot repeat")
    void validatesDirectiveNames() {
        final TextPreprocessor.Builder builder = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("valid", (context, line) -> DirectiveOutcome.done());

        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.directive("not-valid", (context, line) -> DirectiveOutcome.done()));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> builder.directive("valid", (context, line) -> DirectiveOutcome.done()));
        assertThatNullPointerException()
                .isThrownBy(() -> builder.directive("other", null))
                .withMessage("handler");
    }

    @Test
    @DisplayName("handler and conditional names cannot collide in either call order")
    void rejectsConditionalCollisions() {
        final ConditionalKeywords keywords = ConditionalKeywords.of("if", "elif", "else", "endif");
        final TextPreprocessor.Builder handlerFirst = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("if", (context, line) -> DirectiveOutcome.done());
        final TextPreprocessor.Builder conditionalFirst = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .conditionals(keywords, (context, line) -> Condition.of(true));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> handlerFirst.conditionals(keywords, (context, line) -> Condition.of(true)));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> conditionalFirst.directive(
                        "if", (context, line) -> DirectiveOutcome.done()));
    }

    @Test
    @DisplayName("conditional keywords must match the directive-name grammar")
    void validatesConditionalNames() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ConditionalKeywords.of("if", "else if", "else", "endif"));
    }

    @Test
    @DisplayName("build snapshots handlers and leaves the builder reusable")
    void snapshotsReusableBuilder() {
        final TextPreprocessor.Builder builder = TextPreprocessor.builder()
                .directives(TextDirectiveSyntax.lineStart("@"))
                .directive("first", (context, line) -> DirectiveOutcome.done());
        final TextPreprocessor first = builder.build();
        builder.directive("second", (context, line) -> DirectiveOutcome.done());
        final TextPreprocessor second = builder.build();

        assertThat(first.toString()).contains("directives=1");
        assertThat(second.toString()).contains("directives=2");
    }
}

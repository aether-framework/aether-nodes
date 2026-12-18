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

package de.splatgames.aether.nodes.diagnostic.message;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded message-pattern parsing and exact argument binding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MessageTemplateTest {

    @Test
    @DisplayName("apostrophes are literal and escaped braces render as braces")
    void parsesLiteralSyntaxWithoutMessageFormatRules() {
        final MessageTemplate apostrophe = MessageTemplate.of("can't find {name}");
        final MessageTemplate escaped = MessageTemplate.of("{{literal}} {x}");

        assertAll(
                () -> assertThat(apostrophe.bind(Arg.text("name", "port")).toPlainString())
                        .isEqualTo("can't find port"),
                () -> assertThat(escaped.bind(Arg.text("x", "1")).toPlainString()).isEqualTo("{literal} 1"),
                () -> assertThat(escaped.pattern()).isEqualTo("{{literal}} {x}"));
    }

    @Test
    @DisplayName("placeholder names are distinct and ordered by first appearance")
    void recordsNamesAndLineBreaks() {
        final MessageTemplate template = MessageTemplate.of("{b} {a} {b}");

        assertAll(
                () -> assertThat(template.parameterNames()).containsExactly("b", "a"),
                () -> assertThatThrownBy(() -> template.parameterNames().add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(MessageTemplate.of("a\nb").hasLineBreak()).isTrue(),
                () -> assertThat(MessageTemplate.of("a\rb").hasLineBreak()).isTrue(),
                () -> assertThat(MessageTemplate.of("a b").hasLineBreak()).isFalse());
    }

    @Test
    @DisplayName("malformed placeholders and lone braces are rejected")
    void rejectsMalformedPatterns() {
        final List<String> invalid = List.of(
                "value {x", "a } b", "{}", "{1x}", "{x y}", "{" + "a".repeat(33) + "}");

        for (final String pattern : invalid) {
            assertThatIllegalArgumentException().isThrownBy(() -> MessageTemplate.of(pattern));
        }
        assertThatNullPointerException().isThrownBy(() -> MessageTemplate.of(null)).withMessage("pattern");
    }

    @Test
    @DisplayName("placeholder names accept the 32-unit boundary")
    void acceptsMaximumLengthPlaceholderName() {
        final String name = "a".repeat(32);

        assertThat(MessageTemplate.of("{" + name + "}").parameterNames()).containsExactly(name);
    }

    @Test
    @DisplayName("pattern and distinct-placeholder limits accept the boundary and reject one over")
    void enforcesPatternBounds() {
        final StringBuilder sixteen = new StringBuilder();
        for (int index = 0; index < 16; index++) {
            sixteen.append("{x").append(index).append('}');
        }
        final String seventeen = sixteen + "{last}";

        assertAll(
                () -> assertThat(MessageTemplate.of("x".repeat(4_096)).pattern()).hasSize(4_096),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> MessageTemplate.of("x".repeat(4_097))),
                () -> assertThat(MessageTemplate.of(sixteen.toString()).parameterNames()).hasSize(16),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> MessageTemplate.of(seventeen)),
                () -> assertThat(MessageTemplate.of("{x}".repeat(17)).parameterNames()).containsExactly("x"));
    }

    @Test
    @DisplayName("binding rejects missing duplicate unused and null arguments by name")
    void validatesExactBinding() {
        final MessageTemplate template = MessageTemplate.of("{a} {b}");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> template.bind(Arg.text("a", "1")))
                        .withMessageContaining("b"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> template.bind(
                                Arg.text("a", "1"), Arg.text("a", "2"), Arg.text("b", "3")))
                        .withMessageContaining("a"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> template.bind(
                                Arg.text("a", "1"), Arg.text("b", "2"), Arg.text("c", "3")))
                        .withMessageContaining("c"),
                () -> assertThatNullPointerException().isThrownBy(() -> template.bind((Arg[]) null))
                        .withMessage("args"),
                () -> assertThatNullPointerException().isThrownBy(() -> template.bind(Arg.text("a", "1"), null))
                        .withMessage("args[1]"),
                () -> assertThatNullPointerException().isThrownBy(() -> template.bind((List<Arg>) null))
                        .withMessage("args"));
    }

    @Test
    @DisplayName("templates compare and stringify by original pattern only")
    void comparesByPattern() {
        final MessageTemplate left = MessageTemplate.of("{{x}} {a}");
        final MessageTemplate equal = MessageTemplate.of("{{x}} {a}");
        final MessageTemplate different = MessageTemplate.of("{a}");

        assertAll(
                () -> assertThat(left).isEqualTo(equal).hasSameHashCodeAs(equal).isNotEqualTo(different),
                () -> assertThat(left.toString()).isEqualTo("{{x}} {a}"),
                () -> assertThat(MessageTemplate.of("").bind(new ArrayList<>()).toPlainString()).isEmpty());
    }
}

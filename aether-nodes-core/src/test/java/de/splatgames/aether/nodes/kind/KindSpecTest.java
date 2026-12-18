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

package de.splatgames.aether.nodes.kind;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-kind specification factories, validation and value semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KindSpecTest {

    @Test
    @DisplayName("all factories expose the literal category flag matrix")
    void exposesFactoryFlagMatrix() {
        final KindSpec[] specs = {
                KindSpec.token(),
                KindSpec.fixed("+"),
                KindSpec.keyword("let"),
                KindSpec.contextual("version"),
                KindSpec.trivia(),
                KindSpec.comment(),
                KindSpec.docComment(),
                KindSpec.virtual(),
                KindSpec.errorToken(),
                KindSpec.eof(),
                KindSpec.node(),
                KindSpec.errorNode()
        };
        final boolean[][] expected = {
                {true, false, false, false, false, false, false, false, false, false},
                {true, false, false, false, false, false, false, false, false, false},
                {true, false, false, false, false, false, false, false, true, false},
                {true, false, false, false, false, false, false, false, false, true},
                {true, false, true, false, false, false, false, false, false, false},
                {true, false, true, true, false, false, false, false, false, false},
                {true, false, true, true, true, false, false, false, false, false},
                {true, false, false, false, false, false, false, true, false, false},
                {true, false, false, false, false, true, false, false, false, false},
                {true, false, false, false, false, false, true, false, false, false},
                {false, true, false, false, false, false, false, false, false, false},
                {false, true, false, false, false, true, false, false, false, false}
        };

        for (int index = 0; index < specs.length; index++) {
            final KindSpec spec = specs[index];
            final boolean[] flags = {
                    spec.isToken(),
                    spec.isNode(),
                    spec.isTrivia(),
                    spec.isComment(),
                    spec.isDocComment(),
                    spec.isError(),
                    spec.isEof(),
                    spec.isVirtual(),
                    spec.isKeyword(),
                    spec.isContextual()
            };
            assertThat(flags).as("factory index %s", index).containsExactly(expected[index]);
        }
    }

    @Test
    @DisplayName("only fixed, keyword and contextual factories retain fixed text")
    void retainsFixedTextOnlyForFixedFactories() {
        assertAll(
                () -> assertThat(KindSpec.fixed("+").fixedText()).isEqualTo("+"),
                () -> assertThat(KindSpec.keyword("let").fixedText()).isEqualTo("let"),
                () -> assertThat(KindSpec.contextual("version").fixedText()).isEqualTo("version"),
                () -> assertThat(KindSpec.token().fixedText()).isNull(),
                () -> assertThat(KindSpec.trivia().fixedText()).isNull(),
                () -> assertThat(KindSpec.comment().fixedText()).isNull(),
                () -> assertThat(KindSpec.docComment().fixedText()).isNull(),
                () -> assertThat(KindSpec.virtual().fixedText()).isNull(),
                () -> assertThat(KindSpec.errorToken().fixedText()).isNull(),
                () -> assertThat(KindSpec.eof().fixedText()).isNull(),
                () -> assertThat(KindSpec.node().fixedText()).isNull(),
                () -> assertThat(KindSpec.errorNode().fixedText()).isNull());
    }

    @Test
    @DisplayName("fixed text rejects empty strings and LF or CR but accepts other UTF-16 text")
    void validatesFixedText() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> KindSpec.fixed(""))
                        .withMessage("fixed text must not be empty"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> KindSpec.keyword("a\nb"))
                        .withMessage("fixed text must not contain a line terminator"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> KindSpec.contextual("a\rb"))
                        .withMessage("fixed text must not contain a line terminator"),
                () -> assertThat(KindSpec.fixed(" ").fixedText()).isEqualTo(" "),
                () -> assertThat(KindSpec.fixed("\uD800").fixedText()).isEqualTo("\uD800"),
                () -> assertThat(KindSpec.fixed(" ").fixedText()).isEqualTo(" "));
    }

    @Test
    @DisplayName("display copies retain category and text and validate a single-line non-blank phrase")
    void validatesDisplayCopies() {
        final KindSpec base = KindSpec.keyword("let");
        final KindSpec displayed = base.withDisplay("binding keyword");

        assertAll(
                () -> assertThat(displayed.fixedText()).isEqualTo("let"),
                () -> assertThat(displayed.display()).isEqualTo("binding keyword"),
                () -> assertThat(displayed.isKeyword()).isTrue(),
                () -> assertThat(base.display()).isNull(),
                () -> assertThat(KindSpec.token().withDisplay(" ").display()).isEqualTo(" "),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> base.withDisplay(""))
                        .withMessage("display must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> base.withDisplay("  "))
                        .withMessage("display must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> base.withDisplay(" "))
                        .withMessage("display must not be blank"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> base.withDisplay("a\nb"))
                        .withMessage("display must not contain a line terminator"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> base.withDisplay("a\rb"))
                        .withMessage("display must not contain a line terminator"));
    }

    @Test
    @DisplayName("value equality includes flags, fixed text and explicit display")
    void hasStructuralValueSemantics() {
        final KindSpec first = KindSpec.keyword("a");
        final KindSpec equal = KindSpec.keyword("a");

        assertAll(
                () -> assertThat(first.equals(first)).isTrue(),
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(KindSpec.fixed("a")),
                () -> assertThat(first).isNotEqualTo(KindSpec.keyword("b")),
                () -> assertThat(first).isNotEqualTo(first.withDisplay("a")),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("a"));
    }

    @Test
    @DisplayName("summaries name the factory category and retained attributes")
    void rendersStableSummaries() {
        assertAll(
                () -> assertThat(KindSpec.keyword("let")).hasToString("KindSpec[keyword \"let\"]"),
                () -> assertThat(KindSpec.token().withDisplay("number"))
                        .hasToString("KindSpec[token display=\"number\"]"),
                () -> assertThat(KindSpec.eof()).hasToString("KindSpec[eof]"),
                () -> assertThat(KindSpec.docComment()).hasToString("KindSpec[docComment]"));
    }

    @Test
    @DisplayName("fixed-text factories and display copies reject null with parameter names")
    void rejectsNullTextAndDisplay() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSpec.fixed(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSpec.keyword(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSpec.contextual(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> KindSpec.token().withDisplay(null))
                        .withMessage("display"));
    }
}

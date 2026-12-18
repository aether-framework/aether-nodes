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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies conditional kind classification traits and keyword projection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalDirectiveTest {

    @Test
    @DisplayName("only the three opening forms report that they open groups")
    void openingTruthTableIsExact() {
        assertAll(
                () -> assertThat(ConditionalDirective.IF.opens()).isTrue(),
                () -> assertThat(ConditionalDirective.IFDEF.opens()).isTrue(),
                () -> assertThat(ConditionalDirective.IFNDEF.opens()).isTrue(),
                () -> assertThat(ConditionalDirective.ELIF.opens()).isFalse(),
                () -> assertThat(ConditionalDirective.ELIFDEF.opens()).isFalse(),
                () -> assertThat(ConditionalDirective.ELIFNDEF.opens()).isFalse(),
                () -> assertThat(ConditionalDirective.ELSE.opens()).isFalse(),
                () -> assertThat(ConditionalDirective.ENDIF.opens()).isFalse());
    }

    @Test
    @DisplayName("only the three subsequent tested forms report that they branch")
    void branchingTruthTableIsExact() {
        assertAll(
                () -> assertThat(ConditionalDirective.IF.branches()).isFalse(),
                () -> assertThat(ConditionalDirective.IFDEF.branches()).isFalse(),
                () -> assertThat(ConditionalDirective.IFNDEF.branches()).isFalse(),
                () -> assertThat(ConditionalDirective.ELIF.branches()).isTrue(),
                () -> assertThat(ConditionalDirective.ELIFDEF.branches()).isTrue(),
                () -> assertThat(ConditionalDirective.ELIFNDEF.branches()).isTrue(),
                () -> assertThat(ConditionalDirective.ELSE.branches()).isFalse(),
                () -> assertThat(ConditionalDirective.ENDIF.branches()).isFalse());
    }

    @Test
    @DisplayName("the C preset projects all eight literal spellings")
    void cPresetProjectsEveryKeyword() {
        final ConditionalKeywords keywords = ConditionalKeywords.c();

        assertAll(
                () -> assertThat(ConditionalDirective.IF.keyword(keywords)).isEqualTo("if"),
                () -> assertThat(ConditionalDirective.IFDEF.keyword(keywords)).isEqualTo("ifdef"),
                () -> assertThat(ConditionalDirective.IFNDEF.keyword(keywords)).isEqualTo("ifndef"),
                () -> assertThat(ConditionalDirective.ELIF.keyword(keywords)).isEqualTo("elif"),
                () -> assertThat(ConditionalDirective.ELIFDEF.keyword(keywords)).isEqualTo("elifdef"),
                () -> assertThat(ConditionalDirective.ELIFNDEF.keyword(keywords)).isEqualTo("elifndef"),
                () -> assertThat(ConditionalDirective.ELSE.keyword(keywords)).isEqualTo("else"),
                () -> assertThat(ConditionalDirective.ENDIF.keyword(keywords)).isEqualTo("endif"));
    }

    @Test
    @DisplayName("disabled defined forms project null while basic forms stay enabled")
    void basicPresetDisablesDefinedForms() {
        final ConditionalKeywords keywords = ConditionalKeywords.of("when", "next", "otherwise", "done");

        assertAll(
                () -> assertThat(ConditionalDirective.IF.keyword(keywords)).isEqualTo("when"),
                () -> assertThat(ConditionalDirective.ELIF.keyword(keywords)).isEqualTo("next"),
                () -> assertThat(ConditionalDirective.ELSE.keyword(keywords)).isEqualTo("otherwise"),
                () -> assertThat(ConditionalDirective.ENDIF.keyword(keywords)).isEqualTo("done"),
                () -> assertThat(ConditionalDirective.IFDEF.keyword(keywords)).isNull(),
                () -> assertThat(ConditionalDirective.IFNDEF.keyword(keywords)).isNull(),
                () -> assertThat(ConditionalDirective.ELIFDEF.keyword(keywords)).isNull(),
                () -> assertThat(ConditionalDirective.ELIFNDEF.keyword(keywords)).isNull(),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConditionalDirective.IF.keyword(null))
                        .withMessage("keywords"));
    }
}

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

package de.splatgames.aether.nodes.preprocess.directive;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies conditional keyword validation, ordering, copying, and shared presets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConditionalKeywordsTest {

    @Test
    @DisplayName("the basic factory preserves four required names in order")
    void basicFactoryPreservesNamesInOrder() {
        final ConditionalKeywords keywords = ConditionalKeywords.of("if", "elseif", "else", "end");

        assertAll(
                () -> assertThat(keywords.names()).containsExactly("if", "elseif", "else", "end"),
                () -> assertThat(keywords.ifdefName()).isNull(),
                () -> assertThat(keywords.ifndefName()).isNull(),
                () -> assertThat(keywords.elifdefName()).isNull(),
                () -> assertThat(keywords.elifndefName()).isNull(),
                () -> assertThat(keywords.hashCode()).isEqualTo(1_514_152_347));
    }

    @Test
    @DisplayName("the C preset contains all eight literal forms and is shared")
    void cPresetContainsAllFormsAndIsShared() {
        final ConditionalKeywords first = ConditionalKeywords.c();
        final ConditionalKeywords second = ConditionalKeywords.c();

        assertAll(
                () -> assertThat(first).isSameAs(second),
                () -> assertThat(first.names()).containsExactly(
                        "if", "elif", "else", "endif", "ifdef", "ifndef", "elifdef", "elifndef"),
                () -> assertThat(first.hashCode()).isEqualTo(-220_960_756));
    }

    @Test
    @DisplayName("names returns an unmodifiable list")
    void namesReturnsUnmodifiableList() {
        final List<String> names = ConditionalKeywords.c().names();

        assertThatThrownBy(() -> names.add("other"))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("defined-form copies retain required names and replace optional names")
    void definedFormCopyRetainsRequiredNames() {
        final ConditionalKeywords original = ConditionalKeywords.of("when", "otherwiseWhen", "otherwise", "done");
        final ConditionalKeywords copy = original.withDefinedForms("known", null, "alsoKnown", null);

        assertAll(
                () -> assertThat(copy).isNotSameAs(original),
                () -> assertThat(copy.names()).containsExactly(
                        "when", "otherwiseWhen", "otherwise", "done", "known", "alsoKnown"),
                () -> assertThat(original.names()).containsExactly("when", "otherwiseWhen", "otherwise", "done"));
    }

    @Test
    @DisplayName("required names reject null with the component name")
    void requiredNamesRejectNull() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConditionalKeywords.of(null, "elif", "else", "endif"))
                        .withMessage("ifName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConditionalKeywords.of("if", null, "else", "endif"))
                        .withMessage("elifName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConditionalKeywords.of("if", "elif", null, "endif"))
                        .withMessage("elseName"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> ConditionalKeywords.of("if", "elif", "else", null))
                        .withMessage("endifName"));
    }

    @Test
    @DisplayName("empty blank and control-containing names are rejected")
    void invalidLexicalNamesAreRejected() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("", "elif", "else", "endif"))
                        .withMessageContaining("ifName"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("i f", "elif", "else", "endif"))
                        .withMessageContaining("ifName"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("i\nf", "elif", "else", "endif"))
                        .withMessageContaining("ifName"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("i f", "elif", "else", "endif"))
                        .withMessageContaining("ifName"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("i\u0000f", "elif", "else", "endif"))
                        .withMessageContaining("ifName"));
    }

    @Test
    @DisplayName("duplicate required and optional names identify both components")
    void duplicateNamesIdentifyBothComponents() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("if", "if", "else", "endif"))
                        .withMessageContaining("elifName")
                        .withMessageContaining("ifName"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> ConditionalKeywords.of("if", "elif", "else", "endif")
                                .withDefinedForms("else", null, null, null))
                        .withMessageContaining("ifdefName")
                        .withMessageContaining("elseName"));
    }
}

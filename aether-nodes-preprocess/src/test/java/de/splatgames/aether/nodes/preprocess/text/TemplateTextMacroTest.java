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

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies template validation, copying, factories, and bounded rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemplateTextMacroTest {

    @Test
    @DisplayName("constructor snapshots and validates distinct parameter names")
    void copiesAndValidatesParameters() {
        final ArrayList<String> parameters = new ArrayList<>(List.of("a", "b"));
        final TemplateTextMacro macro = new TemplateTextMacro("f", parameters, "${a}", null, null);
        parameters.set(0, "changed");

        assertThat(macro.parameters()).containsExactly("a", "b");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TemplateTextMacro.of("f", List.of("a", "a"), ""));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> TemplateTextMacro.of("9f", ""));
        assertThatNullPointerException()
                .isThrownBy(() -> TemplateTextMacro.of("f", List.of("a", null), ""));
    }

    @Test
    @DisplayName("body spans must match the authoritative body length")
    void validatesBodySpanLength() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("body", "abc"));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new TemplateTextMacro("x", List.of(), "ab", unit.span(), null));
    }

    @Test
    @DisplayName("factories and string form retain stable bounded data")
    void exposesFactoriesAndBoundedString() {
        final TemplateTextMacro simple = TemplateTextMacro.of("X", "value");
        final TemplateTextMacro function = TemplateTextMacro.of("f", List.of("a", "b"), "${a}${b}");
        final ArrayList<String> manyParameters = new ArrayList<>();
        for (int index = 0; index < 17; index++) {
            manyParameters.add("p" + index);
        }
        final TemplateTextMacro bounded = TemplateTextMacro.of("n".repeat(100), manyParameters, "");

        assertAll(
                () -> assertThat(simple.parameters()).isEmpty(),
                () -> assertThat(simple.body()).isEqualTo("value"),
                () -> assertThat(simple.bodySpan()).isNull(),
                () -> assertThat(function.toString())
                        .isEqualTo("TemplateTextMacro[name=f, parameters=[a, b], body=8 chars]"),
                () -> assertThat(bounded.toString()).isEqualTo(
                        "TemplateTextMacro[name=" + "n".repeat(64)
                                + "..., parameters=[p0, p1, p2, p3, p4, p5, p6, p7, p8, p9, p10, p11, p12, p13, "
                                + "p14, p15, ...], body=0 chars]"));
    }

    @Test
    @DisplayName("record equality and hashing distinguish parameter lists")
    void hashesParameterListsApart() {
        final TemplateTextMacro one = TemplateTextMacro.of("f", List.of("a"), "x");
        final TemplateTextMacro two = TemplateTextMacro.of("f", List.of("b"), "x");

        assertAll(
                () -> assertThat(one).isNotEqualTo(two),
                () -> assertThat(one.hashCode()).isNotEqualTo(two.hashCode()));
    }
}

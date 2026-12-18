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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the stable source diagnostic declarations and explanation resources.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceCodesTest {

    @Test
    @DisplayName("declares eighteen source codes in ascending id order")
    void declaresEighteenCodesInIdOrder() {
        assertThat(Arrays.stream(SourceCodes.values()).map(SourceCodes::id)).containsExactly(
                "AN0001", "AN0002", "AN0003", "AN0004", "AN0005", "AN0006",
                "AN0010", "AN0011", "AN0012", "AN0013", "AN0014", "AN0015",
                "AN0020", "AN0021", "AN0022", "AN0023", "AN0024", "AN0025");
    }

    @Test
    @DisplayName("every source code belongs to and is accepted by the framework space")
    @SuppressWarnings("ReferenceEquality")
    void everyCodeUsesTheFrameworkSpace() {
        for (final SourceCodes code : SourceCodes.values()) {
            assertThat(code.space()).isSameAs(CodeSpace.FRAMEWORK);
            assertThat(CodeSpace.FRAMEWORK.accepts(code.id())).isTrue();
            assertThat(code.id()).matches("AN00(0[1-6]|1[0-5]|2[0-5])");
        }
    }

    @Test
    @DisplayName("only malformed-input replacement is a warning")
    void severitiesMatchTheAllocation() {
        for (final SourceCodes code : SourceCodes.values()) {
            final Severity expected = code == SourceCodes.MALFORMED_INPUT_REPLACED
                    ? Severity.WARNING
                    : Severity.ERROR;
            assertThat(code.defaultSeverity()).isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("wire rendering returns the stable id")
    void toStringReturnsTheId() {
        for (final SourceCodes code : SourceCodes.values()) {
            assertThat(code).hasToString(code.id());
        }
    }

    @Test
    @DisplayName("summaries obey the framework wording style")
    void summariesObeyTheFrameworkStyle() {
        for (final SourceCodes code : SourceCodes.values()) {
            final String summary = code.summary();
            assertThat(summary).isNotBlank().hasSizeLessThanOrEqualTo(120);
            assertThat(Character.isUpperCase(summary.charAt(0))).isFalse();
            assertThat(summary).doesNotEndWith(".");
            assertThat(summary.toLowerCase(Locale.ROOT)).doesNotContain("illegal");
        }
    }

    @Test
    @DisplayName("templates obey the framework wording style")
    void templatesObeyTheFrameworkStyle() {
        for (final SourceCodes code : SourceCodes.values()) {
            final String pattern = code.template().pattern();
            assertThat(pattern).isNotBlank();
            assertThat(Character.isUpperCase(pattern.charAt(0))).isFalse();
            assertThat(pattern).doesNotEndWith(".");
            assertThat(pattern.toLowerCase(Locale.ROOT)).doesNotContain("illegal");
        }
    }

    @Test
    @DisplayName("every source code has a message template")
    void everyCodeHasATemplate() {
        assertThat(SourceCodes.values()).allSatisfy(code -> assertThat(code.template()).isNotNull());
    }

    @Test
    @DisplayName("source codes are active and are not lint declarations")
    void sourceCodesAreActiveAndNotLints() {
        assertThat(SourceCodes.values()).allSatisfy(code -> {
            assertThat(code.retired()).isFalse();
            assertThat(code.lint()).isNull();
        });
    }

    @Test
    @DisplayName("template parameter names match the conversion contract")
    void templateParametersAreTheDocumentedNames() {
        final List<List<String>> expected = List.of(
                List.of("name", "reason"),
                List.of("name", "reason"),
                List.of("name", "offset", "reason"),
                List.of("name", "offset", "reason"),
                List.of("name", "charset"),
                List.of("name", "reason"),
                List.of("limit"),
                List.of("actual", "limit"),
                List.of("actual", "limit"),
                List.of("limit"),
                List.of("limit"),
                List.of("limit"),
                List.of("request"),
                List.of("request", "reason"),
                List.of("request", "reason"),
                List.of("resource", "reason"),
                List.of("resource", "reason"),
                List.of("name", "reason"));
        final SourceCodes[] codes = SourceCodes.values();
        for (int index = 0; index < codes.length; index++) {
            assertThat(codes[index].template().parameterNames()).isEqualTo(expected.get(index));
        }
    }

    @Test
    @DisplayName("every source code ships a matching LF-only explanation")
    void everyCodeShipsItsExplanation() {
        for (final SourceCodes code : SourceCodes.values()) {
            final String explanation = Objects.requireNonNull(code.space().explanation(code));
            assertThat(explanation.lines().findFirst()).contains("# " + code.id());
            assertThat(explanation).doesNotContain("\r");
        }
    }
}

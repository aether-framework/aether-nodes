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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies conversion of source-lineage limits at the level-one boundary.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageLimitsTest {

    @Test
    @DisplayName("unit length exactly at the configured limit parses normally")
    void acceptsUnitAtLimit() {
        final Language language = LanguageTestSupport.builder()
                .sourceLimits(SourceLimits.defaults().withMaxUnitLength(4))
                .build();

        final LanguageResult<SyntaxTree> result = language.parse("abcd");

        assertAll(
                () -> assertThat(result.valueOrThrow().text()).isEqualTo("abcd"),
                () -> assertThat(result.unit()).isNotNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.COMPLETE));
    }

    @Test
    @DisplayName("value parsing converts a unit length limit failure into AN0011")
    void convertsValueUnitLimitFailure() {
        final Language language = LanguageTestSupport.valueLanguage().toBuilder()
                .sourceLimits(SourceLimits.defaults().withMaxUnitLength(4))
                .build();

        final LanguageResult<Long> result = language.parseValue(
                "abcde", LanguageTestSupport.TinyGrammar::new, LanguageTestSupport.TinyGrammar::number);

        assertAll(
                () -> assertThat(result.diagnostics().codeIds())
                        .containsExactly(SourceCodes.SOURCE_UNIT_TOO_LONG.id()),
                () -> assertThat(result.unit()).isNull(),
                () -> assertThat(result.tokens()).isNull(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.sources().size()).isZero());
    }

    @Test
    @DisplayName("unit length one over the configured limit returns AN0011")
    void convertsUnitLimitFailure() {
        final Language language = LanguageTestSupport.builder()
                .sourceLimits(SourceLimits.defaults().withMaxUnitLength(4))
                .build();

        final LanguageResult<SyntaxTree> result = language.parse("abcde");

        assertAll(
                () -> assertThat(result.diagnostics().codeIds())
                        .containsExactly(SourceCodes.SOURCE_UNIT_TOO_LONG.id()),
                () -> assertThat(result.unit()).isNull(),
                () -> assertThat(result.tokens()).isNull(),
                () -> assertThat(result.value()).isNull(),
                () -> assertThat(result.status()).isEqualTo(InputStatus.INVALID),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.sources().size()).isZero());
    }
}

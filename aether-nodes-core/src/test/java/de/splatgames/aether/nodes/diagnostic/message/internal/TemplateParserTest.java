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

package de.splatgames.aether.nodes.diagnostic.message.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies parser segments, placeholder indexing and non-throwing rejection.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TemplateParserTest {

    @Test
    @DisplayName("parser unescapes literals and indexes repeated placeholders")
    void parsesSegmentsAndNames() {
        final TemplateParser.Parsed parsed = TemplateParser.parse("{{{b}}}:{a}:{b}");

        assertAll(
                () -> assertThat(parsed.pattern()).isEqualTo("{{{b}}}:{a}:{b}"),
                () -> assertThat(parsed.literals()).containsExactly("{", "}:", ":", ""),
                () -> assertThat(parsed.placeholderIndex()).containsExactly(0, 1, 0),
                () -> assertThat(parsed.names()).containsExactly("b", "a"));
    }

    @Test
    @DisplayName("throwing and non-throwing entry points reject the same malformed patterns")
    void rejectsMalformedPatterns() {
        assertAll(
                () -> assertThat(TemplateParser.tryParse("{x")).isNull(),
                () -> assertThat(TemplateParser.tryParse("a } b")).isNull(),
                () -> assertThat(TemplateParser.tryParse("{1x}")).isNull(),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> TemplateParser.parse("{1x}"))
                        .withMessageContaining("index 1"),
                () -> assertThatNullPointerException().isThrownBy(() -> TemplateParser.tryParse(null))
                        .withMessage("pattern"));
    }
}

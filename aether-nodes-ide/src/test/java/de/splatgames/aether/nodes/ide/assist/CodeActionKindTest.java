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

package de.splatgames.aether.nodes.ide.assist;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies names, containment and order of code action kinds.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class CodeActionKindTest {

    @Test
    @DisplayName("the constants carry the names that the protocol predefines")
    void namesConstants() {
        assertThat(List.of(CodeActionKind.QUICK_FIX, CodeActionKind.REFACTOR, CodeActionKind.REFACTOR_EXTRACT,
                CodeActionKind.REFACTOR_INLINE, CodeActionKind.REFACTOR_REWRITE, CodeActionKind.SOURCE,
                CodeActionKind.SOURCE_ORGANIZE_IMPORTS, CodeActionKind.SOURCE_FIX_ALL))
                .extracting(CodeActionKind::value)
                .containsExactly("quickfix", "refactor", "refactor.extract", "refactor.inline", "refactor.rewrite",
                        "source", "source.organizeImports", "source.fixAll");
    }

    @ParameterizedTest(name = "{0} contains {1}: {2}")
    @CsvSource({
            "quickfix, quickfix, true", "quickfix, quickfix.imports.add, true", "quickfix, quickfixes, false",
            "quickfix.imports, quickfix, false", "source, source.fixAll, true", "source.fixAll, source, false",
            "source, sources.x, false", "refactor.extract, refactor.extractor, false"
    })
    @DisplayName("containment counts whole segments")
    void containsBySegment(@NotNull final String outer, @NotNull final String inner, final boolean expected) {
        assertThat(CodeActionKind.of(outer).contains(CodeActionKind.of(inner))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"", ".", ".a", "a.", "a..b", " a", "a b", "a\tb", "a.\u00a0"})
    @DisplayName("rejects empty names, empty segments and white space")
    void rejectsInvalidNames(@NotNull final String value) {
        assertThatIllegalArgumentException().isThrownBy(() -> CodeActionKind.of(value));
    }

    @Test
    @DisplayName("kinds of the same name are equal, and the order is that of the names")
    void comparesByName() {
        assertThat(CodeActionKind.of("source.fixAll")).isEqualTo(CodeActionKind.SOURCE_FIX_ALL)
                .hasSameHashCodeAs(CodeActionKind.SOURCE_FIX_ALL)
                .isNotEqualTo(CodeActionKind.SOURCE)
                .hasToString("source.fixAll");
        assertThat(Stream.of("source", "quickfix.a", "quickfix").map(CodeActionKind::of).sorted())
                .extracting(CodeActionKind::value)
                .containsExactly("quickfix", "quickfix.a", "source");
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNulls() {
        assertThatNullPointerException().isThrownBy(() -> CodeActionKind.of(null)).withMessage("value");
        assertThatNullPointerException().isThrownBy(() -> CodeActionKind.SOURCE.contains(null)).withMessage("other");
        assertThatNullPointerException().isThrownBy(() -> CodeActionKind.SOURCE.compareTo(null)).withMessage("other");
    }
}

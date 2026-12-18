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

package de.splatgames.aether.nodes.emit;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable code-writer configuration values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeWriterOptionsTest {

    @Test
    @DisplayName("defaults expose four spaces LF and a 2^30 character limit")
    void exposesDefaults() {
        final CodeWriterOptions options = CodeWriterOptions.defaults();

        assertAll(
                () -> assertThat(options.indentUnit()).isEqualTo("    "),
                () -> assertThat(options.lineSeparator()).isEqualTo("\n"),
                () -> assertThat(options.maxLength()).isEqualTo(1_073_741_824),
                () -> assertThat(CodeWriterOptions.defaults()).isSameAs(options));
    }

    @Test
    @DisplayName("with methods return new values and preserve untouched fields")
    void copiesWithChanges() {
        final CodeWriterOptions defaults = CodeWriterOptions.defaults();
        final CodeWriterOptions tabs = defaults.withIndentUnit("\t");
        final CodeWriterOptions crlf = defaults.withLineSeparator("\r\n");
        final CodeWriterOptions shortOutput = defaults.withMaxLength(12);

        assertAll(
                () -> assertThat(tabs).isNotSameAs(defaults),
                () -> assertThat(tabs.indentUnit()).isEqualTo("\t"),
                () -> assertThat(tabs.lineSeparator()).isEqualTo("\n"),
                () -> assertThat(crlf.lineSeparator()).isEqualTo("\r\n"),
                () -> assertThat(shortOutput.maxLength()).isEqualTo(12),
                () -> assertThat(defaults.withIndentUnit("    ")).isEqualTo(defaults));
    }

    @Test
    @DisplayName("indentation rejects unsupported characters and excessive length")
    void rejectsInvalidIndentation() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withIndentUnit("x"))
                        .withMessageContaining("U+0078"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withIndentUnit("  \u00a0"))
                        .withMessageContaining("U+00A0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withIndentUnit(" ".repeat(257)))
                        .withMessageContaining("256"),
                () -> assertThat(CodeWriterOptions.defaults().withIndentUnit("").indentUnit()).isEmpty());
    }

    @Test
    @DisplayName("line separator and maximum length validate their closed ranges")
    void rejectsInvalidSeparatorAndLength() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withLineSeparator("\r")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withLineSeparator("\n\n")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withMaxLength(0)),
                () -> assertThat(CodeWriterOptions.defaults().withMaxLength(Integer.MAX_VALUE).maxLength())
                        .isEqualTo(Integer.MAX_VALUE));
    }

    @Test
    @DisplayName("non-null option arguments reject null by parameter name")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withIndentUnit(null))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeWriterOptions.defaults().withLineSeparator(null))
                        .withMessage("separator"));
    }

    @Test
    @DisplayName("equality hashing and text include every configured value")
    void suppliesValueSemantics() {
        final CodeWriterOptions first = CodeWriterOptions.defaults()
                .withIndentUnit("\t")
                .withLineSeparator("\r\n")
                .withMaxLength(7);
        final CodeWriterOptions equal = CodeWriterOptions.defaults()
                .withIndentUnit("\t")
                .withLineSeparator("\r\n")
                .withMaxLength(7);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(first.withMaxLength(8)),
                () -> assertThat(first.toString()).isEqualTo(
                        "CodeWriterOptions[indentUnit=\"\\t\", lineSeparator=\"\\r\\n\", maxLength=7]"));
    }

    @Test
    @DisplayName("maximum length contributes useful hash dispersion")
    void hashesDifferentMaximumLengthsApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int length = 1; length <= 1_000; length++) {
            hashes.add(CodeWriterOptions.defaults().withMaxLength(length).hashCode());
        }

        assertThat(hashes).hasSizeGreaterThanOrEqualTo(990);
    }
}

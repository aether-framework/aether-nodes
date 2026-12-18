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

package de.splatgames.aether.nodes.format;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable print-option defaults, copies, bounds, and value methods.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrintOptionsTest {

    @Test
    @DisplayName("defaults expose the shared documented setting set")
    void defaultsAreDocumentedValues() {
        final PrintOptions options = PrintOptions.defaults();
        assertAll(
                () -> assertThat(PrintOptions.defaults()).isSameAs(options),
                () -> assertThat(options.lineWidth()).isEqualTo(80),
                () -> assertThat(options.indentWidth()).isEqualTo(4),
                () -> assertThat(options.useTabs()).isFalse(),
                () -> assertThat(options.tabWidth()).isEqualTo(4),
                () -> assertThat(options.lineSeparator()).isEqualTo("\n"),
                () -> assertThat(options.columnWidth()).isSameAs(ColumnWidth.codePoints()));
    }

    @Test
    @DisplayName("every copy returns a new instance and leaves its receiver unchanged")
    void copiesAreAlwaysNew() {
        final PrintOptions defaults = PrintOptions.defaults();
        final PrintOptions changed = defaults.withLineWidth(20)
                .withIndentWidth(2)
                .withTabs(true)
                .withTabWidth(8)
                .withLineSeparator("\r\n")
                .withColumnWidth(ColumnWidth.terminal(8));

        assertAll(
                () -> assertThat(defaults.withLineWidth(80)).isNotSameAs(defaults),
                () -> assertThat(defaults.withIndentWidth(4)).isNotSameAs(defaults),
                () -> assertThat(defaults.withTabs(false)).isNotSameAs(defaults),
                () -> assertThat(defaults.withTabWidth(4)).isNotSameAs(defaults),
                () -> assertThat(defaults.withLineSeparator("\n")).isNotSameAs(defaults),
                () -> assertThat(defaults.withColumnWidth(ColumnWidth.codePoints())).isNotSameAs(defaults),
                () -> assertThat(changed.lineWidth()).isEqualTo(20),
                () -> assertThat(changed.indentWidth()).isEqualTo(2),
                () -> assertThat(changed.useTabs()).isTrue(),
                () -> assertThat(changed.tabWidth()).isEqualTo(8),
                () -> assertThat(changed.lineSeparator()).isEqualTo("\r\n"),
                () -> assertThat(changed.columnWidth()).isEqualTo(ColumnWidth.terminal(8)),
                () -> assertThat(defaults.lineWidth()).isEqualTo(80));
    }

    @Test
    @DisplayName("numeric settings accept their endpoints and reject one value beyond each endpoint")
    void numericBoundsAreClosed() {
        final PrintOptions options = PrintOptions.defaults();
        assertAll(
                () -> assertThat(options.withLineWidth(1).lineWidth()).isEqualTo(1),
                () -> assertThat(options.withLineWidth(10_000).lineWidth()).isEqualTo(10_000),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withLineWidth(0))
                        .withMessage("lineWidth must be in [1, 10000]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withLineWidth(10_001))
                        .withMessage("lineWidth must be in [1, 10000]: 10001"),
                () -> assertThat(options.withIndentWidth(0).indentWidth()).isZero(),
                () -> assertThat(options.withIndentWidth(16).indentWidth()).isEqualTo(16),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withIndentWidth(-1))
                        .withMessage("indentWidth must be in [0, 16]: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withIndentWidth(17))
                        .withMessage("indentWidth must be in [0, 16]: 17"),
                () -> assertThat(options.withTabWidth(1).tabWidth()).isEqualTo(1),
                () -> assertThat(options.withTabWidth(16).tabWidth()).isEqualTo(16),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withTabWidth(0))
                        .withMessage("tabWidth must be in [1, 16]: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withTabWidth(17))
                        .withMessage("tabWidth must be in [1, 16]: 17"));
    }

    @Test
    @DisplayName("line separators accept LF CRLF and CR only")
    void lineSeparatorsAreClosed() {
        final PrintOptions options = PrintOptions.defaults();
        assertAll(
                () -> assertThat(options.withLineSeparator("\n").lineSeparator()).isEqualTo("\n"),
                () -> assertThat(options.withLineSeparator("\r\n").lineSeparator()).isEqualTo("\r\n"),
                () -> assertThat(options.withLineSeparator("\r").lineSeparator()).isEqualTo("\r"),
                () -> assertThatNullPointerException().isThrownBy(() -> options.withLineSeparator(null))
                        .withMessage("separator"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withLineSeparator(""))
                        .withMessage("line separator must be \\n, \\r\\n or \\r"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withLineSeparator("\n\r"))
                        .withMessage("line separator must be \\n, \\r\\n or \\r"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> options.withLineSeparator(" "))
                        .withMessage("line separator must be \\n, \\r\\n or \\r"));
    }

    @Test
    @DisplayName("column width rejects null")
    void columnWidthRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> PrintOptions.defaults().withColumnWidth(null))
                .withMessage("measure");
    }

    @Test
    @DisplayName("value methods include all six settings and escape line separators")
    void valueMethodsIncludeAllSettings() {
        final PrintOptions first = PrintOptions.defaults();
        final PrintOptions equal = PrintOptions.defaults()
                .withLineWidth(80)
                .withIndentWidth(4)
                .withTabs(false)
                .withTabWidth(4)
                .withLineSeparator("\n")
                .withColumnWidth(ColumnWidth.codePoints());
        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(first.withTabs(true)),
                () -> assertThat(first.hashCode()).isNotEqualTo(first.withLineWidth(81).hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(first.withIndentWidth(3).hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(first.withTabs(true).hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(first.withTabWidth(8).hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(first.withLineSeparator("\r").hashCode()),
                () -> assertThat(first.hashCode()).isNotEqualTo(
                        first.withColumnWidth(ColumnWidth.utf16Units()).hashCode()),
                () -> assertThat(first).hasToString(
                        "PrintOptions[lineWidth=80, indentWidth=4, useTabs=false, tabWidth=4, "
                                + "lineSeparator=\\n, columnWidth=ColumnWidth.codePoints()]"),
                () -> assertThat(first.withLineSeparator("\r\n").toString())
                        .contains("lineSeparator=\\r\\n"),
                () -> assertThat(first.withLineSeparator("\r").toString())
                        .contains("lineSeparator=\\r,"));
    }
}

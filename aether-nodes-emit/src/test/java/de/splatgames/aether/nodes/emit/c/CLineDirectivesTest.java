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

package de.splatgames.aether.nodes.emit.c;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies line-number validation and exact presumed-name escaping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CLineDirectivesTest {

    @Test
    @DisplayName("directives escape quotes, backslashes, trigraphs, controls and UTF-8 bytes")
    void escapesPresumedNames() {
        assertAll(
                () -> assertThat(CLineDirectives.directive(1, "we\"ird\\name"))
                        .isEqualTo("#line 1 \"we\\\"ird\\\\name\""),
                () -> assertThat(CLineDirectives.directive(Integer.MAX_VALUE, "a?b"))
                        .isEqualTo("#line 2147483647 \"a\\?b\""),
                () -> assertThat(CLineDirectives.directive(5, "é"))
                        .isEqualTo("#line 5 \"\\303\\251\""),
                () -> assertThat(CLineDirectives.directive(5, "a\nb"))
                        .isEqualTo("#line 5 \"a\\nb\""),
                () -> assertThat(CLineDirectives.directive(3, ""))
                        .isEqualTo("#line 3 \"\""));
    }

    @Test
    @DisplayName("long escaped presumed names remain one quoted directive name")
    void keepsLongEscapedNamesInOneDirectiveLiteral() {
        final String directive = CLineDirectives.directive(17, "é".repeat(200));

        assertAll(
                () -> assertThat(directive).startsWith("#line 17 \""),
                () -> assertThat(directive).endsWith("\""),
                () -> assertThat(directive).hasSizeGreaterThan(512),
                () -> assertThat(directive).doesNotContain("\" \"", "\n", "\r"));
    }

    @Test
    @DisplayName("line zero and malformed UTF-16 are rejected")
    void rejectsInvalidInputs() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CLineDirectives.directive(0, "x"))
                        .withMessage("line must be between 1 and 2147483647, got 0"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CLineDirectives.directive(7, "abc\uD800"))
                        .withMessage("value contains a lone surrogate U+D800 at index 3"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CLineDirectives.directive(1, null))
                        .withMessage("presumedName"));
    }
}

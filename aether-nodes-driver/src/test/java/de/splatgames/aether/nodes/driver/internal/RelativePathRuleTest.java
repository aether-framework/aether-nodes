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

package de.splatgames.aether.nodes.driver.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies portable relative-path and source-root validation reasons.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RelativePathRuleTest {

    @Test
    @DisplayName("violation reports every portable path rule literally")
    void reportsPathViolations() {
        assertAll(
                () -> assertThat(RelativePathRule.violation("a/b")).isNull(),
                () -> assertThat(RelativePathRule.violation("")).isEqualTo("path is empty"),
                () -> assertThat(RelativePathRule.violation("a".repeat(4_097)))
                        .isEqualTo("more than 4096 UTF-16 units"),
                () -> assertThat(RelativePathRule.violation("/a")).isEqualTo("leading slash"),
                () -> assertThat(RelativePathRule.violation("a\\b")).isEqualTo("backslash"),
                () -> assertThat(RelativePathRule.violation("a\0b")).isEqualTo("NUL character"),
                () -> assertThat(RelativePathRule.violation("a\uD800")).isEqualTo("unpaired surrogate"),
                () -> assertThat(RelativePathRule.violation("a//b")).isEqualTo("empty segment"),
                () -> assertThat(RelativePathRule.violation("a/./b")).isEqualTo("segment ."),
                () -> assertThat(RelativePathRule.violation("a/../b")).isEqualTo("segment .."));
    }

    @Test
    @DisplayName("requireValid keeps the established exception shape")
    void keepsExceptionMessages() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> RelativePathRule.requireValid("a//b", "unit path"))
                .withMessage("unit path \"a//b\" is invalid: empty segment");
    }

    @Test
    @DisplayName("requireValidRoot distinguishes length and character failures")
    void validatesRootIds() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RelativePathRule.requireValidRoot("", "source root id"))
                        .withMessage("source root id \"\" is invalid: expected 1..128 characters"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RelativePathRule.requireValidRoot("a".repeat(129), "source root id"))
                        .withMessage("source root id \"" + "a".repeat(129)
                                + "\" is invalid: expected 1..128 characters"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> RelativePathRule.requireValidRoot("a b", "source root id"))
                        .withMessage("source root id \"a b\" is invalid: expected only ASCII letters, "
                                + "digits, '.', '_' or '-'")
        );
    }

    @Test
    @DisplayName("public validation rejects null parameters by name")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RelativePathRule.violation(null))
                        .withMessage("path"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RelativePathRule.requireValid("a", null))
                        .withMessage("what"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> RelativePathRule.requireValidRoot(null, "root"))
                        .withMessage("root"));
    }
}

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

package de.splatgames.aether.nodes.diagnostic.code;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded lint names, groups and default levels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LintInfoTest {

    @Test
    @DisplayName("valid lower-case names and optional groups are retained")
    void retainsValidMetadata() {
        final LintInfo info = new LintInfo("shadowed-key", LintLevel.WARN, "configuration");

        assertAll(
                () -> assertThat(info.name()).isEqualTo("shadowed-key"),
                () -> assertThat(info.defaultLevel()).isEqualTo(LintLevel.WARN),
                () -> assertThat(info.group()).isEqualTo("configuration"),
                () -> assertThat(new LintInfo("a", LintLevel.ALLOW, null).group()).isNull(),
                () -> assertThat(new LintInfo("a1-b2", LintLevel.DENY, null).name()).isEqualTo("a1-b2"));
    }

    @Test
    @DisplayName("invalid names groups and forbidden defaults are rejected")
    void rejectsInvalidMetadata() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LintInfo("Shadowed", LintLevel.WARN, null))
                        .withMessageContaining("Shadowed"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LintInfo("a".repeat(65), LintLevel.WARN, null))
                        .withMessageContaining("invalid lint name"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LintInfo("x", LintLevel.WARN, "x"))
                        .withMessageContaining("differ"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LintInfo("x", LintLevel.FORBID, null))
                        .withMessageContaining("never FORBID"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new LintInfo("x", LintLevel.WARN, "Bad"))
                        .withMessageContaining("invalid lint group"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LintInfo(null, LintLevel.WARN, null)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new LintInfo("x", null, null)).withMessage("defaultLevel"));
    }
}

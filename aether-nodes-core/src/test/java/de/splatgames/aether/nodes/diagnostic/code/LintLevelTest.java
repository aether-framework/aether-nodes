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

import de.splatgames.aether.nodes.diagnostic.Severity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies lint policy conversion into emitted severities.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LintLevelTest {

    @Test
    @DisplayName("lint levels map to suppression warning or error")
    void mapsSeverities() {
        assertAll(
                () -> assertThat(LintLevel.ALLOW.severity()).isNull(),
                () -> assertThat(LintLevel.WARN.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(LintLevel.DENY.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(LintLevel.FORBID.severity()).isEqualTo(Severity.ERROR));
    }
}

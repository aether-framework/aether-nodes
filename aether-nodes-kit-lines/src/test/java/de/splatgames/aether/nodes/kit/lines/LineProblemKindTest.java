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

package de.splatgames.aether.nodes.kit.lines;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the stable initial line-problem order and code mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineProblemKindTest {

    @Test
    @DisplayName("problem kinds retain their declared order and corresponding code")
    void mapsKindsToCodes() {
        assertAll(
                () -> assertThat(LineProblemKind.values()).containsExactly(
                        LineProblemKind.DANGLING_CONTINUATION,
                        LineProblemKind.WHITESPACE_AFTER_MARKER,
                        LineProblemKind.LOGICAL_LINE_TOO_LONG,
                        LineProblemKind.TOO_MANY_PIECES,
                        LineProblemKind.UNTERMINATED_SECTION,
                        LineProblemKind.TEXT_AFTER_SECTION,
                        LineProblemKind.EMPTY_SECTION_NAME,
                        LineProblemKind.EMPTY_KEY,
                        LineProblemKind.BARE_KEY,
                        LineProblemKind.CONTINUED_BARE_KEY,
                        LineProblemKind.UNTERMINATED_QUOTE,
                        LineProblemKind.UNRECOGNIZED_LINE),
                () -> assertThat(LineProblemKind.values())
                        .extracting(problem -> problem.code().id())
                        .containsExactly(
                                "AN1000", "AN1001", "AN1002", "AN1003",
                                "AN1005", "AN1006", "AN1007", "AN1008", "AN1009",
                                "AN1010", "AN1011", "AN1013"));
    }
}

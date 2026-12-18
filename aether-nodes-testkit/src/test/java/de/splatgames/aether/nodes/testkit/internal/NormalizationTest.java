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

package de.splatgames.aether.nodes.testkit.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies final-line-feed and conditional CRLF normalization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NormalizationTest {

    @Test
    @DisplayName("snapshot adds one final line feed only to non-empty unterminated text")
    void snapshotNormalizesOnlyTermination() {
        assertAll(
                () -> assertThat(Normalization.snapshot("")).isEmpty(),
                () -> assertThat(Normalization.snapshot("a")).isEqualTo("a\n"),
                () -> assertThat(Normalization.snapshot("a\n")).isEqualTo("a\n"),
                () -> assertThat(Normalization.snapshot("a\n\n")).isEqualTo("a\n\n"));
    }

    @Test
    @DisplayName("goldenExpected converts CRLF only when actual text has none")
    void goldenExpectedUsesActualConvention() {
        assertAll(
                () -> assertThat(Normalization.goldenExpected("a\r\nb\r\n", "a\nb\n"))
                        .isEqualTo("a\nb\n"),
                () -> assertThat(Normalization.goldenExpected("a\r\nb\r\n", "a\r\nb\r\n"))
                        .isEqualTo("a\r\nb\r\n"),
                () -> assertThat(Normalization.goldenExpected("a\r\r\n", "a\n"))
                        .isEqualTo("a\r\n"));
    }

    @Test
    @DisplayName("normalization rejects null text parameters")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Normalization.snapshot(null))
                        .withMessage("text"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Normalization.goldenExpected(null, ""))
                        .withMessage("fileText"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Normalization.goldenExpected("", null))
                        .withMessage("actual"));
    }
}

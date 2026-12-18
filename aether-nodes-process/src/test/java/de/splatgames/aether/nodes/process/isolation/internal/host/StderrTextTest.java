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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies boundary-safe stderr decoding and bounded note rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class StderrTextTest {

    @Test
    @DisplayName("a truncated UTF-8 tail skips only leading continuation bytes")
    void skipsLeadingContinuationBytes() {
        final byte[] complete = "€x".getBytes(StandardCharsets.UTF_8);
        final byte[] tail = Arrays.copyOfRange(complete, 1, complete.length);
        assertAll(
                () -> assertThat(StderrText.decode(tail, true)).isEqualTo("x"),
                () -> assertThat(StderrText.decode(tail, false)).isEqualTo("��x"),
                () -> assertThatNullPointerException().isThrownBy(() -> StderrText.decode(null, true))
                        .withMessage("tail"));
    }

    @Test
    @DisplayName("a stderr note keeps only the final sixty-four lines")
    void keepsLastLines() {
        final StringBuilder tail = new StringBuilder();
        for (int index = 0; index < 70; index++) {
            if (index > 0) {
                tail.append('\n');
            }
            tail.append("line-").append(index);
        }
        final String note = StderrText.note(tail.toString());
        assertThat(note)
                .startsWith("worker stderr ended with:\nline-6\n")
                .endsWith("line-69")
                .doesNotContain("line-5\n");
    }

    @Test
    @DisplayName("a stderr note keeps the final 8192 body characters")
    void keepsLastCharacters() {
        final String note = StderrText.note("x".repeat(10_000));
        assertAll(
                () -> assertThat(note).startsWith("worker stderr ended with:\n"),
                () -> assertThat(note.substring("worker stderr ended with:\n".length())).hasSize(8_192));
    }

    @Test
    @DisplayName("a stderr character cut never starts at a low surrogate")
    void preservesSurrogatePairBoundary() {
        final String body = "x😀" + "a".repeat(8_191);
        final String note = StderrText.note(body);
        final String retained = note.substring("worker stderr ended with:\n".length());
        assertAll(
                () -> assertThat(retained).hasSize(8_191),
                () -> assertThat(Character.isLowSurrogate(retained.charAt(0))).isFalse(),
                () -> assertThat(retained).isEqualTo("a".repeat(8_191)));
    }

    @Test
    @DisplayName("blank stderr produces no note")
    void omitsBlankText() {
        assertAll(
                () -> assertThat(StderrText.note("")).isEmpty(),
                () -> assertThat(StderrText.note(" \n\t")).isEmpty(),
                () -> assertThatNullPointerException().isThrownBy(() -> StderrText.note(null))
                        .withMessage("tail"));
    }
}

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

package de.splatgames.aether.nodes.process.exec;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies captured-byte invariants, decoding, omission markers, and defensive copies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CapturedTest {

    @Test
    @DisplayName("adjacent head and tail decode as one sequence across a UTF-8 split")
    void decodesAdjacentRangesTogether() {
        final Captured captured = new Captured(
                new byte[] {0x61, 0x62, (byte) 0xc3},
                new byte[] {(byte) 0xa9},
                4);
        assertAll(
                () -> assertThat(captured.truncated()).isFalse(),
                () -> assertThat(captured.utf8()).isEqualTo("abé"),
                () -> assertThat(captured.text(StandardCharsets.UTF_8)).isEqualTo("abé"));
    }

    @Test
    @DisplayName("truncated ranges decode separately around an exact omission marker")
    void marksOmittedBytes() {
        final Captured captured = new Captured(new byte[] {0x61}, new byte[] {(byte) 0xa9}, 4);
        final Captured countOnly = new Captured(new byte[0], new byte[0], 3);
        assertAll(
                () -> assertThat(captured.truncated()).isTrue(),
                () -> assertThat(captured.utf8()).isEqualTo("a\n... [2 bytes omitted] ...\n�"),
                () -> assertThat(countOnly.utf8()).isEqualTo("\n... [3 bytes omitted] ...\n"));
    }

    @Test
    @DisplayName("array accessors copy and truncation begins one byte beyond retained ranges")
    void copiesArraysAndTestsBoundary() {
        final Captured exact = new Captured(new byte[] {1}, new byte[] {2}, 2);
        final Captured truncated = new Captured(new byte[] {1}, new byte[] {2}, 3);
        final byte[] head = exact.head();
        final byte[] tail = exact.tail();
        head[0] = 9;
        tail[0] = 9;
        assertAll(
                () -> assertThat(exact.head()).containsExactly(1),
                () -> assertThat(exact.tail()).containsExactly(2),
                () -> assertThat(exact.truncated()).isFalse(),
                () -> assertThat(truncated.truncated()).isTrue(),
                () -> assertThat(exact.toString())
                        .isEqualTo("Captured[total=2, head=1, tail=1, truncated=false]"));
    }

    @Test
    @DisplayName("null arrays and totals below retained bytes are rejected")
    void rejectsBrokenInvariants() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new Captured(null, new byte[0], 0)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> new Captured(new byte[] {1}, new byte[] {2}, 1)));
    }
}

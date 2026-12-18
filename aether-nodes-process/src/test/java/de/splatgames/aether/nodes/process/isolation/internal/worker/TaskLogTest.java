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

package de.splatgames.aether.nodes.process.isolation.internal.worker;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded, surrogate-safe task log forwarding.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TaskLogTest {

    @Test
    void chunksAtEightThousandOneHundredNinetyTwoUnits() {
        final List<String> chunks = new ArrayList<>();
        final TaskLog log = new TaskLog(chunks::add);
        log.append("x".repeat(20_000));
        log.finish();
        assertAll(
                () -> assertThat(chunks).extracting(String::length).containsExactly(8_192, 8_192, 3_616),
                () -> assertThat(String.join("", chunks)).isEqualTo("x".repeat(20_000)),
                () -> assertThat(log.dropped()).isZero());
    }

    @Test
    void enforcesTotalCapWithoutSplittingSurrogatePair() {
        final List<String> chunks = new ArrayList<>();
        final TaskLog log = new TaskLog(chunks::add);
        log.append("x".repeat(65_535)).append("😀");
        log.finish();
        assertAll(
                () -> assertThat(chunks).hasSize(8),
                () -> assertThat(String.join("", chunks)).hasSize(65_535),
                () -> assertThat(log.dropped()).isEqualTo(2));
    }

    @Test
    void dropsEverythingFollowingSurrogatePairRejectedAtCap() {
        final List<String> chunks = new ArrayList<>();
        final TaskLog log = new TaskLog(chunks::add);
        log.append("x".repeat(65_535)).append("😀").append("TAIL");
        log.finish();
        assertAll(
                () -> assertThat(String.join("", chunks)).isEqualTo("x".repeat(65_535)),
                () -> assertThat(log.dropped()).isEqualTo(6));
    }

    @Test
    void movesPairAcrossChunkBoundaryIntact() {
        final List<String> chunks = new ArrayList<>();
        final TaskLog log = new TaskLog(chunks::add);
        log.append("x".repeat(8_191)).append("😀").append('y');
        log.finish();
        assertAll(
                () -> assertThat(chunks).containsExactly("x".repeat(8_191), "😀y"),
                () -> assertThat(chunks).allSatisfy(chunk ->
                        assertThat(Character.isHighSurrogate(chunk.charAt(chunk.length() - 1))).isFalse()),
                () -> assertThat(log.dropped()).isZero());
    }

    @Test
    void supportsAppendableNullAndRangeContracts() {
        final List<String> chunks = new ArrayList<>();
        final TaskLog log = new TaskLog(chunks::add);
        log.append(null).append(null, 1, 3).append('!');
        log.finish();
        assertAll(
                () -> assertThat(chunks).containsExactly("nullul!"),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() ->
                        new TaskLog(chunks::add).append("x", -1, 1)),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() ->
                        new TaskLog(chunks::add).append("x", 0, 2)));
    }

    @Test
    void senderFailureIsCountedAndNeverEscapes() {
        final TaskLog log = new TaskLog(text -> {
            throw new IllegalStateException("closed");
        });
        log.append("message");
        log.finish();
        assertThat(log.dropped()).isEqualTo(7);
    }

    @Test
    void finishIsIdempotentAndRejectsLaterAppends() {
        final List<String> chunks = new ArrayList<>();
        final TaskLog log = new TaskLog(chunks::add);
        log.append('x');
        log.finish();
        log.finish();
        assertAll(
                () -> assertThat(chunks).containsExactly("x"),
                () -> assertThatIllegalStateException().isThrownBy(() -> log.append('y')),
                () -> assertThatIllegalStateException().isThrownBy(() -> log.append("y")),
                () -> assertThatIllegalStateException().isThrownBy(() -> log.append("y", 0, 1)));
    }
}

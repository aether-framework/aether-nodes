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
package de.splatgames.aether.nodes.lsp.protocol.semantic;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonWriter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies primitive semantic-token storage, validation, and direct streaming.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LspSemanticTokensTest {

    @Test
    @DisplayName("semantic tokens copy arrays in and out and compare by value")
    void copiesArraysAndComparesByValue() {
        final int[] source = {0, 1, 2, 3, 4};
        final LspSemanticTokens value = LspSemanticTokens.of("r", source);
        source[0] = 9;
        final int[] copy = value.data();
        copy[1] = 9;

        assertAll(
                () -> assertThat(value.data()).containsExactly(0, 1, 2, 3, 4),
                () -> assertThat(value.get(1)).isEqualTo(1),
                () -> assertThat(value.size()).isEqualTo(5),
                () -> assertThat(value).isEqualTo(LspSemanticTokens.of("r", new int[]{0, 1, 2, 3, 4})),
                () -> assertThat(value.hashCode())
                        .isEqualTo(LspSemanticTokens.of("r", new int[]{0, 1, 2, 3, 4}).hashCode()),
                () -> assertThat(value.toString()).isEqualTo("LspSemanticTokens[resultId=\"r\", tokens=1]"),
                () -> assertThatIndexOutOfBoundsException().isThrownBy(() -> value.get(5)));
    }

    @Test
    @DisplayName("semantic tokens validate tuple length and unsigned elements")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void validatesData() {
        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> LspSemanticTokens.of(null, null))
                        .withMessage("data"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LspSemanticTokens.of(null, new int[7]))
                        .withMessage("data length must be a multiple of 5: 7"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> LspSemanticTokens.of(null, new int[]{0, 0, -1, 0, 0}))
                        .withMessage("data[2] must be non-negative: -1"),
                () -> assertThatThrownBy(() -> LspSemanticTokens.CODEC.decode(
                                Json.parse("{\"data\":[0,0,1,0,0,1]}")))
                        .hasMessage("expected a multiple of 5 integers, found 6 at /data"),
                () -> assertThatThrownBy(() -> LspSemanticTokens.CODEC.decode(
                                Json.parse("{\"data\":[0,0,-1,0,0]}")))
                        .hasMessage("expected an integer in [0, 2147483647], found -1 at /data/2"));
    }

    @Test
    @Timeout(60)
    @DisplayName("semantic token streaming stays byte-identical with linear CPU work")
    void streamsByteIdenticalJson() {
        assertByteIdentical(tokens(0));
        assertByteIdentical(tokens(5));
        assertByteIdentical(tokens(1_000));
        final LspSemanticTokens smaller = tokens(25_000);
        final LspSemanticTokens larger = tokens(100_000);
        assertByteIdentical(smaller);
        assertByteIdentical(larger);

        final int repetitions = 3;
        // The least of several alternating samples: collector and compiler interruptions only ever add CPU time.
        long smallerCpuNanos = Long.MAX_VALUE;
        long largerCpuNanos = Long.MAX_VALUE;
        for (int sample = 0; sample < 5; sample++) {
            smallerCpuNanos = Math.min(smallerCpuNanos, cpuNanos(() -> {
                for (int iteration = 0; iteration < repetitions; iteration++) {
                    assertByteIdentical(smaller);
                }
            }));
            largerCpuNanos = Math.min(largerCpuNanos, cpuNanos(() -> {
                for (int iteration = 0; iteration < repetitions; iteration++) {
                    assertByteIdentical(larger);
                }
            }));
        }
        final long smallerWork = smallerCpuNanos;
        final long largerWork = largerCpuNanos;

        assertThat(largerWork)
                .as("CPU work for four times as many semantic-token integers")
                .isLessThan(smallerWork * 9L);
    }

    /**
     * Creates one deterministic semantic-token payload.
     *
     * @param size array length, divisible by five
     * @return semantic-token value containing ascending integers
     */
    @NotNull
    private static LspSemanticTokens tokens(final int size) {
        final int[] data = new int[size];
        for (int index = 0; index < data.length; index++) {
            data[index] = index;
        }
        return LspSemanticTokens.of(size == 0 ? null : "r", data);
    }

    /**
     * Verifies tree and streaming encodings for one value without assertion-framework timing overhead.
     *
     * @param value semantic-token value
     * @throws AssertionError if the encodings differ
     */
    private static void assertByteIdentical(@NotNull final LspSemanticTokens value) {
        final JsonWriter writer = JsonWriter.compact();
        LspSemanticTokens.CODEC.write(writer, value);
        final String streamed = writer.toJson();
        final String tree = Json.write(LspSemanticTokens.CODEC.encode(value));
        if (!streamed.equals(tree)) {
            throw new AssertionError("semantic-token tree and streaming JSON differ");
        }
    }

    /**
     * Measures current-thread CPU work without using elapsed wall time.
     *
     * @param action work to measure
     * @return consumed current-thread CPU nanoseconds of one run
     * @throws AssertionError if current-thread CPU accounting is unavailable
     */
    private static long cpuNanos(@NotNull final Runnable action) {
        final ThreadMXBean bean = ManagementFactory.getThreadMXBean();
        if (!bean.isCurrentThreadCpuTimeSupported()) {
            throw new AssertionError("current-thread CPU accounting is unavailable");
        }
        if (!bean.isThreadCpuTimeEnabled()) {
            bean.setThreadCpuTimeEnabled(true);
        }
        // The CPU clock of Windows advances in steps of about 16 ms. The work repeats until it spans five steps.
        final long first = bean.getCurrentThreadCpuTime();
        long started = first;
        while (started == first) {
            started = bean.getCurrentThreadCpuTime();
        }
        final long enough = (started - first) * 5L;
        long runs = 0L;
        long spent;
        do {
            action.run();
            runs++;
            spent = bean.getCurrentThreadCpuTime() - started;
        } while (spent < enough);
        return spent / runs;
    }
}

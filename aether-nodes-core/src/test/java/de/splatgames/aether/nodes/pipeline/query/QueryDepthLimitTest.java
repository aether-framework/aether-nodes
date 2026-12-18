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

package de.splatgames.aether.nodes.pipeline.query;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact configured and default query nesting boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class QueryDepthLimitTest {

    /**
     * Maximum time a deliberately constrained worker may take before the test fails.
     */
    private static final long THREAD_TIMEOUT_MILLIS = 10_000L;

    @Test
    @DisplayName("configured depth permits exactly four frames and rejects a fifth")
    void configuredLimitBoundary() {
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("chain", (context, key) ->
                key == 0 ? 0 : context.get(reference.get(), key - 1));
        reference.set(query);

        assertAll(
                () -> assertThat(QueryEvaluator.builder().maxDepth(4).build().get(query, 3)).isZero(),
                () -> assertThatThrownBy(() -> QueryEvaluator.builder().maxDepth(4).build().get(query, 4))
                        .isInstanceOfSatisfying(QueryDepthException.class, failure -> assertAll(
                                () -> assertThat(failure.limit()).isEqualTo(4),
                                () -> assertThat(failure.frames()).hasSize(4))));
    }

    @Test
    @DisplayName("nested query recursion on a small stack reverts every claimed slot")
    void nestedStackOverflowRevertsEveryClaimedSlot() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
        final QueryDef<Integer, Integer> query = QueryDef.of("chain", (context, key) ->
                context.get(reference.get(), key + 1));
        reference.set(query);
        final Thread thread = new Thread(null, () -> {
            try {
                for (int attempt = 0; attempt < 80; attempt++) {
                    final QueryEvaluator evaluator = QueryEvaluator.builder().maxDepth(100_000).build();
                    assertThatThrownBy(() -> evaluator.get(query, 0)).isInstanceOf(StackOverflowError.class);
                    assertThatThrownBy(() -> evaluator.get(query, 0)).isInstanceOf(StackOverflowError.class);
                    assertThat(evaluator.statistics().liveMemos()).isZero();
                }
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "query-stack-overflow", 256L * 1_024);

        thread.setDaemon(true);
        thread.start();
        thread.join(THREAD_TIMEOUT_MILLIS);

        assertAll(
                () -> assertThat(thread.isAlive()).as("small-stack query worker completion").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }

    @Test
    @DisplayName("the default depth stops a 129-level chain on a default-stack platform thread before it overflows")
    void defaultLimitFitsDefaultStack() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicReference<Throwable> forkFailure = new AtomicReference<>();
        final Thread thread = new Thread(() -> {
            final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
            final QueryDef<Integer, Integer> chain = QueryDef.of("chain", (context, key) ->
                    key == 0 ? 0 : context.get(reference.get(), key - 1));
            reference.set(chain);
            final AtomicReference<QueryDef<Integer, Integer>> forkReference = new AtomicReference<>();
            final QueryDef<Integer, Integer> forkChain = QueryDef.of("forkChain", (context, key) ->
                    key == 0 ? 0 : context.forkAll(forkReference.get(), List.of(key - 1)).getFirst());
            forkReference.set(forkChain);
            try {
                QueryEvaluator.create().get(chain, 128);
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
            try {
                QueryEvaluator.create().get(forkChain, 128);
            } catch (final Throwable thrown) {
                forkFailure.set(thrown);
            }
        }, "query-default-stack");

        thread.setDaemon(true);
        thread.start();
        thread.join(THREAD_TIMEOUT_MILLIS);

        assertAll(
                () -> assertThat(thread.isAlive()).as("default-stack query worker completion").isFalse(),
                () -> assertThat(failure.get()).isInstanceOfSatisfying(QueryDepthException.class, depth -> assertAll(
                        () -> assertThat(depth.limit()).isEqualTo(128),
                        () -> assertThat(depth.frames()).hasSize(128))),
                () -> assertThat(forkFailure.get()).isInstanceOfSatisfying(QueryDepthException.class, depth ->
                        assertThat(depth.limit()).isEqualTo(128)));
    }

    @Test
    @DisplayName("default depth boundary runs on a large-stack thread because providers use the Java stack")
    void defaultLimitBoundary() throws InterruptedException {
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final AtomicReference<QueryDef<Integer, Integer>> reference = new AtomicReference<>();
                final QueryDef<Integer, Integer> query = QueryDef.of("chain", (context, key) ->
                        key == 0 ? 0 : context.get(reference.get(), key - 1));
                reference.set(query);
                assertThat(QueryEvaluator.create().get(query, 127)).isZero();
                assertThatThrownBy(() -> QueryEvaluator.create().get(query, 128))
                        .isInstanceOfSatisfying(QueryDepthException.class, depth -> assertAll(
                                () -> assertThat(depth.limit()).isEqualTo(128),
                                () -> assertThat(depth.frames()).hasSize(128)));
            } catch (final Throwable thrown) {
                failure.set(thrown);
            }
        }, "query-depth", 16L * 1_024 * 1_024);

        thread.setDaemon(true);
        thread.start();
        thread.join(THREAD_TIMEOUT_MILLIS);

        assertAll(
                () -> assertThat(thread.isAlive()).as("large-stack query worker completion").isFalse(),
                () -> assertThat(failure.get()).isNull());
    }
}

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

package de.splatgames.aether.nodes.json.rpc.endpoint.internal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies hook-routed and local cancellation plus ordinary dependent-future allocation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CancellingFutureTest {

    @Test
    @DisplayName("public cancellation runs the hook and reports the resulting cancelled state")
    void routesCancellationThroughHook() {
        final AtomicInteger calls = new AtomicInteger();
        final AtomicReference<CancellingFuture<String>> holder = new AtomicReference<>();
        final CancellingFuture<String> future = new CancellingFuture<>(() -> {
            calls.incrementAndGet();
            holder.get().cancelLocally();
        });
        holder.set(future);

        final boolean cancelled = future.cancel(true);

        assertAll(
                () -> assertThat(cancelled).isTrue(),
                () -> assertThat(future.isCancelled()).isTrue(),
                () -> assertThat(future.isCompletedExceptionally()).isTrue(),
                () -> assertThat(calls).hasValue(1));
    }

    @Test
    @DisplayName("local cancellation bypasses the hook")
    void localCancellationBypassesHook() {
        final AtomicInteger calls = new AtomicInteger();
        final CancellingFuture<String> future = new CancellingFuture<>(calls::incrementAndGet);

        final boolean cancelled = future.cancelLocally();

        assertAll(
                () -> assertThat(cancelled).isTrue(),
                () -> assertThat(future.isCancelled()).isTrue(),
                () -> assertThat(calls).hasValue(0));
    }

    @Test
    @DisplayName("dependent stages are plain CompletableFuture instances")
    void createsPlainDependents() {
        final CancellingFuture<String> future = new CancellingFuture<>(() -> { });

        final CompletableFuture<Integer> dependent = future.thenApply(String::length);

        assertThat(dependent.getClass()).isSameAs(CompletableFuture.class);
    }
}

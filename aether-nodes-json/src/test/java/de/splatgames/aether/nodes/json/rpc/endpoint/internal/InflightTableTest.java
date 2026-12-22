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

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.json.rpc.RequestId;
import de.splatgames.aether.nodes.json.rpc.RpcRequest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies registration lifecycle, source accounting, and the racing exactly-once response gate.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InflightTableTest {

    @Test
    @DisplayName("exactly one of eight simultaneous finish attempts wins")
    void finishesExactlyOnceUnderRace() throws InterruptedException {
        final CancellationSource close = CancellationSource.create();
        final InflightTable table = new InflightTable(close.token());
        final InflightEntry entry = table.register(new RpcRequest(RequestId.of(1), "m", null));
        assertThat(entry).isNotNull();
        final CountDownLatch ready = new CountDownLatch(8);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger winners = new AtomicInteger();
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            final Thread thread = Thread.ofVirtual().unstarted(() -> {
                ready.countDown();
                try {
                    if (!start.await(60, TimeUnit.SECONDS)) {
                        return;
                    }
                    if (table.finish(entry)) {
                        winners.incrementAndGet();
                    }
                } catch (final InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            });
            threads.add(thread);
            thread.start();
        }
        assertThat(ready.await(60, TimeUnit.SECONDS)).isTrue();

        start.countDown();
        for (final Thread thread : threads) {
            thread.join(Duration.ofSeconds(60));
            assertThat(thread.isAlive()).isFalse();
        }

        assertAll(
                () -> assertThat(winners).hasValue(1),
                () -> assertThat(table.size()).isZero(),
                () -> assertThat(table.openSources()).isZero());
    }

    @Test
    @DisplayName("a previously finished entry cannot affect a newer entry with the same id")
    void finishedEntryDoesNotAffectNewerEntry() {
        final CancellationSource close = CancellationSource.create();
        final InflightTable table = new InflightTable(close.token());
        final RpcRequest request = new RpcRequest(RequestId.of(5), "m", null);
        final InflightEntry oldEntry = table.register(request);
        assertThat(oldEntry).isNotNull();
        assertThat(table.finish(oldEntry)).isTrue();
        final InflightEntry newerEntry = table.register(request);
        assertThat(newerEntry).isNotNull();

        final boolean secondFinish = table.finish(oldEntry);

        assertAll(
                () -> assertThat(secondFinish).isFalse(),
                () -> assertThat(table.get(RequestId.of(5))).isSameAs(newerEntry),
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.openSources()).isEqualTo(1));
        assertThat(table.finish(newerEntry)).isTrue();
    }

    @Test
    @DisplayName("thousands of colliding text ids remain independently addressable")
    void keepsCollidingTextIdsAddressable() {
        final CancellationSource close = CancellationSource.create();
        final InflightTable table = new InflightTable(close.token());
        final List<InflightEntry> entries = new ArrayList<>();
        for (int index = 0; index < 4_096; index++) {
            final InflightEntry entry = table.register(new RpcRequest(RequestId.of(collidingId(index)), "m", null));
            assertThat(entry).isNotNull();
            entries.add(entry);
        }

        for (final InflightEntry entry : entries) {
            assertThat(table.get(entry.id())).isSameAs(entry);
        }
        for (final InflightEntry entry : entries) {
            assertThat(table.finish(entry)).isTrue();
        }

        assertAll(
                () -> assertThat(table.size()).isZero(),
                () -> assertThat(table.openSources()).isZero());
    }

    /**
     * Builds one of 4,096 distinct strings whose {@link String#hashCode()} values are identical.
     *
     * @param index the twelve-bit collision index
     * @return a distinct text request id with the shared hash code
     */
    @NotNull
    private static String collidingId(final int index) {
        final StringBuilder value = new StringBuilder(24);
        for (int bit = 0; bit < 12; bit++) {
            value.append((index & (1 << bit)) == 0 ? "Aa" : "BB");
        }
        return value.toString();
    }

    @Test
    @DisplayName("closed tables reject registration and existing entries can still finish")
    void closesRegistration() {
        final CancellationSource close = CancellationSource.create();
        final InflightTable table = new InflightTable(close.token());
        final InflightEntry entry = table.register(new RpcRequest(RequestId.of(1), "m", null));
        assertThat(entry).isNotNull();

        table.close();

        assertAll(
                () -> assertThat(table.register(new RpcRequest(RequestId.of(2), "m", null))).isNull(),
                () -> assertThat(table.finish(entry)).isTrue(),
                () -> assertThat(table.openSources()).isZero());
    }

    @Test
    @DisplayName("registration against an already cancelled endpoint creates a cancelled entry")
    void inheritsCancelledCloseToken() {
        final CancellationSource close = CancellationSource.create();
        close.cancel();
        final InflightTable table = new InflightTable(close.token());

        final InflightEntry entry = table.register(new RpcRequest(RequestId.of("a"), "m", null));

        assertThat(entry).isNotNull();
        assertAll(
                () -> assertThat(entry.isCancelled()).isTrue(),
                () -> assertThat(table.openSources()).isEqualTo(1),
                () -> assertThat(table.finish(entry)).isTrue(),
                () -> assertThat(table.openSources()).isZero());
    }
}

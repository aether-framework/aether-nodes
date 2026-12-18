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

package de.splatgames.aether.nodes.json.rpc.transport;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded in-memory FIFO, copying, closure, and interrupt behaviour.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InMemoryTransportTest {

    @Test
    @DisplayName("capacity one blocks a second send until the first payload is received")
    void blocksSenderUntilCapacityIsAvailable() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(1);
        pair.left().send(new byte[] {1});
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread sender = Thread.ofPlatform().daemon().name("in-memory-blocked-sender").start(() -> {
            try {
                pair.left().send(new byte[] {2});
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        awaitWaiting(sender);

        final byte[] first = pair.right().receive();
        sender.join(60_000L);
        assertThat(sender.isAlive()).isFalse();
        final byte[] second = pair.right().receive();

        assertAll(
                () -> assertThat(sender.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(first).containsExactly(1),
                () -> assertThat(second).containsExactly(2));
    }

    @Test
    @DisplayName("closing a receiver wakes a blocked sender with a peer-closed failure")
    void receiverCloseWakesBlockedSender() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(1);
        pair.left().send(new byte[] {1});
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread sender = Thread.ofPlatform().daemon().name("in-memory-peer-close-sender").start(() -> {
            try {
                pair.left().send(new byte[] {2});
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        awaitWaiting(sender);

        pair.right().close();
        sender.join(60_000L);

        assertAll(
                () -> assertThat(sender.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isInstanceOf(IOException.class)
                        .hasMessage("peer transport is closed"));
    }

    @Test
    @DisplayName("own close wakes a blocked sender with a transport-closed failure")
    void ownCloseWakesBlockedSender() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(1);
        pair.left().send(new byte[] {1});
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread sender = Thread.ofPlatform().daemon().name("in-memory-own-close-sender").start(() -> {
            try {
                pair.left().send(new byte[] {2});
            } catch (final Throwable throwable) {
                failure.set(throwable);
            }
        });
        awaitWaiting(sender);

        pair.left().close();
        sender.join(60_000L);

        assertAll(
                () -> assertThat(sender.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isInstanceOf(IOException.class)
                        .hasMessage("transport is closed"));
    }

    @Test
    @DisplayName("peer close drains queued payloads and then reports end of stream")
    void peerCloseDrainsQueue() throws IOException {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        pair.left().send("one".getBytes(StandardCharsets.UTF_8));
        pair.left().send("two".getBytes(StandardCharsets.UTF_8));
        pair.left().close();

        assertAll(
                () -> assertThat(pair.right().receive()).containsExactly("one".getBytes(StandardCharsets.UTF_8)),
                () -> assertThat(pair.right().receive()).containsExactly("two".getBytes(StandardCharsets.UTF_8)),
                () -> assertThat(pair.right().receive()).isNull());
    }

    @Test
    @DisplayName("send copies payload bytes before returning")
    void sendCopiesPayload() throws IOException {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final byte[] payload = {1, 2, 3};
        pair.left().send(payload);
        payload[0] = 9;

        assertThat(pair.right().receive()).containsExactly(1, 2, 3);
    }

    @Test
    @DisplayName("interrupting a blocked receive restores interrupt status and reports interrupted I/O")
    void receiveIsInterruptible() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final AtomicBoolean interrupted = new AtomicBoolean();
        final Thread receiver = Thread.ofPlatform().daemon().name("in-memory-interrupted-receiver").start(() -> {
            try {
                pair.left().receive();
            } catch (final Throwable throwable) {
                failure.set(throwable);
                interrupted.set(Thread.currentThread().isInterrupted());
            }
        });
        awaitWaiting(receiver);

        receiver.interrupt();
        receiver.join(60_000L);

        assertAll(
                () -> assertThat(receiver.isAlive()).isFalse(),
                () -> assertThat(failure.get()).isInstanceOf(InterruptedIOException.class),
                () -> assertThat(interrupted.get()).isTrue());
    }

    @Test
    @DisplayName("capacity sixteen preserves FIFO order across ten thousand concurrent payloads")
    void preservesLargeFifoOrder() throws Exception {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair(16);
        final List<Integer> received = new ArrayList<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread producer = Thread.ofPlatform().daemon().name("in-memory-fifo-producer").start(() -> {
            try {
                for (int value = 0; value < 10_000; value++) {
                    pair.left().send(new byte[] {(byte) (value >>> 8), (byte) value});
                }
                pair.left().close();
            } catch (final Throwable throwable) {
                failure.compareAndSet(null, throwable);
            }
        });
        final Thread consumer = Thread.ofPlatform().daemon().name("in-memory-fifo-consumer").start(() -> {
            try {
                byte[] payload;
                while ((payload = pair.right().receive()) != null) {
                    received.add(Byte.toUnsignedInt(payload[0]) << 8 | Byte.toUnsignedInt(payload[1]));
                }
            } catch (final Throwable throwable) {
                failure.compareAndSet(null, throwable);
            }
        });

        producer.join(60_000L);
        consumer.join(60_000L);
        final boolean producerTimedOut = producer.isAlive();
        final boolean consumerTimedOut = consumer.isAlive();
        if (producerTimedOut || consumerTimedOut) {
            pair.left().close();
            pair.right().close();
            producer.interrupt();
            consumer.interrupt();
            producer.join(60_000L);
            consumer.join(60_000L);
        }

        assertAll(
                () -> assertThat(producerTimedOut).isFalse(),
                () -> assertThat(consumerTimedOut).isFalse(),
                () -> assertThat(failure.get()).isNull(),
                () -> assertThat(received).hasSize(10_000),
                () -> assertThat(received.getFirst()).isZero(),
                () -> assertThat(received.getLast()).isEqualTo(9_999));
        for (int value = 0; value < received.size(); value++) {
            assertThat(received.get(value)).isEqualTo(value);
        }
    }

    @Test
    @DisplayName("capacity and pair values reject invalid arguments")
    void rejectsInvalidArguments() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InMemoryTransport.pair(0)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> InMemoryTransport.pair(1_048_577)),
                () -> assertThatThrownBy(() -> new InMemoryTransport.Pair(null, InMemoryTransport.pair().right()))
                        .isInstanceOf(NullPointerException.class).hasMessage("left"),
                () -> assertThatThrownBy(() -> new InMemoryTransport.Pair(InMemoryTransport.pair().left(), null))
                        .isInstanceOf(NullPointerException.class).hasMessage("right"));
    }

    @Test
    @DisplayName("close is idempotent, receive ends, and later send fails")
    void closeIsIdempotent() throws IOException {
        final InMemoryTransport.Pair pair = InMemoryTransport.pair();
        pair.left().close();
        pair.left().close();

        assertAll(
                () -> assertThat(pair.left().receive()).isNull(),
                () -> assertThatThrownBy(() -> pair.left().send(new byte[] {1}))
                        .isInstanceOf(IOException.class).hasMessage("transport is closed"));
    }

    /**
     * Spins under a two-second deadline until a controlled test thread reaches a blocking wait.
     *
     * @param thread the thread expected to block
     */
    private static void awaitWaiting(@NotNull final Thread thread) {
        final long deadline = System.nanoTime() + 2_000_000_000L;
        while (thread.isAlive()
                && thread.getState() != Thread.State.WAITING
                && thread.getState() != Thread.State.BLOCKED
                && System.nanoTime() - deadline < 0L) {
            Thread.onSpinWait();
        }
        assertThat(thread.isAlive()).isTrue();
        assertThat(thread.getState()).isIn(Thread.State.WAITING, Thread.State.BLOCKED);
    }
}

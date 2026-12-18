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

package de.splatgames.aether.nodes.jvm.output;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * Serializes validated class writes into a caller-provided path-and-bytes sink.
 *
 * <p>The sink runs while the private lock is held, so it is never called concurrently. A sink must not call
 * {@link #write(EmittedClass)} on this adapter; doing so throws {@link IllegalStateException} before delivery. A sink
 * failure leaves the path unclaimed and retryable. Closing marks the adapter only and never notifies the sink.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SinkClassOutput implements ClassOutput {

    /**
     * Caller-provided path-and-bytes consumer.
     */
    @NotNull
    private final BiConsumer<String, byte[]> sink;

    /**
     * Portable path claims confined to {@link #lock}.
     */
    @NotNull
    private final EntryClaims claims = new EntryClaims();

    /**
     * Serializes lifecycle and sink calls.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Whether close has begun. Guarded by {@link #lock}.
     */
    private boolean closed;

    /**
     * Whether the current thread is delivering a class to {@link #sink}. Guarded by {@link #lock}.
     */
    private boolean callingSink;

    /**
     * Number of accepted classes. Guarded by {@link #lock}.
     */
    private int claimedCount;

    /**
     * Creates one open adapter around a validated sink.
     *
     * @param sink caller-provided sink
     * @throws NullPointerException if {@code sink} is {@code null}
     */
    SinkClassOutput(@NotNull final BiConsumer<String, byte[]> sink) {
        this.sink = Objects.requireNonNull(sink, "sink");
    }

    /**
     * Validates and sends one class with a fresh byte array under the private lock.
     *
     * @param emitted complete emitted class
     * @throws NullPointerException if {@code emitted} is {@code null}
     * @throws IllegalStateException if the adapter is closed, the sink recursively writes to it, or the sink throws it
     * @throws IllegalArgumentException if the class path is invalid or conflicts with an accepted path
     */
    @Blocking
    @Override
    public void write(@NotNull final EmittedClass emitted) {
        Objects.requireNonNull(emitted, "emitted");
        synchronized (this.lock) {
            requireOpen();
            requireNotCallingSink();
            final String path = emitted.classFilePath();
            EntryPaths.requireValid(path, "class file path", Integer.MAX_VALUE);
            this.claims.check(path);
            this.callingSink = true;
            try {
                this.sink.accept(path, emitted.bytes());
            } finally {
                this.callingSink = false;
            }
            this.claims.claim(path);
            this.claimedCount++;
        }
    }

    /**
     * Marks the adapter closed without notifying the sink.
     */
    @Blocking
    @Override
    public void close() {
        synchronized (this.lock) {
            this.closed = true;
        }
    }

    /**
     * Returns a bounded accepted-class count summary.
     *
     * @return adapter summary read under the private lock
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            return "ClassOutput.of[" + this.claimedCount + " classes]";
        }
    }

    /**
     * Rejects use after the first close call.
     *
     * @throws IllegalStateException if closed
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("class output is closed");
        }
    }

    /**
     * Rejects a recursive write before it observes the outer write's unclaimed path.
     *
     * @throws IllegalStateException if the sink is currently running
     */
    private void requireNotCallingSink() {
        if (this.callingSink) {
            throw new IllegalStateException("class output cannot write from its sink");
        }
    }
}

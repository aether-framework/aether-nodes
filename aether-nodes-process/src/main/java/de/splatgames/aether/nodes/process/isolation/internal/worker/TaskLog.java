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

import de.splatgames.aether.nodes.process.isolation.IsolationProtocol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Buffers and forwards one task's bounded log without splitting surrogate pairs.
 *
 * <p>All state is guarded by the instance monitor. A failed sender call drops that chunk rather than failing the task.
 * One high surrogate is held until the following unit establishes whether it forms a pair. Once the cap rejects a
 * unit or pair, every later unit is dropped. Finishing sends the remainder and permanently rejects later appends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TaskLog implements Appendable {

    /**
     * Maximum UTF-16 units in one notification.
     */
    static final int FLUSH_CHARS = 8_192;

    /**
     * Notification sender supplied by the worker or a recording test.
     */
    @NotNull
    private final Sender sender;

    /**
     * Current chunk, never ending in a held high surrogate.
     */
    @NotNull
    private final StringBuilder buffer = new StringBuilder(FLUSH_CHARS);

    /**
     * Number of units admitted under the per-run cap.
     */
    private long admitted;

    /**
     * Number of units omitted because of the cap or a send failure.
     */
    private long dropped;

    /**
     * High surrogate waiting to see the following unit, or zero when absent.
     */
    private char pendingHigh;

    /**
     * Whether rejecting input at the cap requires every later unit to be dropped.
     */
    private boolean capped;

    /**
     * Whether the run has ended.
     */
    private boolean finished;

    /**
     * Creates one per-run log forwarding to the supplied sender.
     *
     * @param sender notification sender
     * @throws NullPointerException if {@code sender} is {@code null}
     */
    TaskLog(@NotNull final Sender sender) {
        this.sender = Objects.requireNonNull(sender, "sender");
    }

    /**
     * Appends a complete character sequence, using {@code null} as the literal text {@code null}.
     *
     * @param sequence character sequence or {@code null}
     * @return this appendable
     * @throws IllegalStateException if the run has finished
     */
    @NotNull
    @Override
    public synchronized TaskLog append(@Nullable final CharSequence sequence) {
        final CharSequence actual = sequence == null ? "null" : sequence;
        return this.append(actual, 0, actual.length());
    }

    /**
     * Appends a character-sequence range, using {@code null} as the literal text {@code null}.
     *
     * @param sequence character sequence or {@code null}
     * @param start inclusive source index
     * @param end exclusive source index
     * @return this appendable
     * @throws IndexOutOfBoundsException if the selected range is invalid
     * @throws IllegalStateException if the run has finished
     */
    @NotNull
    @Override
    public synchronized TaskLog append(@Nullable final CharSequence sequence,
            final int start,
            final int end) {
        this.requireOpen();
        final CharSequence actual = sequence == null ? "null" : sequence;
        Objects.checkFromToIndex(start, end, actual.length());
        for (int index = start; index < end; index++) {
            this.accept(actual.charAt(index));
        }
        return this;
    }

    /**
     * Appends one UTF-16 unit while preserving possible surrogate pairs.
     *
     * @param character UTF-16 unit
     * @return this appendable
     * @throws IllegalStateException if the run has finished
     */
    @NotNull
    @Override
    public synchronized TaskLog append(final char character) {
        this.requireOpen();
        this.accept(character);
        return this;
    }

    /**
     * Flushes the final held unit and buffered text, then rejects all later appends.
     */
    synchronized void finish() {
        if (this.finished) {
            return;
        }
        this.finished = true;
        if (this.pendingHigh != 0) {
            this.admitSingle(this.pendingHigh);
            this.pendingHigh = 0;
        }
        this.flush();
    }

    /**
     * Returns the number of UTF-16 units not delivered to the sender.
     *
     * @return non-negative dropped-unit count
     */
    synchronized long dropped() {
        return this.dropped;
    }

    /**
     * Accepts one unit after resolving any pending high surrogate.
     *
     * @param character next UTF-16 unit
     */
    private void accept(final char character) {
        if (this.capped) {
            this.dropped++;
            return;
        }
        if (this.pendingHigh != 0) {
            final char high = this.pendingHigh;
            this.pendingHigh = 0;
            if (Character.isLowSurrogate(character)) {
                this.admitPair(high, character);
                return;
            }
            this.admitSingle(high);
        }
        if (Character.isHighSurrogate(character)) {
            this.pendingHigh = character;
        } else {
            this.admitSingle(character);
        }
    }

    /**
     * Admits or drops one standalone UTF-16 unit.
     *
     * @param character unit to process
     */
    private void admitSingle(final char character) {
        if (this.admitted >= IsolationProtocol.MAX_LOG_CHARS) {
            this.dropped++;
            this.capped = true;
            return;
        }
        if (this.buffer.length() == FLUSH_CHARS) {
            this.flush();
        }
        this.buffer.append(character);
        this.admitted++;
        if (this.buffer.length() == FLUSH_CHARS) {
            this.flush();
        }
    }

    /**
     * Admits a surrogate pair atomically or drops both units at the total cap.
     *
     * @param high high surrogate
     * @param low low surrogate
     */
    private void admitPair(final char high, final char low) {
        if (IsolationProtocol.MAX_LOG_CHARS - this.admitted < 2) {
            this.dropped += 2;
            this.capped = true;
            return;
        }
        if (FLUSH_CHARS - this.buffer.length() < 2) {
            this.flush();
        }
        this.buffer.append(high).append(low);
        this.admitted += 2;
        if (this.buffer.length() == FLUSH_CHARS) {
            this.flush();
        }
    }

    /**
     * Sends one non-empty chunk and counts it as dropped when the sender rejects it.
     */
    private void flush() {
        if (this.buffer.isEmpty()) {
            return;
        }
        final String text = this.buffer.toString();
        this.buffer.setLength(0);
        try {
            this.sender.send(text);
        } catch (final RuntimeException failure) {
            this.dropped += text.length();
        }
    }

    /**
     * Rejects appends after the run has ended.
     *
     * @throws IllegalStateException if the log is finished
     */
    private void requireOpen() {
        if (this.finished) {
            throw new IllegalStateException("task log is finished");
        }
    }

    /**
     * Sends one bounded text chunk to the protocol endpoint.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Sender {

        /**
         * Sends one non-empty chunk of at most 8,192 UTF-16 units.
         *
         * @param text chunk text
         */
        void send(@NotNull final String text);
    }
}

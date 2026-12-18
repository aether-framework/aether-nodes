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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.internal.StrictUtf8;
import org.jetbrains.annotations.NotNull;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Owns one job's mutable byte buffers until its target serializes a commit.
 *
 * <p>The transaction is deliberately unsynchronized and confined to one thread at a time. Hand-off to another thread
 * requires a caller-provided happens-before edge; commit itself crosses into the target's synchronized handler.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BufferedTransaction implements OutputTarget.Transaction {

    /**
     * Stable non-empty job identity.
     */
    @NotNull
    private final String jobId;

    /**
     * Owning target's serialized commit callback.
     */
    @NotNull
    private final CommitHandler handler;

    /**
     * Owned output bytes in portable path order.
     */
    @NotNull
    private final TreeMap<OutputPath, byte[]> contents = new TreeMap<>();

    /**
     * Explicit kinds; missing paths use {@link OutputKind#OTHER}.
     */
    @NotNull
    private final Map<OutputPath, OutputKind> kinds = new TreeMap<>();

    /**
     * Current single-use transaction state.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Creates an empty transaction linked to one owning target.
     *
     * @param jobId stable non-empty job id
     * @param handler serialized target callback
     * @throws NullPointerException if an argument is {@code null}
     */
    BufferedTransaction(@NotNull final String jobId, @NotNull final CommitHandler handler) {
        this.jobId = Objects.requireNonNull(jobId, "jobId");
        this.handler = Objects.requireNonNull(handler, "handler");
    }

    /**
     * Returns the stable compile-job identity.
     *
     * @return job id supplied at construction
     */
    @NotNull
    @Override
    public String jobId() {
        return this.jobId;
    }

    /**
     * Copies one output byte sequence into transaction-owned storage.
     *
     * @param path output path unique within the transaction
     * @param bytes bytes copied before return
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path was already written
     * @throws IllegalStateException if the transaction is committed or closed
     */
    @Override
    public void write(@NotNull final OutputPath path, @NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(bytes, "bytes");
        this.ensureOpen();
        if (this.contents.containsKey(path)) {
            throw new IllegalArgumentException(
                    "output path " + path + " was already written by job " + this.jobId);
        }
        this.contents.put(path, bytes.clone());
    }

    /**
     * Encodes strict UTF-8 and delegates duplicate-path storage to {@link #write(OutputPath, byte[])}.
     *
     * @param path output path unique within the transaction
     * @param text text to encode without replacement
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path was already written or text contains an unpaired surrogate
     * @throws IllegalStateException if the transaction is committed or closed
     */
    @Override
    public void writeString(@NotNull final OutputPath path, @NotNull final CharSequence text) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(text, "text");
        this.ensureOpen();
        final byte[] bytes;
        try {
            bytes = StrictUtf8.encode(text);
        } catch (final IllegalArgumentException _) {
            throw new IllegalArgumentException(
                    "text for output path " + path + " contains an unpaired surrogate");
        }
        this.write(path, bytes);
    }

    /**
     * Records the semantic kind of a written path, replacing an earlier kind.
     *
     * @param path path already written by this transaction
     * @param kind semantic output kind
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path was not written
     * @throws IllegalStateException if the transaction is committed or closed
     */
    @Override
    public void kind(@NotNull final OutputPath path, @NotNull final OutputKind kind) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(kind, "kind");
        this.ensureOpen();
        if (!this.contents.containsKey(path)) {
            throw new IllegalArgumentException(
                    "output path " + path + " was not written by job " + this.jobId);
        }
        this.kinds.put(path, kind);
    }

    /**
     * Transfers the owned buffers to the target's serialized commit handler.
     *
     * @return terminal deterministic report
     * @throws IllegalStateException if the transaction or target is no longer open
     */
    @NotNull
    @Override
    public CommitReport commit() {
        this.ensureOpen();
        final CommitReport report = this.handler.commit(this);
        this.state = State.COMMITTED;
        return report;
    }

    /**
     * Discards an open buffer and remains idempotent after every terminal state.
     */
    @Override
    public void close() {
        if (this.state == State.OPEN) {
            this.state = State.CLOSED;
            this.contents.clear();
            this.kinds.clear();
        }
    }

    /**
     * Returns target-owned byte arrays in path order during synchronous commit.
     *
     * @return mutable transaction-owned sorted map
     * @throws IllegalStateException if the transaction is not open
     */
    @NotNull
    SortedMap<OutputPath, byte[]> contents() {
        this.ensureOpen();
        return this.contents;
    }

    /**
     * Returns the effective output kind for a written path.
     *
     * @param path written path
     * @return explicit kind or {@link OutputKind#OTHER}
     * @throws IllegalStateException if the transaction is not open
     */
    @NotNull
    OutputKind kindOf(@NotNull final OutputPath path) {
        this.ensureOpen();
        return this.kinds.getOrDefault(path, OutputKind.OTHER);
    }

    /**
     * Rejects operations after the transaction reaches a terminal state.
     *
     * @throws IllegalStateException if committed or closed
     */
    private void ensureOpen() {
        if (this.state != State.OPEN) {
            throw new IllegalStateException("transaction for job " + this.jobId + " is "
                    + this.state.name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    /**
     * Enumerates the single-use transaction lifecycle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {
        /**
         * Accepts writes, kinds, and one commit.
         */
        OPEN,
        /**
         * Commit returned a report and spent the transaction.
         */
        COMMITTED,
        /**
         * Close discarded the transaction before commit.
         */
        CLOSED
    }
}

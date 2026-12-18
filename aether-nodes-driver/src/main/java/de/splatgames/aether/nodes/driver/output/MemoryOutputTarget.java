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

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Stores committed output bytes and kinds in memory for embedding and tests.
 *
 * <p>Every accepted path is reported as written because a memory target starts empty and has no previous-run state.
 * Returned content arrays are fresh copies, so callers may mutate them without changing the target. All operations
 * synchronize on one private lock; snapshots remain readable after finish or close.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MemoryOutputTarget implements OutputTarget {

    /**
     * Serializes lifecycle, commit, and snapshot operations.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Shared collision ledger confined to {@link #lock}.
     */
    @NotNull
    private final CommitLedger ledger = new CommitLedger(_ -> null);

    /**
     * Committed byte arrays owned by the target.
     */
    @NotNull
    private final TreeMap<OutputPath, byte[]> contents = new TreeMap<>();

    /**
     * Effective kinds of committed paths.
     */
    @NotNull
    private final TreeMap<OutputPath, OutputKind> kinds = new TreeMap<>();

    /**
     * Current target lifecycle state.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Creates an empty target for {@link OutputTarget#memory()}.
     */
    MemoryOutputTarget() {
    }

    /**
     * Begins one in-memory job transaction.
     *
     * @param jobId non-empty job id
     * @return new open transaction
     * @throws NullPointerException if {@code jobId} is {@code null}
     * @throws IllegalArgumentException if {@code jobId} is empty
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    @Override
    public Transaction begin(@NotNull final String jobId) {
        Objects.requireNonNull(jobId, "jobId");
        if (jobId.isEmpty()) {
            throw new IllegalArgumentException("jobId must not be empty");
        }
        synchronized (this.lock) {
            this.ensureOpen();
            return new BufferedTransaction(jobId, this::commit);
        }
    }

    /**
     * Ends the in-memory build without additional work.
     *
     * @return empty cleanup report
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    @Override
    public CleanupReport finish() {
        synchronized (this.lock) {
            this.ensureOpen();
            this.state = State.FINISHED;
            return new CleanupReport(List.of(), DiagnosticList.empty());
        }
    }

    /**
     * Closes the target idempotently without altering readable snapshots.
     */
    @Override
    public void close() {
        synchronized (this.lock) {
            this.state = State.CLOSED;
        }
    }

    /**
     * Returns a deep immutable snapshot of committed output bytes.
     *
     * @return paths in natural order with a fresh array per value
     */
    @NotNull
    public @Unmodifiable SortedMap<OutputPath, byte[]> contents() {
        synchronized (this.lock) {
            final TreeMap<OutputPath, byte[]> copy = new TreeMap<>();
            for (final Map.Entry<OutputPath, byte[]> entry : this.contents.entrySet()) {
                copy.put(entry.getKey(), entry.getValue().clone());
            }
            return Collections.unmodifiableSortedMap(copy);
        }
    }

    /**
     * Returns an immutable snapshot of committed output kinds.
     *
     * @return paths in natural order with effective kinds
     */
    @NotNull
    public @Unmodifiable SortedMap<OutputPath, OutputKind> kinds() {
        synchronized (this.lock) {
            return Collections.unmodifiableSortedMap(new TreeMap<>(this.kinds));
        }
    }

    /**
     * Returns a bounded committed-output count.
     *
     * @return {@code MemoryOutputTarget[outputs=N]}
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            return "MemoryOutputTarget[outputs=" + this.contents.size() + ']';
        }
    }

    /**
     * Validates and copies one transaction under the target lock.
     *
     * @param transaction open transaction
     * @return terminal commit report
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    private CommitReport commit(@NotNull final BufferedTransaction transaction) {
        synchronized (this.lock) {
            this.ensureOpen();
            final SortedMap<OutputPath, byte[]> outputs = transaction.contents();
            final DiagnosticList problems = this.ledger.check(transaction.jobId(), new TreeSet<>(outputs.keySet()));
            if (!problems.isEmpty()) {
                return new CommitReport(List.of(), List.of(), new TreeMap<>(), problems);
            }
            this.ledger.register(transaction.jobId(), outputs.keySet());
            final List<OutputPath> written = new ArrayList<>(outputs.size());
            final TreeMap<OutputPath, Digest> digests = new TreeMap<>();
            for (final Map.Entry<OutputPath, byte[]> entry : outputs.entrySet()) {
                final byte[] bytes = entry.getValue();
                this.contents.put(entry.getKey(), bytes.clone());
                this.kinds.put(entry.getKey(), transaction.kindOf(entry.getKey()));
                written.add(entry.getKey());
                digests.put(entry.getKey(), Digest.of(bytes));
            }
            return new CommitReport(written, List.of(), digests, DiagnosticList.empty());
        }
    }

    /**
     * Rejects target operations outside the open build state.
     *
     * @throws IllegalStateException if finished or closed
     */
    private void ensureOpen() {
        if (this.state != State.OPEN) {
            throw new IllegalStateException("output target is "
                    + this.state.name().toLowerCase(java.util.Locale.ROOT));
        }
    }

    /**
     * Enumerates the target lifecycle.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum State {
        /**
         * Accepts transactions and finish.
         */
        OPEN,
        /**
         * Finish completed successfully.
         */
        FINISHED,
        /**
         * Close was called.
         */
        CLOSED
    }
}

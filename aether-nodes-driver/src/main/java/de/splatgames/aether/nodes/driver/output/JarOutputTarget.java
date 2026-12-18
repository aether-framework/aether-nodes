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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.internal.AtomicFiles;
import de.splatgames.aether.nodes.driver.internal.CaseFold;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.BufferedOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.ZipOutputStream;

/**
 * Buffers accepted entries in memory and publishes one reproducible jar only when the build finishes.
 *
 * <p>Every lifecycle and commit operation synchronizes on one private lock. Closing without finishing deletes a
 * leftover temporary file and never writes a partial archive.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JarOutputTarget implements OutputTarget {

    /**
     * Reservation reason for the generated manifest entry.
     */
    @NotNull
    private static final String RESERVED_REASON = "META-INF/MANIFEST.MF is written from the jar options";

    /**
     * Mandatory manifest path claimed before user transactions.
     */
    @NotNull
    private static final OutputPath MANIFEST_ENTRY = OutputPath.of("META-INF/MANIFEST.MF");

    /**
     * Absolute normalized final archive path.
     */
    @NotNull
    private final Path file;

    /**
     * Immutable reproducibility options.
     */
    @NotNull
    private final JarOptions options;

    /**
     * Serializes lifecycle, commit, finish, and close.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Shared path-claim validation with manifest reservation.
     */
    @NotNull
    private final CommitLedger ledger = new CommitLedger(JarOutputTarget::reservedReason);

    /**
     * Accepted entry bytes and kinds in natural path order.
     */
    @NotNull
    private final TreeMap<OutputPath, EntryData> entries = new TreeMap<>();

    /**
     * Current lifecycle state.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Temporary archive currently being written, if any.
     */
    @Nullable
    private Path temp;

    /**
     * Creates an open archive target without writing its file.
     *
     * @param file final archive path
     * @param options immutable jar options
     * @throws NullPointerException if an argument is {@code null}
     */
    JarOutputTarget(@NotNull final Path file, @NotNull final JarOptions options) {
        this.file = Objects.requireNonNull(file, "file").toAbsolutePath().normalize();
        this.options = Objects.requireNonNull(options, "options");
        this.ledger.registerGenerated(MANIFEST_ENTRY);
    }

    /**
     * Begins one buffered archive transaction.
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
     * Writes the reproducible archive through a sibling temporary file.
     *
     * @return empty removed list and any archive-write diagnostic
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    @Override
    public CleanupReport finish() {
        synchronized (this.lock) {
            this.ensureOpen();
            final List<Diagnostic> problems = new ArrayList<>();
            final Path parent = this.file.getParent();
            if (parent == null) {
                problems.add(OutputDiagnostics.unwritable(
                        this.file.toString(), "I/O error: archive path has no parent directory"));
            } else {
                try {
                    Files.createDirectories(parent);
                    final AtomicFiles.TempOutput tempOutput = AtomicFiles.createTemp(parent);
                    this.temp = tempOutput.path();
                    final MessageDigest sha256 = newSha256();
                    final CountingOutputStream counted = new CountingOutputStream(
                            new DigestOutputStream(tempOutput.stream(), sha256));
                    try (ZipOutputStream zip = new ZipOutputStream(new BufferedOutputStream(counted))) {
                        final TreeMap<OutputPath, byte[]> bytes = new TreeMap<>();
                        for (final Map.Entry<OutputPath, EntryData> entry : this.entries.entrySet()) {
                            bytes.put(entry.getKey(), entry.getValue().bytes());
                        }
                        ReproducibleJarWriter.write(zip, this.options, bytes);
                    }
                    final Digest digest = Digest.fromBytes(sha256.digest());
                    if (AtomicFiles.unchanged(this.file, counted.count(), digest)) {
                        Files.delete(this.temp);
                    } else {
                        AtomicFiles.move(this.temp, this.file);
                    }
                    this.temp = null;
                } catch (final IOException | SecurityException failure) {
                    if (this.temp != null) {
                        AtomicFiles.deleteBestEffort(this.temp);
                        this.temp = null;
                    }
                    problems.add(OutputDiagnostics.unwritable(this.file.toString(), IoReasons.of(failure)));
                }
            }
            this.state = State.FINISHED;
            final DiagnosticList diagnostics = problems.isEmpty()
                    ? DiagnosticList.empty() : DiagnosticList.of(problems);
            return new CleanupReport(List.of(), diagnostics);
        }
    }

    /**
     * Closes idempotently and removes any leftover temporary archive without publishing it.
     */
    @Override
    public void close() {
        synchronized (this.lock) {
            if (this.temp != null) {
                AtomicFiles.deleteBestEffort(this.temp);
                this.temp = null;
            }
            this.state = State.CLOSED;
        }
    }

    /**
     * Validates and retains one transaction's bytes under the target lock.
     *
     * @param transaction open transaction
     * @return all accepted paths as written, or collision diagnostics with no mutation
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
            final List<OutputPath> written = new ArrayList<>();
            final TreeMap<OutputPath, Digest> digests = new TreeMap<>();
            for (final Map.Entry<OutputPath, byte[]> entry : outputs.entrySet()) {
                final byte[] bytes = entry.getValue();
                this.entries.put(entry.getKey(), new EntryData(bytes.clone(), transaction.kindOf(entry.getKey())));
                written.add(entry.getKey());
                digests.put(entry.getKey(), Digest.of(bytes));
            }
            return new CommitReport(written, List.of(), digests, DiagnosticList.empty());
        }
    }

    /**
     * Returns the generated-manifest reservation reason for its case-folded exact path.
     *
     * @param path candidate output path
     * @return reservation reason, or {@code null}
     */
    @Nullable
    private static String reservedReason(@NotNull final OutputPath path) {
        return CaseFold.foldPath(path.value()).equals("meta-inf/manifest.mf") ? RESERVED_REASON : null;
    }

    /**
     * Creates the mandatory SHA-256 implementation.
     *
     * @return fresh digest engine
     * @throws IllegalStateException if a conforming JDK lacks SHA-256
     */
    @NotNull
    private static MessageDigest newSha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is unavailable", failure);
        }
    }

    /**
     * Rejects target operations outside the open state.
     *
     * @throws IllegalStateException if finished or closed
     */
    private void ensureOpen() {
        if (this.state != State.OPEN) {
            throw new IllegalStateException("output target is "
                    + this.state.name().toLowerCase(Locale.ROOT));
        }
    }

    /**
     * Stores one accepted entry's owned bytes and semantically inert kind.
     *
     * @param bytes owned entry bytes
     * @param kind effective kind retained for future inspection or policy
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ArrayRecordComponent")
    private record EntryData(byte @NotNull [] bytes, @NotNull OutputKind kind) {
    }

    /**
     * Counts compressed archive bytes while forwarding them to the digest stream.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class CountingOutputStream extends FilterOutputStream {

        /**
         * Number of bytes successfully forwarded.
         */
        private long count;

        /**
         * Wraps the digesting temporary-file stream.
         *
         * @param output destination stream
         */
        private CountingOutputStream(@NotNull final OutputStream output) {
            super(output);
        }

        /**
         * Forwards and counts one byte.
         *
         * @param value low eight bits to write
         * @throws IOException if the destination rejects the byte
         */
        @Override
        public void write(final int value) throws IOException {
            this.out.write(value);
            this.count++;
        }

        /**
         * Forwards and counts one byte range without double-counting through {@link #write(int)}.
         *
         * @param bytes source array
         * @param offset first byte offset
         * @param length byte count
         * @throws IOException if the destination rejects the bytes
         */
        @Override
        public void write(@NotNull final byte @NotNull [] bytes,
                final int offset,
                final int length) throws IOException {
            this.out.write(bytes, offset, length);
            this.count += length;
        }

        /**
         * Returns the number of bytes forwarded so far.
         *
         * @return non-negative byte count
         */
        private long count() {
            return this.count;
        }
    }

    /**
     * Enumerates the archive target lifecycle.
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
         * Finish attempted archive publication.
         */
        FINISHED,
        /**
         * Close was called.
         */
        CLOSED
    }
}

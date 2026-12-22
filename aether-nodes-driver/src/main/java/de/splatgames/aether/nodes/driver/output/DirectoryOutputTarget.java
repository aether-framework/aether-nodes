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

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Publishes committed outputs through sibling temporary files and cleans only manifest-recorded stale paths.
 *
 * <p>Every lifecycle and commit operation synchronizes on one private lock. The target is package-private because
 * callers construct it through {@link OutputTarget#directory(Path)}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirectoryOutputTarget implements OutputTarget {

    /**
     * Reservation reason for the private metadata directory.
     */
    @NotNull
    private static final String RESERVED_REASON =
            "the directory .aether-nodes is reserved for the output manifest and the build cache";

    /**
     * Absolute normalized output root without eager file-system access.
     */
    @NotNull
    private final Path root;

    /**
     * Serializes lifecycle, commit, and finish operations.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Claims output paths and reserves the metadata directory.
     */
    @NotNull
    private final CommitLedger ledger = new CommitLedger(DirectoryOutputTarget::reservedReason);

    /**
     * Successfully written or unchanged entries for the next manifest.
     */
    @NotNull
    private final TreeMap<OutputPath, OutputManifest.Entry> committed = new TreeMap<>();

    /**
     * Current single-build lifecycle state.
     */
    @NotNull
    private State state = State.OPEN;

    /**
     * Creates an open target without touching its root.
     *
     * @param root output root
     * @throws NullPointerException if {@code root} is {@code null}
     */
    DirectoryOutputTarget(@NotNull final Path root) {
        this.root = Objects.requireNonNull(root, "root").toAbsolutePath().normalize();
    }

    /**
     * Begins one buffered directory transaction.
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
     * Removes recorded stale outputs and replaces the deterministic manifest.
     *
     * <p>Paths that cannot be removed safely, including paths protected by a case-fold-equivalent current output,
     * remain in the journal and are retried by a later build.
     *
     * @return sorted removed paths and ordered warning or metadata-write diagnostics
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    @Override
    public CleanupReport finish() {
        synchronized (this.lock) {
            this.ensureOpen();
            final List<Diagnostic> problems = new ArrayList<>();
            final Path manifest = this.root.resolve(OutputManifest.MANIFEST_PATH);
            final Path journal = this.root.resolve(OutputManifest.JOURNAL_PATH);
            final OutputManifest.Load previous = OutputManifest.readManifest(manifest);
            final OutputManifest.Load journaled = OutputManifest.readJournal(journal);
            if (previous.invalid()) {
                problems.add(OutputDiagnostics.unreadableManifest(OutputManifest.MANIFEST_PATH));
            }
            if (journaled.invalid()) {
                problems.add(OutputDiagnostics.unreadableManifest(OutputManifest.JOURNAL_PATH));
            }

            final TreeSet<OutputPath> stale = new TreeSet<>(previous.paths());
            stale.addAll(journaled.paths());
            stale.removeAll(this.committed.keySet());
            final Set<String> committedFolds = new HashSet<>();
            for (final OutputPath path : this.committed.keySet()) {
                committedFolds.add(CaseFold.foldPath(path.value()));
            }

            final List<OutputPath> removed = new ArrayList<>();
            final TreeSet<OutputPath> retainedStale = new TreeSet<>();
            for (final OutputPath path : stale) {
                if (committedFolds.contains(CaseFold.foldPath(path.value()))
                        || !this.removeStale(path, removed, problems)) {
                    retainedStale.add(path);
                }
            }

            boolean metadataWritten = true;
            if (!this.committed.isEmpty() || previous.existed()) {
                try {
                    writeManifest(manifest, OutputManifest.bytes(this.committed));
                } catch (final IOException | SecurityException failure) {
                    problems.add(OutputDiagnostics.unwritable(
                            OutputManifest.MANIFEST_PATH, IoReasons.of(failure)));
                    metadataWritten = false;
                }
            }
            if (metadataWritten) {
                try {
                    OutputManifest.replaceJournal(journal, retainedStale);
                } catch (final IOException | SecurityException failure) {
                    problems.add(OutputDiagnostics.unwritable(
                            OutputManifest.JOURNAL_PATH, IoReasons.of(failure)));
                }
            }
            this.state = State.FINISHED;
            final DiagnosticList diagnostics = problems.isEmpty()
                    ? DiagnosticList.empty() : DiagnosticList.of(problems);
            return new CleanupReport(removed, diagnostics);
        }
    }

    /**
     * Closes the target idempotently without cleaning or publishing further output.
     */
    @Override
    public void close() {
        synchronized (this.lock) {
            this.state = State.CLOSED;
        }
    }

    /**
     * Validates and writes one transaction under the target lock.
     *
     * @param transaction open transaction
     * @return commit report containing at most one I/O failure
     * @throws IllegalStateException if the target is finished or closed
     */
    @NotNull
    private CommitReport commit(@NotNull final BufferedTransaction transaction) {
        synchronized (this.lock) {
            this.ensureOpen();
            final SortedMap<OutputPath, byte[]> outputs = transaction.contents();
            final DiagnosticList collisions = this.ledger.check(transaction.jobId(), new TreeSet<>(outputs.keySet()));
            if (!collisions.isEmpty()) {
                return new CommitReport(List.of(), List.of(), new TreeMap<>(), collisions);
            }
            this.ledger.register(transaction.jobId(), outputs.keySet());
            final List<OutputPath> written = new ArrayList<>();
            final List<OutputPath> unchanged = new ArrayList<>();
            final TreeMap<OutputPath, Digest> digests = new TreeMap<>();
            final List<Diagnostic> problems = new ArrayList<>();
            for (final Map.Entry<OutputPath, byte[]> item : outputs.entrySet()) {
                final OutputPath path = item.getKey();
                final byte[] bytes = item.getValue();
                final Digest digest = Digest.of(bytes);
                final OutputKind kind = transaction.kindOf(path);
                final boolean accepted = this.writeOne(
                        transaction.jobId(), path, bytes, digest, kind, written, unchanged, problems);
                if (!accepted) {
                    break;
                }
                digests.put(path, digest);
            }
            final DiagnosticList diagnostics = problems.isEmpty()
                    ? DiagnosticList.empty() : DiagnosticList.of(problems);
            return new CommitReport(written, unchanged, digests, diagnostics);
        }
    }

    /**
     * Writes or retains one path and records successful manifest metadata.
     *
     * @param jobId committing job id
     * @param path portable output path
     * @param bytes output bytes
     * @param digest content digest
     * @param kind effective output kind
     * @param written changed-path destination
     * @param unchanged unchanged-path destination
     * @param problems failure destination
     * @return whether the caller may continue with later paths
     */
    private boolean writeOne(@NotNull final String jobId,
            @NotNull final OutputPath path,
            @NotNull final byte @NotNull [] bytes,
            @NotNull final Digest digest,
            @NotNull final OutputKind kind,
            @NotNull final List<OutputPath> written,
            @NotNull final List<OutputPath> unchanged,
            @NotNull final List<Diagnostic> problems) {
        final Path target;
        try {
            target = AtomicFiles.resolveBelow(this.root, path.value());
        } catch (final InvalidPathException failure) {
            problems.add(OutputDiagnostics.unwritable(path.value(), IoReasons.of(failure)));
            return false;
        }
        try {
            try {
                Files.createDirectories(target.getParent());
            } catch (final FileAlreadyExistsException _) {
                problems.add(OutputDiagnostics.unwritable(path.value(), "Not a directory"));
                return false;
            }
            if (AtomicFiles.unchanged(target, bytes.length, digest)) {
                if (kind == OutputKind.EXECUTABLE) {
                    AtomicFiles.addOwnerExecute(target);
                }
                unchanged.add(path);
                this.committed.put(path, new OutputManifest.Entry(jobId, digest, kind));
                return true;
            }
            try {
                OutputManifest.appendJournal(this.root.resolve(OutputManifest.JOURNAL_PATH), path);
            } catch (final IOException | SecurityException failure) {
                problems.add(OutputDiagnostics.unwritable(
                        OutputManifest.JOURNAL_PATH, IoReasons.of(failure)));
                return false;
            }
            final AtomicFiles.TempOutput tempOutput = AtomicFiles.createTemp(target.getParent());
            final Path temp = tempOutput.path();
            try {
                try (OutputStream stream = tempOutput.stream()) {
                    stream.write(bytes);
                }
                if (kind == OutputKind.EXECUTABLE) {
                    AtomicFiles.addOwnerExecute(temp);
                }
                AtomicFiles.move(temp, target);
            } catch (final IOException | SecurityException failure) {
                AtomicFiles.deleteBestEffort(temp);
                throw failure;
            }
            written.add(path);
            this.committed.put(path, new OutputManifest.Entry(jobId, digest, kind));
            return true;
        } catch (final IOException | SecurityException failure) {
            problems.add(OutputDiagnostics.unwritable(path.value(), IoReasons.of(failure)));
            return false;
        }
    }

    /**
     * Deletes one recorded stale path without traversing a parent symbolic link.
     *
     * @param path stale path
     * @param removed successful deletion destination
     * @param problems warning destination
     * @return whether the stale path no longer needs retrying
     */
    private boolean removeStale(@NotNull final OutputPath path,
            @NotNull final List<OutputPath> removed,
            @NotNull final List<Diagnostic> problems) {
        try {
            final Path target = AtomicFiles.resolveBelow(this.root, path.value());
            Path parent = this.root;
            final int finalIndex = target.getNameCount() - 1;
            final int rootNames = this.root.getNameCount();
            for (int index = rootNames; index < finalIndex; index++) {
                parent = parent.resolve(target.getName(index));
                try {
                    final BasicFileAttributes attributes = Files.readAttributes(
                            parent, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                    if (attributes.isSymbolicLink()) {
                        problems.add(OutputDiagnostics.staleNotRemoved(
                                path, "a parent directory is a symbolic link"));
                        return false;
                    }
                } catch (final NoSuchFileException _) {
                    break;
                }
            }
            final BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(target, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (final NoSuchFileException _) {
                return true;
            }
            if (attributes.isDirectory()) {
                problems.add(OutputDiagnostics.staleNotRemoved(path, "it is a directory"));
                return false;
            }
            if (Files.deleteIfExists(target)) {
                removed.add(path);
            }
            return true;
        } catch (final IOException | SecurityException | InvalidPathException failure) {
            problems.add(OutputDiagnostics.staleNotRemoved(path, IoReasons.of(failure)));
            return false;
        }
    }

    /**
     * Writes the manifest only when its existing regular-file bytes differ.
     *
     * @param manifest final manifest path
     * @param bytes deterministic manifest bytes
     * @throws IOException if directory creation, writing, or replacement fails
     */
    private static void writeManifest(@NotNull final Path manifest,
            @NotNull final byte @NotNull [] bytes) throws IOException {
        Files.createDirectories(manifest.getParent());
        final Digest digest = Digest.of(bytes);
        if (AtomicFiles.unchanged(manifest, bytes.length, digest)) {
            return;
        }
        final AtomicFiles.TempOutput tempOutput = AtomicFiles.createTemp(manifest.getParent());
        final Path temp = tempOutput.path();
        try {
            try (OutputStream stream = tempOutput.stream()) {
                stream.write(bytes);
            }
            AtomicFiles.move(temp, manifest);
        } catch (final IOException | SecurityException failure) {
            AtomicFiles.deleteBestEffort(temp);
            throw failure;
        }
    }

    /**
     * Returns the metadata reservation reason for a path below the private first segment.
     *
     * @param path candidate output path
     * @return reservation reason, or {@code null}
     */
    @org.jetbrains.annotations.Nullable
    private static String reservedReason(@NotNull final OutputPath path) {
        final String value = path.value();
        final int slash = value.indexOf('/');
        final String first = slash < 0 ? value : value.substring(0, slash);
        return CaseFold.foldPath(first).equals(".aether-nodes") ? RESERVED_REASON : null;
    }

    /**
     * Rejects target operations outside the open build state.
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
     * Enumerates the directory target lifecycle.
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
         * Finish completed.
         */
        FINISHED,
        /**
         * Close was called.
         */
        CLOSED
    }
}

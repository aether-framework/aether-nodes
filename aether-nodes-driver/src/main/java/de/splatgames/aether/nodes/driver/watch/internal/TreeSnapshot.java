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

package de.splatgames.aether.nodes.driver.watch.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Captures bounded watched-tree metadata and content digests for change verification.
 *
 * <p>Scans are iterative, deterministic, and never follow directory symbolic links below an operand root. File links
 * are followed so their target bytes are hashed under the link path. A stat shortcut avoids rehashing unchanged old
 * files; files modified near scan time are always hashed to guard coarse or restored timestamps. Values are immutable
 * and safe for concurrent reads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TreeSnapshot {

    /**
     * Maximum number of file and directory entries retained by one snapshot.
     */
    public static final int MAX_ENTRIES = 1_048_576;

    /**
     * Window in which equal stat data is considered too recent to trust.
     */
    @NotNull
    public static final Duration RACY_WINDOW = Duration.ofSeconds(2);

    /**
     * Empty metadata timestamp used only when stat itself fails.
     */
    @NotNull
    private static final FileTime UNKNOWN_TIME = FileTime.fromMillis(0L);

    /**
     * Tracked files in absolute-path order.
     */
    @NotNull
    private final SortedMap<Path, FileEntry> files;

    /**
     * Tracked and registered directories with provider file keys.
     */
    @NotNull
    private final SortedMap<Path, Object> directoryKeys;

    /**
     * Records that the deterministic walk omitted entries at its cap.
     */
    private final boolean truncated;

    /**
     * Stores immutable copies of one completed scan.
     *
     * @param files tracked file entries
     * @param directoryKeys tracked directories and provider identities
     * @param truncated whether entries were omitted at the configured cap
     */
    private TreeSnapshot(@NotNull final SortedMap<Path, FileEntry> files,
            @NotNull final SortedMap<Path, Object> directoryKeys,
            final boolean truncated) {
        this.files = Collections.unmodifiableSortedMap(new TreeMap<>(files));
        this.directoryKeys = Collections.unmodifiableSortedMap(new TreeMap<>(directoryKeys));
        this.truncated = truncated;
    }

    /**
     * Scans one fixed watch scope and compares it with an optional prior snapshot.
     *
     * <p>Directory registration occurs before each new directory is listed. Registration failures for vanished paths
     * skip those paths, access denial skips only watching that directory, and another I/O failure is propagated so the
     * session can switch to polling. Listing failures preserve the prior subtree rather than reporting removals.
     *
     * @param scope fixed operand and exclusion scope
     * @param previous prior snapshot, or {@code null} for a baseline
     * @param forceRegister created directory hints that must be registered again
     * @param registerAll whether every encountered directory must be registered
     * @param registrar directory registration callback
     * @param clock wall clock sampled once for racy-file classification
     * @param cancellation token polled during walking and hashing
     * @return immutable new snapshot and sorted paths whose content state changed
     * @throws NullPointerException if a non-null argument requirement is violated
     * @throws IOException if non-recoverable directory registration fails
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Blocking
    @NotNull
    public static Scan scan(@NotNull final WatchScope scope,
            @Nullable final TreeSnapshot previous,
            @NotNull final Set<Path> forceRegister,
            final boolean registerAll,
            @NotNull final Registrar registrar,
            @NotNull final InstantSource clock,
            @NotNull final Cancellation cancellation) throws IOException {
        return scan(
                scope,
                previous,
                forceRegister,
                registerAll,
                registrar,
                clock,
                cancellation,
                MAX_ENTRIES);
    }

    /**
     * Scans with a smaller entry limit for boundary tests.
     *
     * @param scope fixed operand and exclusion scope
     * @param previous prior snapshot, or {@code null}
     * @param forceRegister directories forced to register
     * @param registerAll whether every directory is registered
     * @param registrar registration callback
     * @param clock wall clock
     * @param cancellation cancellation token
     * @param maxEntries positive test entry cap
     * @return immutable scan result
     * @throws NullPointerException if a non-null argument requirement is violated
     * @throws IllegalArgumentException if {@code maxEntries} is not positive
     * @throws IOException if non-recoverable registration fails
     */
    @NotNull
    static Scan scan(@NotNull final WatchScope scope,
            @Nullable final TreeSnapshot previous,
            @NotNull final Set<Path> forceRegister,
            final boolean registerAll,
            @NotNull final Registrar registrar,
            @NotNull final InstantSource clock,
            @NotNull final Cancellation cancellation,
            final int maxEntries) throws IOException {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(forceRegister, "forceRegister");
        Objects.requireNonNull(registrar, "registrar");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(cancellation, "cancellation");
        if (maxEntries <= 0) {
            throw new IllegalArgumentException("maxEntries must be positive: " + maxEntries);
        }
        final Walker walker = new Walker(
                scope,
                previous,
                Set.copyOf(forceRegister),
                registerAll,
                registrar,
                clock.instant(),
                cancellation,
                maxEntries);
        return walker.scan();
    }

    /**
     * Returns every tracked directory in absolute path order.
     *
     * @return immutable sorted directory paths
     */
    @NotNull
    public @Unmodifiable SortedSet<Path> directories() {
        return Collections.unmodifiableSortedSet(new TreeSet<>(this.directoryKeys.keySet()));
    }

    /**
     * Returns the number of tracked files and directories.
     *
     * @return value from zero through {@link #MAX_ENTRIES}
     */
    public int size() {
        return this.files.size() + this.directoryKeys.size();
    }

    /**
     * Reports whether the scan omitted entries at its configured bound.
     *
     * @return whether later walk entries are unknown
     */
    public boolean truncated() {
        return this.truncated;
    }

    /**
     * Registers one absolute directory before it is listed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Registrar {

        /**
         * Registers a directory for direct-entry change hints.
         *
         * @param directory absolute normalized directory
         * @throws IOException if registration fails
         */
        void register(@NotNull final Path directory) throws IOException;
    }

    /**
     * Carries one immutable snapshot and its verified changed file paths.
     *
     * @param snapshot completed snapshot
     * @param changed immutable absolute paths in deterministic order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Scan(@NotNull TreeSnapshot snapshot, @NotNull @Unmodifiable SortedSet<Path> changed) {

        /**
         * Copies the changed set into an immutable sorted value.
         *
         * @param snapshot completed snapshot
         * @param changed changed paths
         * @throws NullPointerException if an argument is {@code null}
         */
        public Scan(@NotNull final TreeSnapshot snapshot, @NotNull final SortedSet<Path> changed) {
            this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
            this.changed = Collections.unmodifiableSortedSet(new TreeSet<>(
                    Objects.requireNonNull(changed, "changed")));
        }
    }

    /**
     * Performs one mutable scan before publishing immutable maps.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Walker {

        /**
         * Fixed scope and exclusions.
         */
        @NotNull
        private final WatchScope scope;

        /**
         * Prior immutable snapshot, or null for a baseline.
         */
        @Nullable
        private final TreeSnapshot previous;

        /**
         * Directory hints requiring registration.
         */
        @NotNull
        private final Set<Path> forceRegister;

        /**
         * Whether every encountered directory is registered.
         */
        private final boolean registerAll;

        /**
         * Registration callback owned by the current change source.
         */
        @NotNull
        private final Registrar registrar;

        /**
         * Inclusive threshold at which timestamps are considered racy.
         */
        @NotNull
        private final Instant racyThreshold;

        /**
         * Cancellation token checked during every input-shaped loop.
         */
        @NotNull
        private final Cancellation cancellation;

        /**
         * Positive file-plus-directory cap.
         */
        private final int maxEntries;

        /**
         * Mutable tracked files.
         */
        @NotNull
        private final SortedMap<Path, FileEntry> files = new TreeMap<>();

        /**
         * Mutable tracked directories.
         */
        @NotNull
        private final SortedMap<Path, Object> directories = new TreeMap<>();

        /**
         * Verified changed file paths.
         */
        @NotNull
        private final SortedSet<Path> changed = new TreeSet<>();

        /**
         * Number of listed or explicit entries since the last periodic cancellation check.
         */
        private int visited;

        /**
         * Roots whose current entries were not visited after the scan reached its tracking cap.
         */
        @NotNull
        private final TreeSet<Path> unknownRoots = new TreeSet<>();

        /**
         * Records that at least one entry was omitted.
         */
        private boolean truncated;

        /**
         * Creates one run-local walker.
         *
         * @param scope fixed watch scope
         * @param previous prior snapshot
         * @param forceRegister forced directory registrations
         * @param registerAll register-all flag
         * @param registrar registration callback
         * @param scanStart scan timestamp
         * @param cancellation cancellation token
         * @param maxEntries positive cap
         */
        private Walker(@NotNull final WatchScope scope,
                @Nullable final TreeSnapshot previous,
                @NotNull final Set<Path> forceRegister,
                final boolean registerAll,
                @NotNull final Registrar registrar,
                @NotNull final Instant scanStart,
                @NotNull final Cancellation cancellation,
                final int maxEntries) {
            this.scope = scope;
            this.previous = previous;
            this.forceRegister = forceRegister;
            this.registerAll = registerAll;
            this.registrar = registrar;
            this.racyThreshold = scanStart.minus(RACY_WINDOW);
            this.cancellation = cancellation;
            this.maxEntries = maxEntries;
        }

        /**
         * Walks directory roots, then explicit files, and accounts for removals.
         *
         * @return immutable completed scan
         * @throws IOException if registration fails
         */
        @NotNull
        private Scan scan() throws IOException {
            final List<Path> roots = this.scope.directories();
            for (int index = 0; index < roots.size(); index++) {
                if (this.full()) {
                    this.truncated = true;
                    this.unknownRoots.addAll(roots.subList(index, roots.size()));
                    break;
                }
                this.walkRoot(roots.get(index));
            }
            final List<Path> explicitFiles = this.scope.files();
            for (int index = 0; index < explicitFiles.size(); index++) {
                if (this.full()) {
                    this.truncated = true;
                    this.unknownRoots.addAll(explicitFiles.subList(index, explicitFiles.size()));
                    break;
                }
                this.scanExplicit(explicitFiles.get(index));
            }
            this.findRemoved();
            final TreeSnapshot snapshot = new TreeSnapshot(this.files, this.directories, this.truncated);
            return new Scan(snapshot, this.previous == null ? new TreeSet<>() : this.changed);
        }

        /**
         * Performs a sorted depth-first iterative walk of one directory operand.
         *
         * @param root absolute directory operand
         * @throws IOException if registration fails
         */
        private void walkRoot(@NotNull final Path root) throws IOException {
            final ArrayDeque<Task> pending = new ArrayDeque<>();
            pending.addLast(new Task(this.governingRoot(root), root, true));
            while (!pending.isEmpty()) {
                if (this.full()) {
                    this.truncated = true;
                    for (final Task task : pending) {
                        this.unknownRoots.add(task.path());
                    }
                    return;
                }
                final Task task = pending.removeLast();
                this.processTask(task, pending);
            }
        }

        /**
         * Selects the first operand root that contains a later, possibly nested operand.
         *
         * <p>Keeping the first root preserves its reserved and metadata pruning when a nested operand revisits a
         * subtree that the earlier walk deliberately omitted.
         *
         * @param operand directory operand about to be walked
         * @return first containing operand root
         */
        @NotNull
        private Path governingRoot(@NotNull final Path operand) {
            final List<Path> roots = this.scope.directories();
            for (int index = 0; index < roots.size(); index++) {
                if ((index & 255) == 0) {
                    this.cancellation.checkCancelled();
                }
                final Path candidate = roots.get(index);
                if (operand.startsWith(candidate)) {
                    return candidate;
                }
            }
            return operand;
        }

        /**
         * Classifies one walk task without following non-root directory links.
         *
         * @param task pending path and governing root
         * @param pending depth-first task stack
         * @throws IOException if registration fails
         */
        private void processTask(@NotNull final Task task,
                @NotNull final ArrayDeque<Task> pending) throws IOException {
            final BasicFileAttributes attributes;
            try {
                attributes = task.rootOperand()
                        ? Files.readAttributes(task.path(), BasicFileAttributes.class)
                        : Files.readAttributes(
                                task.path(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
            } catch (final NoSuchFileException _) {
                return;
            } catch (final IOException _) {
                this.carrySubtree(task.path());
                return;
            }
            if (attributes.isDirectory()) {
                this.scanDirectory(task.root(), task.path(), attributes.fileKey(), pending);
                return;
            }
            if (!task.rootOperand() && attributes.isSymbolicLink() && Files.isDirectory(task.path())) {
                return;
            }
            this.scanFile(task.root(), task.path());
        }

        /**
         * Registers, tracks, and lists one directory before scheduling its children.
         *
         * @param root governing operand root
         * @param directory current directory
         * @param fileKey provider directory identity
         * @param pending depth-first task stack
         * @throws IOException if registration fails for a reason other than disappearance or access denial
         */
        private void scanDirectory(@NotNull final Path root,
                @NotNull final Path directory,
                @Nullable final Object fileKey,
                @NotNull final ArrayDeque<Task> pending) throws IOException {
            this.cancellation.checkCancelled();
            if (this.scope.prunedDirectory(root, directory) || this.directories.containsKey(directory)) {
                return;
            }
            if (this.full()) {
                this.truncated = true;
                return;
            }
            if (this.mustRegister(directory, fileKey)) {
                try {
                    this.registrar.register(directory);
                } catch (final NoSuchFileException | NotDirectoryException _) {
                    return;
                } catch (final AccessDeniedException _) {
                    // An unreadable directory is skipped without abandoning the platform source.
                }
            }
            this.addDirectory(directory, fileKey);
            final Listed listed;
            try {
                listed = this.list(directory, this.maxEntries - this.size());
            } catch (final IOException _) {
                this.carrySubtree(directory);
                return;
            }
            if (listed.truncated()) {
                this.truncated = true;
                this.unknownRoots.add(directory);
            }
            final List<Path> entries = listed.entries();
            for (int index = entries.size() - 1; index >= 0; index--) {
                pending.addLast(new Task(root, entries.get(index), false));
            }
        }

        /**
         * Registers an explicit file's parent, then stats and hashes the file itself.
         *
         * @param file explicit file or missing operand
         * @throws IOException if parent registration fails
         */
        private void scanExplicit(@NotNull final Path file) throws IOException {
            this.tick();
            final Path parent = file.getParent();
            if (parent == null || !this.ensureParent(parent)) {
                return;
            }
            this.scanFile(parent, file);
        }

        /**
         * Tracks and registers an explicit file's parent without listing siblings.
         *
         * @param parent absolute parent directory
         * @return whether the parent exists as a directory
         * @throws IOException if registration fails
         */
        private boolean ensureParent(@NotNull final Path parent) throws IOException {
            if (this.directories.containsKey(parent)) {
                return true;
            }
            this.cancellation.checkCancelled();
            final BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(parent, BasicFileAttributes.class);
            } catch (final NoSuchFileException _) {
                return false;
            } catch (final IOException _) {
                return false;
            }
            if (!attributes.isDirectory()) {
                return false;
            }
            if (this.full()) {
                this.truncated = true;
                return false;
            }
            if (this.mustRegister(parent, attributes.fileKey())) {
                try {
                    this.registrar.register(parent);
                } catch (final NoSuchFileException | NotDirectoryException _) {
                    return false;
                } catch (final AccessDeniedException _) {
                    // Continue to stat an explicit file even when its parent cannot be watched.
                }
            }
            this.addDirectory(parent, attributes.fileKey());
            return true;
        }

        /**
         * Stats one relevant file path, applies the stat shortcut, and hashes when required.
         *
         * @param root governing operand root or explicit-file parent
         * @param file absolute file path
         */
        private void scanFile(@NotNull final Path root, @NotNull final Path file) {
            if (this.scope.excludedFile(root, file) || this.files.containsKey(file)) {
                return;
            }
            if (this.full()) {
                this.truncated = true;
                return;
            }
            this.tick();
            final FileEntry prior = this.previous == null ? null : this.previous.files.get(file);
            final BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(file, BasicFileAttributes.class);
            } catch (final NoSuchFileException _) {
                return;
            } catch (final IOException _) {
                final FileEntry unreadable = new FileEntry(
                        0L, UNKNOWN_TIME, null, null, true, EntryKind.UNREADABLE);
                this.addFile(file, unreadable);
                this.recordChange(file, prior, unreadable);
                return;
            }
            final boolean racyNow = !attributes.lastModifiedTime().toInstant().isBefore(this.racyThreshold);
            if (prior != null
                    && prior.kind() == EntryKind.FILE
                    && attributes.isRegularFile()
                    && prior.size() == attributes.size()
                    && prior.modified().equals(attributes.lastModifiedTime())
                    && Objects.equals(prior.fileKey(), attributes.fileKey())
                    && !prior.racy()) {
                this.addFile(file, prior);
                return;
            }
            final FileEntry current;
            if (attributes.isRegularFile()) {
                current = this.regularFile(file, attributes, racyNow);
            } else {
                current = new FileEntry(
                        0L,
                        attributes.lastModifiedTime(),
                        attributes.fileKey(),
                        null,
                        racyNow,
                        EntryKind.OTHER);
            }
            this.addFile(file, current);
            this.recordChange(file, prior, current);
        }

        /**
         * Hashes one regular file to establish or refresh its content identity.
         *
         * @param file absolute file path
         * @param attributes followed file metadata
         * @param racyNow whether its timestamp lies in the guard window
         * @return tracked regular or unreadable entry
         */
        @NotNull
        private FileEntry regularFile(@NotNull final Path file,
                @NotNull final BasicFileAttributes attributes,
                final boolean racyNow) {
            try {
                final Digest digest = Digest.ofFile(file, this.cancellation);
                return new FileEntry(
                        attributes.size(),
                        attributes.lastModifiedTime(),
                        attributes.fileKey(),
                        digest,
                        racyNow,
                        EntryKind.FILE);
            } catch (final IOException _) {
                return new FileEntry(
                        attributes.size(),
                        attributes.lastModifiedTime(),
                        attributes.fileKey(),
                        null,
                        racyNow,
                        EntryKind.UNREADABLE);
            }
        }

        /**
         * Applies file-kind and digest comparison rules to one retained path.
         *
         * @param file absolute file path
         * @param prior prior entry, or {@code null}
         * @param current new entry
         */
        private void recordChange(@NotNull final Path file,
                @Nullable final FileEntry prior,
                @NotNull final FileEntry current) {
            if (this.previous == null) {
                return;
            }
            if (prior == null || prior.kind() != current.kind()) {
                this.changed.add(file);
                return;
            }
            final boolean differs = switch (current.kind()) {
                case FILE -> prior.digest() == null || !Objects.equals(prior.digest(), current.digest());
                case UNREADABLE -> false;
                case OTHER -> !prior.modified().equals(current.modified())
                        || !Objects.equals(prior.fileKey(), current.fileKey());
            };
            if (differs) {
                this.changed.add(file);
            }
        }

        /**
         * Carries a prior subtree unchanged when current listing or metadata is unavailable.
         *
         * @param directory unavailable directory or subtree root
         */
        private void carrySubtree(@NotNull final Path directory) {
            if (this.previous == null) {
                return;
            }
            final Iterator<Map.Entry<Path, Object>> directories = subtreeEntries(
                    this.previous.directoryKeys, directory).entrySet().iterator();
            final Iterator<Map.Entry<Path, FileEntry>> files = subtreeEntries(
                    this.previous.files, directory).entrySet().iterator();
            Map.Entry<Path, Object> nextDirectory = directories.hasNext() ? directories.next() : null;
            Map.Entry<Path, FileEntry> nextFile = files.hasNext() ? files.next() : null;
            while (nextDirectory != null || nextFile != null) {
                final boolean directoryNext = nextFile == null
                        || nextDirectory != null && nextDirectory.getKey().compareTo(nextFile.getKey()) < 0;
                final Path path;
                if (directoryNext) {
                    final Map.Entry<Path, Object> entry = Objects.requireNonNull(nextDirectory, "nextDirectory");
                    path = entry.getKey();
                    if (!path.equals(directory) && path.startsWith(directory)) {
                        if (this.full()) {
                            this.truncated = true;
                            return;
                        }
                        this.addDirectory(path, entry.getValue());
                    }
                    nextDirectory = directories.hasNext() ? directories.next() : null;
                } else {
                    final Map.Entry<Path, FileEntry> entry = Objects.requireNonNull(nextFile, "nextFile");
                    path = entry.getKey();
                    if (!path.equals(directory) && path.startsWith(directory)) {
                        if (this.full()) {
                            this.truncated = true;
                            return;
                        }
                        this.addFile(path, entry.getValue());
                    }
                    nextFile = files.hasNext() ? files.next() : null;
                }
            }
        }

        /**
         * Narrows a path-ordered snapshot map to the bounded interval that can contain a subtree.
         *
         * <p>Every descendant begins with the platform separator, which sorts below the maximal character appended to
         * the final name segment. The range can also include similarly prefixed siblings; callers verify
         * {@link Path#startsWith(Path)} before retaining an entry.
         *
         * @param <T> snapshot entry value type
         * @param paths path-ordered snapshot entries
         * @param directory subtree root
         * @return a bounded view containing every possible descendant
         */
        @NotNull
        private static <T> SortedMap<Path, T> subtreeEntries(@NotNull final SortedMap<Path, T> paths,
                @NotNull final Path directory) {
            final Path name = directory.getFileName();
            if (name == null) {
                return paths.tailMap(directory);
            }
            final Path end = directory.resolveSibling(name + "￿");
            return paths.subMap(directory, end);
        }

        /**
         * Adds prior file paths absent from the new scan unless truncation leaves them unknown.
         */
        private void findRemoved() {
            if (this.previous == null) {
                return;
            }
            for (final Path path : this.previous.files.keySet()) {
                if (this.files.containsKey(path)) {
                    continue;
                }
                if (this.truncated && this.unknownAfterTruncation(path)) {
                    continue;
                }
                this.changed.add(path);
            }
        }

        /**
         * Tests whether a prior path lies at or below a root the current truncated walk did not visit.
         *
         * @param path prior file path
         * @return whether the path must remain unknown rather than be reported removed
         */
        private boolean unknownAfterTruncation(@NotNull final Path path) {
            final Path root = this.unknownRoots.floor(path);
            return root != null && path.startsWith(root);
        }

        /**
         * Lists the lexicographically first bounded direct entries with bounded memory.
         *
         * @param directory directory to list
         * @param capacity maximum direct entries that could still be reached
         * @return sorted bounded entries and whether later names were omitted
         * @throws IOException if opening or iterating the directory fails
         */
        @NotNull
        private Listed list(@NotNull final Path directory, final int capacity) throws IOException {
            if (capacity <= 0) {
                return new Listed(List.of(), true);
            }
            final Comparator<Path> order = Comparator
                    .comparing((Path path) -> path.getFileName().toString())
                    .thenComparing(Path::toString);
            final PriorityQueue<Path> smallest = new PriorityQueue<>(Math.min(capacity, 64), order.reversed());
            boolean omitted = false;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
                for (final Path entry : stream) {
                    this.tick();
                    if (smallest.size() < capacity) {
                        smallest.add(entry);
                    } else if (order.compare(entry, Objects.requireNonNull(smallest.peek(), "largest")) < 0) {
                        smallest.remove();
                        smallest.add(entry);
                        omitted = true;
                    } else {
                        omitted = true;
                    }
                }
            } catch (final DirectoryIteratorException exception) {
                throw exception.getCause();
            }
            final List<Path> entries = new ArrayList<>(smallest);
            entries.sort(order);
            return new Listed(List.copyOf(entries), omitted);
        }

        /**
         * Tests whether current registration state requires another registrar call.
         *
         * @param directory encountered directory
         * @param fileKey current provider identity
         * @return whether registration is required before listing
         */
        private boolean mustRegister(@NotNull final Path directory, @Nullable final Object fileKey) {
            return this.registerAll
                    || this.previous == null
                    || !this.previous.directoryKeys.containsKey(directory)
                    || !Objects.equals(this.previous.directoryKeys.get(directory), fileKey)
                    || this.forceRegister.contains(directory);
        }

        /**
         * Adds one directory when the current scan has not already retained it.
         *
         * @param directory directory path
         * @param fileKey provider identity
         */
        private void addDirectory(@NotNull final Path directory, @Nullable final Object fileKey) {
            if (!this.directories.containsKey(directory)) {
                this.directories.put(directory, fileKey);
            }
        }

        /**
         * Adds one file when the current scan has not already retained it.
         *
         * @param file file path
         * @param entry tracked state
         */
        private void addFile(@NotNull final Path file, @NotNull final FileEntry entry) {
            if (!this.files.containsKey(file)) {
                this.files.put(file, entry);
            }
        }

        /**
         * Polls cancellation after each bounded group of 256 visited entries.
         */
        private void tick() {
            this.visited++;
            if ((this.visited & 255) == 0) {
                this.cancellation.checkCancelled();
            }
        }

        /**
         * Returns the current tracked file-plus-directory count.
         *
         * @return mutable scan size
         */
        private int size() {
            return this.files.size() + this.directories.size();
        }

        /**
         * Reports whether no further entry may be retained.
         *
         * @return whether the configured cap has been reached
         */
        private boolean full() {
            return this.size() >= this.maxEntries;
        }
    }

    /**
     * Classifies one tracked non-directory path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum EntryKind {

        /**
         * Regular file with a verified content digest.
         */
        FILE,

        /**
         * Regular path whose bytes could not be read.
         */
        UNREADABLE,

        /**
         * Non-regular path that must never be opened for hashing.
         */
        OTHER
    }

    /**
     * Stores tracked file metadata and optional content identity.
     *
     * @param size followed regular-file size, otherwise zero
     * @param modified followed last-modified time
     * @param fileKey provider identity, or {@code null}
     * @param digest SHA-256 content identity, or {@code null}
     * @param racy whether stat equality must not be trusted
     * @param kind tracked path kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FileEntry(long size,
            @NotNull FileTime modified,
            @Nullable Object fileKey,
            @Nullable Digest digest,
            boolean racy,
            @NotNull EntryKind kind) {
    }

    /**
     * Carries one iterative depth-first path task.
     *
     * @param root governing operand root
     * @param path path to classify
     * @param rootOperand whether directory links are followed for this root task
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Task(@NotNull Path root, @NotNull Path path, boolean rootOperand) {
    }

    /**
     * Carries a bounded sorted direct listing.
     *
     * @param entries retained paths in file-name order
     * @param truncated whether later names were omitted
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Listed(@NotNull List<Path> entries, boolean truncated) {
    }
}

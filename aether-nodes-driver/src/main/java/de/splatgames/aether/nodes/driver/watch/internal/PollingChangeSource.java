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

import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.FileChange;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.LongSupplier;

/**
 * Detects direct-entry metadata changes by periodically comparing bounded directory listings.
 *
 * <p>The polling thread owns registration and listing state. Closing is safe from another thread and wakes the source's
 * bounded monitor wait. Directory entries are inspected without following symbolic links, sorted by file-name text, and
 * capped to prevent an unbounded listing from consuming memory.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PollingChangeSource implements ChangeSource {

    /**
     * Maximum tracked entries in one registered directory.
     */
    private static final int MAX_ENTRIES_PER_DIRECTORY = 1_048_576;

    /**
     * Standard maximum number of concrete changes in one poll.
     */
    private static final int DEFAULT_MAX_CHANGES = 4_096;

    /**
     * Largest timeout representable by elapsed nanoseconds.
     */
    @NotNull
    private static final Duration MAX_TIMEOUT = Duration.ofNanos(Long.MAX_VALUE);

    /**
     * Validated period between listing walks.
     */
    private final long intervalNanos;

    /**
     * Monotonic time source, replaceable for deterministic package tests.
     */
    @NotNull
    private final LongSupplier nanoTime;

    /**
     * Maximum concrete changes returned before directory overflows replace them.
     */
    private final int maxChanges;

    /**
     * Last successful listing for each registered directory.
     */
    @NotNull
    private final SortedMap<Path, SortedMap<String, Stat>> listings = new TreeMap<>();

    /**
     * Earliest monotonic time at which the next walk is due.
     */
    private long nextWalk;

    /**
     * Publishes closure and guards the wait notification.
     */
    private volatile boolean closed;

    /**
     * Creates a polling source with the standard clock and per-poll change bound.
     *
     * @param interval duration from one millisecond through one hour inclusive
     * @throws NullPointerException if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is outside the supported range
     */
    public PollingChangeSource(@NotNull final Duration interval) {
        this(interval, System::nanoTime, DEFAULT_MAX_CHANGES);
    }

    /**
     * Creates a polling source with deterministic timing controls.
     *
     * @param interval validated polling interval
     * @param nanoTime monotonic time source
     * @param maxChanges positive concrete-change bound
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the interval or change bound is invalid
     */
    PollingChangeSource(@NotNull final Duration interval,
            @NotNull final LongSupplier nanoTime,
            final int maxChanges) {
        this.intervalNanos = WatchOptions.defaults().withPollInterval(interval).pollInterval().toNanos();
        this.nanoTime = Objects.requireNonNull(nanoTime, "nanoTime");
        if (maxChanges <= 0 || maxChanges == Integer.MAX_VALUE) {
            throw new IllegalArgumentException("maxChanges must be between 1 and 2147483646: " + maxChanges);
        }
        this.maxChanges = maxChanges;
        this.nextWalk = this.nanoTime.getAsLong();
    }

    /**
     * Captures a direct-entry baseline for one directory.
     *
     * <p>A directory that cannot be listed is registered with an empty baseline. Once it becomes readable, its entries
     * are reported as creations.
     *
     * @param directory absolute normalized directory
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws NoSuchFileException if the path does not exist
     * @throws NotDirectoryException if the path is not a directory after following symbolic links
     * @throws IOException if directory classification reports either documented path failure
     * @throws IllegalStateException if the source is closed
     */
    @Override
    public void register(@NotNull final Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory");
        synchronized (this) {
            this.requireOpen();
            if (this.listings.containsKey(directory)) {
                return;
            }
        }
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(directory, BasicFileAttributes.class);
        } catch (final NoSuchFileException | NotDirectoryException exception) {
            throw exception;
        } catch (final IOException _) {
            synchronized (this) {
                this.requireOpen();
                this.listings.put(directory, new TreeMap<>());
            }
            return;
        }
        if (!attributes.isDirectory()) {
            throw new NotDirectoryException(directory.toString());
        }
        final Listing baseline = readListing(directory);
        synchronized (this) {
            this.requireOpen();
            this.listings.put(directory, baseline.available() ? baseline.entries() : new TreeMap<>());
        }
    }

    /**
     * Walks registered directories when due and otherwise waits until the walk or caller deadline.
     *
     * @param timeout maximum wait
     * @return direct-entry changes in directory and file-name order, or one overflow per affected directory
     * @throws NullPointerException if {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is negative
     * @throws InterruptedException if interrupted while waiting
     */
    @Blocking
    @NotNull
    @Override
    public List<FileChange> poll(@NotNull final Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative: " + timeout);
        }
        final long timeoutNanos = toNanos(timeout);
        final long started = this.nanoTime.getAsLong();
        while (!this.closed) {
            final long now = this.nanoTime.getAsLong();
            if (now - this.nextWalk >= 0L) {
                final List<FileChange> changes = this.walk();
                this.nextWalk = now + this.intervalNanos;
                if (this.closed) {
                    return List.of();
                }
                if (!changes.isEmpty()) {
                    return changes;
                }
            }
            final long current = this.nanoTime.getAsLong();
            final long elapsed = current - started;
            if (elapsed >= timeoutNanos) {
                return List.of();
            }
            final long untilDeadline = timeoutNanos - Math.max(0L, elapsed);
            final long untilWalk = Math.max(0L, this.nextWalk - current);
            this.await(Math.min(untilDeadline, untilWalk));
        }
        return List.of();
    }

    /**
     * Marks the source closed and wakes a blocked poll.
     */
    @Override
    public void close() {
        synchronized (this) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            this.notifyAll();
        }
    }

    /**
     * Compares every registered directory in deterministic path order and updates successful baselines.
     *
     * @return immutable concrete changes or overflow hints
     */
    @NotNull
    private List<FileChange> walk() {
        final List<FileChange> changes = new ArrayList<>(Math.min(this.maxChanges + 1, 64));
        final SortedSet<Path> affected = new TreeSet<>();
        final List<Path> registered = List.copyOf(this.listings.keySet());
        for (final Path directory : registered) {
            final BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(directory, BasicFileAttributes.class);
            } catch (final NoSuchFileException _) {
                this.listings.remove(directory);
                record(
                        changes,
                        affected,
                        directory,
                        new FileChange(directory, FileChange.Kind.DELETED),
                        this.maxChanges);
                continue;
            } catch (final IOException _) {
                continue;
            }
            if (!attributes.isDirectory()) {
                this.listings.remove(directory);
                record(
                        changes,
                        affected,
                        directory,
                        new FileChange(directory, FileChange.Kind.DELETED),
                        this.maxChanges);
                continue;
            }
            final Listing listing = readListing(directory);
            if (!listing.available()) {
                continue;
            }
            final SortedMap<String, Stat> previous = Objects.requireNonNull(this.listings.get(directory), "previous");
            compare(directory, previous, listing.entries(), changes, affected, this.maxChanges);
            this.listings.put(directory, listing.entries());
            if (listing.overflow()) {
                affected.add(directory);
                if (changes.size() <= this.maxChanges) {
                    changes.add(new FileChange(directory, FileChange.Kind.OVERFLOW));
                }
            }
        }
        if (changes.size() > this.maxChanges
                || changes.stream().anyMatch(change -> change.kind() == FileChange.Kind.OVERFLOW)) {
            final List<FileChange> overflows = new ArrayList<>(affected.size());
            for (final Path directory : affected) {
                overflows.add(new FileChange(directory, FileChange.Kind.OVERFLOW));
            }
            return List.copyOf(overflows);
        }
        return List.copyOf(changes);
    }

    /**
     * Compares two sorted listings and records name additions, removals, and metadata changes.
     *
     * @param directory registered directory
     * @param previous prior successful listing
     * @param current current successful listing
     * @param changes bounded concrete changes
     * @param affected directories with at least one change
     * @param maxChanges concrete-change bound
     */
    private static void compare(@NotNull final Path directory,
            @NotNull final SortedMap<String, Stat> previous,
            @NotNull final SortedMap<String, Stat> current,
            @NotNull final List<FileChange> changes,
            @NotNull final SortedSet<Path> affected,
            final int maxChanges) {
        final SortedSet<String> names = new TreeSet<>(previous.keySet());
        names.addAll(current.keySet());
        for (final String name : names) {
            final Stat before = previous.get(name);
            final Stat after = current.get(name);
            final FileChange.Kind kind;
            if (before == null) {
                kind = FileChange.Kind.CREATED;
            } else if (after == null) {
                kind = FileChange.Kind.DELETED;
            } else if (!before.equals(after)) {
                kind = FileChange.Kind.MODIFIED;
            } else {
                continue;
            }
            record(changes, affected, directory, new FileChange(directory.resolve(name), kind), maxChanges);
        }
    }

    /**
     * Retains at most one more concrete change than the configured threshold while tracking all affected directories.
     *
     * @param changes bounded concrete changes
     * @param affected directories with changes
     * @param directory directory owning the change
     * @param change concrete change
     * @param maxChanges threshold before overflow replacement
     */
    private static void record(@NotNull final List<FileChange> changes,
            @NotNull final SortedSet<Path> affected,
            @NotNull final Path directory,
            @NotNull final FileChange change,
            final int maxChanges) {
        affected.add(directory);
        if (changes.size() <= maxChanges) {
            changes.add(change);
        }
    }

    /**
     * Reads, sorts, and stats one bounded direct directory listing.
     *
     * @param directory directory to inspect
     * @return successful bounded listing or an unavailable marker
     */
    @NotNull
    private static Listing readListing(@NotNull final Path directory) {
        final List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (final Path entry : stream) {
                if (entries.size() > MAX_ENTRIES_PER_DIRECTORY) {
                    break;
                }
                entries.add(entry);
            }
        } catch (final IOException | DirectoryIteratorException _) {
            return Listing.unavailable();
        }
        entries.sort(Comparator.comparing(entry -> entry.getFileName().toString()));
        final boolean overflow = entries.size() > MAX_ENTRIES_PER_DIRECTORY;
        final int limit = Math.min(entries.size(), MAX_ENTRIES_PER_DIRECTORY);
        final SortedMap<String, Stat> result = new TreeMap<>();
        for (int index = 0; index < limit; index++) {
            final Path entry = entries.get(index);
            try {
                final BasicFileAttributes attributes = Files.readAttributes(
                        entry,
                        BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS);
                result.put(entry.getFileName().toString(), new Stat(
                        attributes.isDirectory(),
                        attributes.size(),
                        attributes.lastModifiedTime(),
                        attributes.fileKey()));
            } catch (final NoSuchFileException _) {
                // A vanished entry is absent from this listing rather than a failure of the directory.
            } catch (final IOException _) {
                return Listing.unavailable();
            }
        }
        return new Listing(result, overflow, true);
    }

    /**
     * Waits on the close monitor with nanosecond precision after rechecking closure.
     *
     * @param waitNanos positive bounded wait duration
     * @throws InterruptedException if interrupted while waiting
     */
    private void await(final long waitNanos) throws InterruptedException {
        if (waitNanos <= 0L) {
            return;
        }
        final long millis = waitNanos / 1_000_000L;
        final int nanos = (int) (waitNanos % 1_000_000L);
        synchronized (this) {
            if (!this.closed) {
                this.wait(millis, nanos);
            }
        }
    }

    /**
     * Rejects registration after closure while holding the close monitor.
     *
     * @throws IllegalStateException if the source is closed
     */
    private void requireOpen() {
        if (this.closed) {
            throw new IllegalStateException("change source is closed");
        }
    }

    /**
     * Converts a non-negative timeout without overflowing {@link Duration#toNanos()}.
     *
     * @param timeout validated timeout
     * @return saturated nanosecond count
     */
    private static long toNanos(@NotNull final Duration timeout) {
        return timeout.compareTo(MAX_TIMEOUT) > 0 ? Long.MAX_VALUE : timeout.toNanos();
    }

    /**
     * Captures metadata that changes when a direct entry is replaced or modified.
     *
     * @param directory whether the entry is a directory without following links
     * @param size no-follow entry size
     * @param modified last-modified time
     * @param fileKey provider identity, or {@code null} when unavailable
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stat(boolean directory, long size, @NotNull FileTime modified, @Nullable Object fileKey) {
    }

    /**
     * Carries either one successful listing or an unavailable marker.
     *
     * @param entries sorted direct entries; empty for an unavailable marker
     * @param overflow whether more entries existed than the tracking limit
     * @param available whether directory listing and entry stats completed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Listing(@NotNull SortedMap<String, Stat> entries, boolean overflow, boolean available) {

        /**
         * Returns a listing marker that preserves a caller's previous baseline.
         *
         * @return unavailable marker with no entries
         */
        @NotNull
        private static Listing unavailable() {
            return new Listing(new TreeMap<>(), false, false);
        }
    }
}

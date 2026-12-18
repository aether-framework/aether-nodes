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

package de.splatgames.aether.nodes.driver.cache;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Owns cache lock-file channels process-wide and prevents a second in-JVM open of an already claimed lock file.
 *
 * <p>Closing any additional channel for a POSIX-locked file can release the process's lock even when the original
 * Java lock still reports itself valid. A non-reentrant atomic claim therefore precedes opening the file. Claims are
 * keyed by the real cache-root path so symlink spellings share exclusion. The registry retains one small claim object
 * per distinct cache root for the life of the JVM and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FileLockRegistry {

    /**
     * Single registry allowed to open cache lock files in this JVM.
     */
    @NotNull
    private static final FileLockRegistry SHARED = new FileLockRegistry();

    /**
     * Non-reentrant in-JVM claims by canonical lock path.
     */
    @NotNull
    private final ConcurrentHashMap<Path, AtomicBoolean> claims = new ConcurrentHashMap<>();

    /**
     * Prevents construction of a second process-local registry.
     */
    private FileLockRegistry() {
    }

    /**
     * Returns the sole process-local lock registry.
     *
     * @return shared thread-safe registry
     */
    @NotNull
    static FileLockRegistry shared() {
        return SHARED;
    }

    /**
     * Attempts a non-blocking exclusive lock without opening a second channel for an in-JVM claim.
     *
     * @param lockFile lock file below an existing cache root
     * @return held lock, or {@code null} when another thread, registry user, or process owns it
     * @throws NullPointerException if {@code lockFile} is {@code null}
     * @throws IOException if the parent cannot be canonicalized or the channel cannot be opened or locked
     */
    @Nullable
    Held tryAcquire(@NotNull final Path lockFile) throws IOException {
        Objects.requireNonNull(lockFile, "lockFile");
        final Path absolute = lockFile.toAbsolutePath();
        final Path parent = Objects.requireNonNull(absolute.getParent(), "lockFile parent").toRealPath();
        final Path canonical = parent.resolve(absolute.getFileName().toString());
        final AtomicBoolean claim = this.claims.computeIfAbsent(canonical, ignored -> new AtomicBoolean());
        if (!claim.compareAndSet(false, true)) {
            return null;
        }
        FileChannel channel = null;
        try {
            channel = FileChannel.open(canonical, StandardOpenOption.CREATE, StandardOpenOption.WRITE);
            final FileLock lock;
            try {
                lock = channel.tryLock();
            } catch (final OverlappingFileLockException _) {
                closeBestEffort(channel);
                claim.set(false);
                return null;
            }
            if (lock == null) {
                closeBestEffort(channel);
                claim.set(false);
                return null;
            }
            return new Held(channel, lock, claim);
        } catch (final IOException failure) {
            closeBestEffort(channel);
            claim.set(false);
            throw failure;
        } catch (final RuntimeException failure) {
            closeBestEffort(channel);
            claim.set(false);
            throw failure;
        }
    }

    /**
     * Closes a partially opened channel without replacing the primary result.
     *
     * @param channel channel, or {@code null} before open succeeded
     */
    private static void closeBestEffort(@Nullable final FileChannel channel) {
        if (channel != null) {
            try {
                channel.close();
            } catch (final IOException _) {
                // The acquisition result or primary failure remains actionable.
            }
        }
    }

    /**
     * Owns one file lock and releases its process-local claim after closing the channel.
     *
     * <p>Closing is idempotent, may occur on any thread, and never throws.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Held implements AutoCloseable {

        /**
         * Channel that must stay open for the operating-system lock lifetime.
         */
        @NotNull
        private final FileChannel channel;

        /**
         * Exclusive operating-system file lock.
         */
        @NotNull
        private final FileLock lock;

        /**
         * Registry claim cleared only after the channel closes.
         */
        @NotNull
        private final AtomicBoolean claim;

        /**
         * Idempotent close guard.
         */
        @NotNull
        private final AtomicBoolean closed = new AtomicBoolean();

        /**
         * Stores one successfully acquired lock.
         *
         * @param channel owning open channel
         * @param lock exclusive file lock
         * @param claim process-local claim
         */
        private Held(@NotNull final FileChannel channel,
                @NotNull final FileLock lock,
                @NotNull final AtomicBoolean claim) {
            this.channel = channel;
            this.lock = lock;
            this.claim = claim;
        }

        /**
         * Releases the file lock, closes its sole channel, and clears the claim.
         *
         * <p>I/O failures are ignored because trimming is best effort.
         */
        @Override
        public void close() {
            if (!this.closed.compareAndSet(false, true)) {
                return;
            }
            try {
                this.lock.release();
            } catch (final IOException _) {
                // Closing the channel below also releases the lock.
            }
            try {
                this.channel.close();
            } catch (final IOException _) {
                // There is no actionable cache result at this boundary.
            } finally {
                this.claim.set(false);
            }
        }
    }
}

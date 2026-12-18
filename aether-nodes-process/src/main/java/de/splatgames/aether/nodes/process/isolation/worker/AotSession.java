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

package de.splatgames.aether.nodes.process.isolation.worker;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Carries the managed AOT role and cleanup callback for one worker launch.
 *
 * <p>Completion and abandonment race safely; the first call wins. Cleanup failures do not replace worker outcomes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class AotSession {

    /**
     * Maximum graceful exit wait used while HotSpot assembles a training cache.
     */
    private static final Duration TRAINING_EXIT_WAIT = Duration.ofSeconds(30);

    /**
     * Shared session for launches with no cache role.
     */
    @NotNull
    private static final AotSession NONE = new AotSession(Kind.NONE, null, null, null, null);

    /**
     * Session role.
     */
    @NotNull
    private final Kind kind;

    /**
     * Owning cache for use and training sessions.
     */
    @Nullable
    private final AotCache cache;

    /**
     * Content-sensitive key for use and training sessions.
     */
    @Nullable
    private final String key;

    /**
     * Unique training output path.
     */
    @Nullable
    private final Path temporary;

    /**
     * Stable cache file used after successful training.
     */
    @Nullable
    private final Path finalFile;

    /**
     * Ensures exactly one terminal callback.
     */
    @NotNull
    private final AtomicBoolean finished = new AtomicBoolean();

    /**
     * Creates one immutable launch role.
     *
     * @param kind launch role
     * @param cache owning cache, or {@code null} for none
     * @param key cache key, or {@code null} for none
     * @param temporary training output, or {@code null} otherwise
     * @param finalFile stable cache file, or {@code null} for none
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    private AotSession(@NotNull final Kind kind,
            @Nullable final AotCache cache,
            @Nullable final String key,
            @Nullable final Path temporary,
            @Nullable final Path finalFile) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.cache = cache;
        this.key = key;
        this.temporary = temporary;
        this.finalFile = finalFile;
    }

    /**
     * Returns the shared no-cache launch role.
     *
     * @return shared no-cache session
     */
    @NotNull
    public static AotSession none() {
        return NONE;
    }

    /**
     * Creates a role that uses an existing stable cache file.
     *
     * @param cache owning managed cache
     * @param key content-sensitive key
     * @param finalFile existing stable cache file
     * @return new use session
     * @throws NullPointerException if any argument is {@code null}
     */
    @NotNull
    static AotSession use(@NotNull final AotCache cache,
            @NotNull final String key,
            @NotNull final Path finalFile) {
        return new AotSession(
                Kind.USE,
                Objects.requireNonNull(cache, "cache"),
                Objects.requireNonNull(key, "key"),
                null,
                Objects.requireNonNull(finalFile, "finalFile"));
    }

    /**
     * Creates a role that trains a unique temporary cache and publishes it to a stable path.
     *
     * @param cache owning managed cache
     * @param key content-sensitive key
     * @param temporary unique training output
     * @param finalFile stable publication path
     * @return new training session
     * @throws NullPointerException if any argument is {@code null}
     */
    @NotNull
    static AotSession train(@NotNull final AotCache cache,
            @NotNull final String key,
            @NotNull final Path temporary,
            @NotNull final Path finalFile) {
        return new AotSession(
                Kind.TRAIN,
                Objects.requireNonNull(cache, "cache"),
                Objects.requireNonNull(key, "key"),
                Objects.requireNonNull(temporary, "temporary"),
                Objects.requireNonNull(finalFile, "finalFile"));
    }

    /**
     * Returns launch-specific JVM options in exact command order.
     *
     * @return immutable empty, use, or training option list
     */
    @NotNull
    @Unmodifiable
    public List<String> jvmOptions() {
        return switch (this.kind) {
            case NONE -> List.of();
            case USE -> List.of(
                    "-XX:AOTCache=" + Objects.requireNonNull(this.finalFile, "finalFile"),
                    "-Xlog:aot*=warning:file=aot.log::filecount=0");
            case TRAIN -> List.of("-XX:AOTCacheOutput=" + Objects.requireNonNull(this.temporary, "temporary"));
        };
    }

    /**
     * Extends graceful exit only when HotSpot must assemble a training cache.
     *
     * @param requested caller-requested exit wait
     * @return the greater of 30 seconds and {@code requested} for training, otherwise {@code requested}
     * @throws NullPointerException if {@code requested} is {@code null}
     */
    @NotNull
    public Duration exitGrace(@NotNull final Duration requested) {
        Objects.requireNonNull(requested, "requested");
        if (this.kind == Kind.TRAIN && requested.compareTo(TRAINING_EXIT_WAIT) < 0) {
            return TRAINING_EXIT_WAIT;
        }
        return requested;
    }

    /**
     * Releases a training claim when no child process was started.
     */
    public void abandon() {
        if (!this.finished.compareAndSet(false, true) || this.kind != Kind.TRAIN) {
            return;
        }
        try {
            Objects.requireNonNull(this.cache, "cache").trainingAbandoned(
                    Objects.requireNonNull(this.key, "key"));
        } catch (final RuntimeException ignored) {
            // Launch failure remains authoritative after optional-cache cleanup.
        }
    }

    /**
     * Records process completion and performs use or training cleanup.
     *
     * @param workerDirectory private worker directory containing an optional AOT log
     * @param exitCode settled exit code, or {@code null} while the process still runs
     * @throws NullPointerException if {@code workerDirectory} is {@code null}
     */
    public void finish(@NotNull final Path workerDirectory, @Nullable final Integer exitCode) {
        Objects.requireNonNull(workerDirectory, "workerDirectory");
        if (!this.finished.compareAndSet(false, true)) {
            return;
        }
        try {
            switch (this.kind) {
                case NONE -> {
                    // No cache-owned state exists for this launch.
                }
                case USE -> Objects.requireNonNull(this.cache, "cache").useFinished(
                        Objects.requireNonNull(this.key, "key"),
                        Objects.requireNonNull(this.finalFile, "finalFile"),
                        workerDirectory);
                case TRAIN -> Objects.requireNonNull(this.cache, "cache").trainingFinished(
                        Objects.requireNonNull(this.key, "key"),
                        Objects.requireNonNull(this.temporary, "temporary"),
                        Objects.requireNonNull(this.finalFile, "finalFile"),
                        exitCode);
            }
        } catch (final RuntimeException ignored) {
            // Worker completion remains authoritative after optional-cache cleanup.
        }
    }

    /**
     * Distinguishes launches that ignore, use, or train a managed cache.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {

        /**
         * Launches without AOT options.
         */
        NONE,

        /**
         * Launches with a stable cache input.
         */
        USE,

        /**
         * Launches with a unique cache output.
         */
        TRAIN
    }
}

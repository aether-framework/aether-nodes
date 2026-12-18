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
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import de.splatgames.aether.nodes.driver.watch.ChangeSource;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.time.InstantSource;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Opens one change source, falls back to polling for I/O failures, and captures the pre-build baseline.
 *
 * <p>The returned source is open and fully registered. Ownership transfers to the caller only after the complete
 * baseline succeeds; every throwable before that point closes the current source.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class WatchStart {

    /**
     * Prevents construction of the stateless startup operation.
     */
    private WatchStart() {
    }

    /**
     * Opens and registers one watch session with the system wall clock.
     *
     * @param scope fixed operand scope
     * @param options watch configuration
     * @param cancellation invocation cancellation token
     * @return open source, baseline snapshot, and optional polling-fallback reason
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if polling registration violates its internal contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Blocking
    @NotNull
    public static Started open(@NotNull final WatchScope scope,
            @NotNull final WatchOptions options,
            @NotNull final Cancellation cancellation) {
        return open(
                scope,
                options,
                cancellation,
                InstantSource.system(),
                ChangeSource::polling);
    }

    /**
     * Opens and registers one watch session with injectable fallback collaborators.
     *
     * @param scope fixed operand scope
     * @param options watch configuration
     * @param cancellation invocation cancellation token
     * @param clock wall clock used by the baseline
     * @param polling polling-source factory
     * @return open started state
     * @throws NullPointerException if an argument or a supplied source is {@code null}
     * @throws UncheckedIOException if polling registration violates its internal contract
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static Started open(@NotNull final WatchScope scope,
            @NotNull final WatchOptions options,
            @NotNull final Cancellation cancellation,
            @NotNull final InstantSource clock,
            @NotNull final Function<Duration, ChangeSource> polling) {
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(clock, "clock");
        Objects.requireNonNull(polling, "polling");
        ChangeSource source = null;
        String fallbackReason = null;
        try {
            try {
                final ChangeSource.Factory configured = options.changeSource();
                source = configured == null
                        ? ChangeSource.watchService()
                        : Objects.requireNonNull(configured.open(), "changeSource");
            } catch (final IOException exception) {
                fallbackReason = IoReasons.of(exception);
                source = Objects.requireNonNull(polling.apply(options.pollInterval()), "polling source");
            }
            try {
                final TreeSnapshot.Scan baseline = TreeSnapshot.scan(
                        scope,
                        null,
                        Set.of(),
                        true,
                        source::register,
                        clock,
                        cancellation);
                return new Started(source, baseline.snapshot(), fallbackReason);
            } catch (final IOException exception) {
                source.close();
                fallbackReason = IoReasons.of(exception);
                source = Objects.requireNonNull(polling.apply(options.pollInterval()), "polling source");
                try {
                    final TreeSnapshot.Scan baseline = TreeSnapshot.scan(
                            scope,
                            null,
                            Set.of(),
                            true,
                            source::register,
                            clock,
                            cancellation);
                    return new Started(source, baseline.snapshot(), fallbackReason);
                } catch (final IOException brokenPolling) {
                    throw new UncheckedIOException(
                            "polling change source could not register a directory", brokenPolling);
                }
            }
        } catch (final Throwable failure) {
            if (source != null) {
                source.close();
            }
            throw failure;
        }
    }

    /**
     * Carries an open registered source and the baseline taken before the first build.
     *
     * @param source open source owned by the watch session
     * @param snapshot baseline tree state
     * @param fallbackReason deterministic reason for polling fallback, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Started(@NotNull ChangeSource source,
            @NotNull TreeSnapshot snapshot,
            @Nullable String fallbackReason) {

        /**
         * Validates the required started state.
         *
         * @param source open source
         * @param snapshot baseline snapshot
         * @param fallbackReason optional path-free reason
         * @throws NullPointerException if {@code source} or {@code snapshot} is {@code null}
         */
        public Started(@NotNull final ChangeSource source,
                @NotNull final TreeSnapshot snapshot,
                @Nullable final String fallbackReason) {
            this.source = Objects.requireNonNull(source, "source");
            this.snapshot = Objects.requireNonNull(snapshot, "snapshot");
            this.fallbackReason = fallbackReason;
        }
    }
}

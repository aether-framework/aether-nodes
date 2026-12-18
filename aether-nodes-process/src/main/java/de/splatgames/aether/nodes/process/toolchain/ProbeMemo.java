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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Coalesces concurrent probes by content key without running blocking work inside map operations.
 *
 * <p>Keys include the effective child environment and process limits wherever either can change the observed result.
 * Waiters poll futures every 50 milliseconds so each cancellation token remains responsive. Transient outcomes remove
 * their entry and wake waiters with a retry marker. The map stores at most 4,096 entries. Once full, new keys are
 * computed for their caller without growing the map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProbeMemo {

    /**
     * Maximum retained completed or in-flight keys.
     */
    private static final int MAX_ENTRIES = 4_096;

    /**
     * Marker telling a waiter to compete for a fresh transient probe.
     */
    @NotNull
    private static final Object RETRY = new Object();

    /**
     * Shared future map for version, bindir and feature keys.
     */
    @NotNull
    private final ConcurrentHashMap<Object, CompletableFuture<Object>> entries = new ConcurrentHashMap<>();

    /**
     * Reserved map slots, including owners between reservation and insertion.
     */
    @NotNull
    private final AtomicInteger slots = new AtomicInteger();

    /**
     * Returns or computes one typed value while applying its memoizability decision.
     *
     * @param <T> result type
     * @param key immutable content key
     * @param cancellation waiter cancellation token
     * @param computation blocking computation executed only by the winning owner
     * @return computed or shared value
     * @throws NullPointerException if an argument or computed attempt is {@code null}
     * @throws CancelledException if cancellation is requested or waiting is interrupted
     */
    @NotNull
    <T> T get(@NotNull final Object key,
            @NotNull final Cancellation cancellation,
            @NotNull final Supplier<Attempt<T>> computation) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(cancellation, "cancellation");
        Objects.requireNonNull(computation, "computation");
        while (true) {
            cancellation.checkCancelled();
            CompletableFuture<Object> future = this.entries.get(key);
            if (future == null) {
                if (!this.reserveSlot()) {
                    return Objects.requireNonNull(computation.get(), "computation result").value();
                }
                final CompletableFuture<Object> proposed = new CompletableFuture<>();
                final CompletableFuture<Object> raced = this.entries.putIfAbsent(key, proposed);
                if (raced == null) {
                    return this.computeOwned(key, proposed, computation);
                }
                this.slots.decrementAndGet();
                future = raced;
            }
            final Object value = await(future, cancellation);
            if (value != RETRY) {
                @SuppressWarnings("unchecked") final T typed = (T) value;
                return typed;
            }
        }
    }

    /**
     * Reserves one of the bounded map slots with a lock-free compare-and-set loop.
     *
     * @return {@code true} when the caller may attempt insertion
     */
    private boolean reserveSlot() {
        while (true) {
            final int current = this.slots.get();
            if (current >= MAX_ENTRIES) {
                return false;
            }
            if (this.slots.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    /**
     * Runs one blocking computation after installing its future.
     *
     * @param <T> result type
     * @param key installed key
     * @param future installed future
     * @param computation owner computation
     * @return owner-visible result, including transient outcomes
     */
    @NotNull
    private <T> T computeOwned(@NotNull final Object key,
            @NotNull final CompletableFuture<Object> future,
            @NotNull final Supplier<Attempt<T>> computation) {
        try {
            final Attempt<T> attempt = Objects.requireNonNull(computation.get(), "computation result");
            final T value = Objects.requireNonNull(attempt.value(), "computation value");
            if (attempt.memoize()) {
                future.complete(value);
            } else {
                if (this.entries.remove(key, future)) {
                    this.slots.decrementAndGet();
                }
                future.complete(RETRY);
            }
            return value;
        } catch (final RuntimeException | Error exception) {
            if (this.entries.remove(key, future)) {
                this.slots.decrementAndGet();
            }
            future.complete(RETRY);
            throw exception;
        }
    }

    /**
     * Polls one future with cancellation and interrupt handling.
     *
     * @param future shared future
     * @param cancellation waiter token
     * @return completed value or retry marker
     * @throws CancelledException if cancellation is requested or the thread is interrupted
     * @throws IllegalStateException if a future is exceptionally completed contrary to the owner algorithm
     */
    @NotNull
    private static Object await(@NotNull final CompletableFuture<Object> future,
            @NotNull final Cancellation cancellation) {
        while (true) {
            cancellation.checkCancelled();
            try {
                return future.get(50, TimeUnit.MILLISECONDS);
            } catch (final TimeoutException ignored) {
                // Polling preserves cancellation responsiveness while the owner remains blocked in a process.
            } catch (final InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw CancelledException.shared();
            } catch (final ExecutionException exception) {
                throw new IllegalStateException("probe future completed exceptionally", exception);
            }
        }
    }

    /**
     * Couples a value with whether later calls may reuse it.
     *
     * @param <T> value type
     * @param value computed non-null value
     * @param memoize whether to retain it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Attempt<T>(@NotNull T value, boolean memoize) {

        /**
         * Rejects a missing computed value.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Attempt {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Keys one version run by requested kind, invoked path, file identity, prefix and child environment.
     *
     * @param kind stable kind name
     * @param executable as-found executable path
     * @param prefix immutable prefix arguments
     * @param realPath real file path
     * @param size file size
     * @param mtime file modification time
     * @param probeEnvironment sorted child environment
     * @param limits effective process limits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record VersionKey(@NotNull String kind,
            @NotNull Path executable,
            @NotNull List<String> prefix,
            @NotNull Path realPath,
            long size,
            @NotNull FileTime mtime,
            @NotNull SortedMap<String, String> probeEnvironment,
            @NotNull ExecLimits limits) {

        /**
         * Snapshots collection components of the immutable key.
         *
         * @throws NullPointerException if a reference or collection element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        VersionKey {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(executable, "executable");
            prefix = List.copyOf(Objects.requireNonNull(prefix, "prefix"));
            Objects.requireNonNull(realPath, "realPath");
            Objects.requireNonNull(mtime, "mtime");
            probeEnvironment = java.util.Collections.unmodifiableSortedMap(
                    new java.util.TreeMap<>(Objects.requireNonNull(probeEnvironment, "probeEnvironment")));
            Objects.requireNonNull(limits, "limits");
        }
    }

    /**
     * Keys one llvm-config bindir run by invoked path, file identity and child environment.
     *
     * @param executable as-found executable path
     * @param realPath real file path
     * @param size file size
     * @param mtime file modification time
     * @param probeEnvironment sorted child environment
     * @param limits effective process limits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BindirKey(@NotNull Path executable,
            @NotNull Path realPath,
            long size,
            @NotNull FileTime mtime,
            @NotNull SortedMap<String, String> probeEnvironment,
            @NotNull ExecLimits limits) {

        /**
         * Snapshots the environment component.
         *
         * @throws NullPointerException if a reference component, key or value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        BindirKey {
            Objects.requireNonNull(executable, "executable");
            Objects.requireNonNull(realPath, "realPath");
            Objects.requireNonNull(mtime, "mtime");
            probeEnvironment = java.util.Collections.unmodifiableSortedMap(
                    new java.util.TreeMap<>(Objects.requireNonNull(probeEnvironment, "probeEnvironment")));
            Objects.requireNonNull(limits, "limits");
        }
    }

    /**
     * Keys one active feature probe by installation, feature and effective execution configuration.
     *
     * @param fingerprint installation fingerprint
     * @param feature feature probe
     * @param probeEnvironment sorted child environment
     * @param limits effective process limits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record FeatureKey(@NotNull String fingerprint,
            @NotNull ToolFeature feature,
            @NotNull SortedMap<String, String> probeEnvironment,
            @NotNull ExecLimits limits) {

        /**
         * Rejects absent key components and snapshots the environment.
         *
         * @throws NullPointerException if a component, environment key or environment value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        FeatureKey {
            Objects.requireNonNull(fingerprint, "fingerprint");
            Objects.requireNonNull(feature, "feature");
            probeEnvironment = java.util.Collections.unmodifiableSortedMap(
                    new java.util.TreeMap<>(Objects.requireNonNull(probeEnvironment, "probeEnvironment")));
            Objects.requireNonNull(limits, "limits");
        }
    }
}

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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;
import java.util.function.LongPredicate;
import java.util.stream.Stream;

/**
 * Terminates observed process trees leaves-first within shared grace and wait deadlines.
 *
 * <p>Descendants are snapshotted before the first signal because they may be re-parented as soon as the root exits.
 * Normal termination is followed by forcible termination and one fresh descendant snapshot. Liveness polling never uses
 * {@link ProcessHandle#onExit()}, which can retain a reaper thread for non-child zombies. Methods are stateless and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ProcessTree {

    /**
     * Maximum descendants retained from one snapshot.
     */
    private static final long MAX_HANDLES = 65_536L;

    /**
     * Initial liveness polling interval.
     */
    private static final long INITIAL_POLL_NANOS = 5_000_000L;

    /**
     * Maximum liveness polling interval.
     */
    private static final long MAX_POLL_NANOS = 50_000_000L;

    /**
     * Prevents construction of the static utility.
     */
    private ProcessTree() {
    }

    /**
     * Terminates a root and descendants observed before signalling.
     *
     * @param root the direct child handle
     * @param grace the non-negative shared normal-termination grace
     * @param wait the non-negative shared forcible-termination wait
     * @return the number of observed processes still alive after both waits
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a duration is negative or cannot be represented in nanoseconds
     */
    public static int terminate(@NotNull final ProcessHandle root,
            @NotNull final Duration grace,
            @NotNull final Duration wait) {
        Objects.requireNonNull(root, "root");
        return terminateRoot(root, grace, wait, ProcFs::isZombie);
    }

    /**
     * Terminates an already observed collection of handles.
     *
     * <p>The input is copied and duplicate pids are coalesced. Parent relationships among the supplied handles
     * determine
     * leaves-first order; unrelated handles use ascending pid order.
     *
     * @param handles observed handles to terminate
     * @param grace the non-negative shared normal-termination grace
     * @param wait the non-negative shared forcible-termination wait
     * @return the number of supplied processes still alive after both waits
     * @throws NullPointerException if an argument or handle is {@code null}
     * @throws IllegalArgumentException if a duration is negative or cannot be represented in nanoseconds
     */
    public static int terminateAll(@NotNull final List<ProcessHandle> handles,
            @NotNull final Duration grace,
            @NotNull final Duration wait) {
        return terminateAll(handles, grace, wait, ProcFs::isZombie);
    }

    /**
     * Runs termination with an injectable zombie oracle for deterministic fake-handle tests.
     *
     * @param handles observed handles to terminate
     * @param grace the shared normal-termination grace
     * @param wait the shared forcible-termination wait
     * @param isZombie predicate returning whether a pid is already effectively dead
     * @return the number of handles still alive
     * @throws NullPointerException if {@code handles}, an element, a duration, or {@code isZombie} is {@code null}
     * @throws IllegalArgumentException if a duration is negative or cannot be represented in nanoseconds
     */
    static int terminateAll(@NotNull final List<ProcessHandle> handles,
            @NotNull final Duration grace,
            @NotNull final Duration wait,
            @NotNull final LongPredicate isZombie) {
        Objects.requireNonNull(handles, "handles");
        Objects.requireNonNull(isZombie, "isZombie");
        final long graceNanos = durationNanos(grace, "grace");
        final long waitNanos = durationNanos(wait, "wait");
        final List<ProcessHandle> ordered = order(handles, null);
        return terminateObserved(ordered, null, graceNanos, waitNanos, isZombie);
    }

    /**
     * Runs root termination with an injectable zombie oracle.
     *
     * @param root the direct child
     * @param grace the normal-termination grace
     * @param wait the forcible-termination wait
     * @param isZombie predicate returning whether a pid is already effectively dead
     * @return the number of observed handles still alive
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a duration is negative or cannot be represented in nanoseconds
     */
    static int terminate(@NotNull final ProcessHandle root,
            @NotNull final Duration grace,
            @NotNull final Duration wait,
            @NotNull final LongPredicate isZombie) {
        Objects.requireNonNull(root, "root");
        return terminateRoot(root, grace, wait, isZombie);
    }

    /**
     * Snapshots descendants before delegating to the common termination sequence.
     *
     * @param root the direct child
     * @param grace the grace duration
     * @param wait the wait duration
     * @param isZombie the liveness supplement
     * @return the survivor count
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a duration is negative or cannot be represented in nanoseconds
     */
    private static int terminateRoot(@NotNull final ProcessHandle root,
            @NotNull final Duration grace,
            @NotNull final Duration wait,
            @NotNull final LongPredicate isZombie) {
        Objects.requireNonNull(isZombie, "isZombie");
        final long graceNanos = durationNanos(grace, "grace");
        final long waitNanos = durationNanos(wait, "wait");
        final List<ProcessHandle> snapshot = alive(root, isZombie) ? descendants(root) : List.of();
        final List<ProcessHandle> withRoot = new ArrayList<>(snapshot.size() + 1);
        withRoot.addAll(snapshot);
        withRoot.add(root);
        final List<ProcessHandle> ordered = order(withRoot, root);
        return terminateObserved(ordered, root, graceNanos, waitNanos, isZombie);
    }

    /**
     * Performs normal signalling, escalation, one fresh root snapshot, and bounded polling.
     *
     * @param initial initial leaves-first handles including the root when present
     * @param root optional root whose descendants can be refreshed
     * @param graceNanos normal-termination grace
     * @param waitNanos forcible-termination wait
     * @param isZombie liveness supplement
     * @return the final survivor count
     */
    private static int terminateObserved(@NotNull final List<ProcessHandle> initial,
            @Nullable final ProcessHandle root,
            final long graceNanos,
            final long waitNanos,
            @NotNull final LongPredicate isZombie) {
        boolean interrupted = Thread.interrupted();
        final boolean normal = root == null || supportsNormalTermination(root);
        if (normal) {
            for (final ProcessHandle handle : initial) {
                if (alive(handle, isZombie)) {
                    destroy(handle);
                }
            }
            interrupted |= awaitDead(initial, graceNanos, isZombie);
        }

        final List<ProcessHandle> observed = new ArrayList<>(initial);
        for (final ProcessHandle handle : initial) {
            if (alive(handle, isZombie)) {
                destroyForcibly(handle);
            }
        }
        if (root != null && alive(root, isZombie)) {
            final Set<Long> seen = new HashSet<>();
            for (final ProcessHandle handle : observed) {
                seen.add(handle.pid());
            }
            for (final ProcessHandle handle : descendants(root)) {
                if (seen.add(handle.pid())) {
                    observed.add(handle);
                    if (alive(handle, isZombie)) {
                        destroyForcibly(handle);
                    }
                }
            }
        }
        interrupted |= awaitDead(observed, waitNanos, isZombie);
        int leftAlive = 0;
        for (final ProcessHandle handle : observed) {
            if (alive(handle, isZombie)) {
                leftAlive++;
            }
        }
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
        return leftAlive;
    }

    /**
     * Copies a bounded current descendant stream.
     *
     * @param root the root to inspect
     * @return a snapshot, or an empty list when process metadata is unavailable
     */
    @NotNull
    private static List<ProcessHandle> descendants(@NotNull final ProcessHandle root) {
        try (Stream<ProcessHandle> stream = root.descendants()) {
            return stream.limit(MAX_HANDLES).toList();
        } catch (final SecurityException | UnsupportedOperationException exception) {
            return List.of();
        }
    }

    /**
     * Coalesces pids and sorts by restricted parent depth descending, then pid ascending, with the root last.
     *
     * @param handles handles to order
     * @param root optional root forced to the final position
     * @return an immutable deterministic snapshot
     */
    @NotNull
    private static List<ProcessHandle> order(@NotNull final List<ProcessHandle> handles,
            @Nullable final ProcessHandle root) {
        final Map<Long, ProcessHandle> unique = new LinkedHashMap<>();
        for (final ProcessHandle handle : handles) {
            final ProcessHandle checked = Objects.requireNonNull(handle, "handles contains null");
            unique.putIfAbsent(checked.pid(), checked);
        }
        final Map<Long, ProcessHandle> byPid = new HashMap<>(unique);
        final List<RankedHandle> ranked = new ArrayList<>(unique.size());
        for (final ProcessHandle handle : unique.values()) {
            ranked.add(new RankedHandle(handle, depth(handle, byPid)));
        }
        final long rootPid = root == null ? Long.MIN_VALUE : root.pid();
        ranked.sort(Comparator
                .comparing((RankedHandle rankedHandle) -> rankedHandle.handle().pid() == rootPid)
                .thenComparing(Comparator.comparingInt(RankedHandle::depth).reversed())
                .thenComparingLong(rankedHandle -> rankedHandle.handle().pid()));
        final List<ProcessHandle> result = new ArrayList<>(ranked.size());
        for (final RankedHandle rankedHandle : ranked) {
            result.add(rankedHandle.handle());
        }
        return List.copyOf(result);
    }

    /**
     * Walks parent links iteratively while they remain inside the snapshot.
     *
     * @param handle the starting handle
     * @param byPid snapshot membership map
     * @return the cycle-safe restricted depth
     */
    private static int depth(@NotNull final ProcessHandle handle,
            @NotNull final Map<Long, ProcessHandle> byPid) {
        int depth = 0;
        ProcessHandle current = handle;
        final Set<Long> visited = new HashSet<>();
        visited.add(handle.pid());
        while (depth < byPid.size()) {
            final ProcessHandle parent;
            try {
                parent = current.parent().orElse(null);
            } catch (final SecurityException | UnsupportedOperationException exception) {
                break;
            }
            if (parent == null || !byPid.containsKey(parent.pid()) || !visited.add(parent.pid())) {
                break;
            }
            depth++;
            current = byPid.get(parent.pid());
        }
        return depth;
    }

    /**
     * Polls until every observed handle is effectively dead or the shared duration expires.
     *
     * @param handles handles to poll
     * @param durationNanos shared polling duration
     * @param isZombie liveness supplement
     * @return {@code true} when an interrupt was observed and cleared during polling
     */
    private static boolean awaitDead(@NotNull final List<ProcessHandle> handles,
            final long durationNanos,
            @NotNull final LongPredicate isZombie) {
        final long deadline = deadline(durationNanos);
        long poll = INITIAL_POLL_NANOS;
        boolean interrupted = false;
        while (anyAlive(handles, isZombie)) {
            final long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                break;
            }
            if (Thread.interrupted()) {
                interrupted = true;
            }
            LockSupport.parkNanos(Math.min(poll, remaining));
            poll = Math.min(MAX_POLL_NANOS, poll * 2L);
        }
        if (Thread.interrupted()) {
            interrupted = true;
        }
        return interrupted;
    }

    /**
     * Reports whether any observed handle remains effectively alive.
     *
     * @param handles handles to inspect
     * @param isZombie liveness supplement
     * @return {@code true} after the first live non-zombie process
     */
    private static boolean anyAlive(@NotNull final List<ProcessHandle> handles,
            @NotNull final LongPredicate isZombie) {
        for (final ProcessHandle handle : handles) {
            if (alive(handle, isZombie)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Combines JDK liveness with the platform stable-zombie state.
     *
     * <p>The task-state check is read first. Linux reports state per task, so a zombie leader does not make a process
     * dead while another task remains runnable. The procfs check confirms a leader-only zombie state across repeated
     * scans before treating the process as exited; the JDK can still report it alive until its reaper records the exit.
     * Reading procfs first therefore avoids counting a process that was already fully exited when the check began as
     * alive if the JDK reaps it immediately afterwards.
     *
     * @param handle the process to inspect
     * @param isZombie liveness supplement
     * @return {@code true} when the handle is alive and not a zombie
     */
    private static boolean alive(@NotNull final ProcessHandle handle,
            @NotNull final LongPredicate isZombie) {
        try {
            return !isZombie.test(handle.pid()) && handle.isAlive();
        } catch (final SecurityException exception) {
            return true;
        }
    }

    /**
     * Queries normal-termination support defensively.
     *
     * @param root the direct child
     * @return {@code true} when normal termination is supported
     */
    private static boolean supportsNormalTermination(@NotNull final ProcessHandle root) {
        try {
            return root.supportsNormalTermination();
        } catch (final UnsupportedOperationException | SecurityException exception) {
            return false;
        }
    }

    /**
     * Requests normal termination without allowing process races to abort cleanup.
     *
     * @param handle the observed process
     */
    private static void destroy(@NotNull final ProcessHandle handle) {
        try {
            handle.destroy();
        } catch (final UnsupportedOperationException | SecurityException exception) {
            // Escalation handles an unsupported or denied normal request.
        }
    }

    /**
     * Requests forcible termination without allowing process races to abort cleanup.
     *
     * @param handle the observed process
     */
    private static void destroyForcibly(@NotNull final ProcessHandle handle) {
        try {
            handle.destroyForcibly();
        } catch (final UnsupportedOperationException | SecurityException exception) {
            // The final liveness count reports an unsupported or denied force request.
        }
    }

    /**
     * Validates and converts one bounded wait duration.
     *
     * @param duration the duration to convert
     * @param name the public parameter name
     * @return the exact nanosecond count
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if the duration is negative or overflows
     */
    private static long durationNanos(@NotNull final Duration duration, @NotNull final String name) {
        Objects.requireNonNull(duration, name);
        if (duration.isNegative()) {
            throw new IllegalArgumentException(name + " must not be negative: " + duration);
        }
        try {
            return duration.toNanos();
        } catch (final ArithmeticException exception) {
            throw new IllegalArgumentException(name + " cannot be represented in nanoseconds: " + duration, exception);
        }
    }

    /**
     * Adds a duration to the monotonic clock with saturation on positive overflow.
     *
     * @param durationNanos the non-negative duration
     * @return a comparable monotonic deadline
     */
    private static long deadline(final long durationNanos) {
        final long now = System.nanoTime();
        final long candidate = now + durationNanos;
        if (durationNanos > 0 && candidate - now < 0) {
            return Long.MAX_VALUE;
        }
        return candidate;
    }

    /**
     * Associates a handle with its restricted snapshot depth.
     *
     * @param handle the process handle
     * @param depth the cycle-safe parent depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RankedHandle(@NotNull ProcessHandle handle, int depth) {

        /**
         * Rejects an absent process handle.
         *
         * @throws NullPointerException if {@code handle} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private RankedHandle {
            Objects.requireNonNull(handle, "handle");
        }
    }
}

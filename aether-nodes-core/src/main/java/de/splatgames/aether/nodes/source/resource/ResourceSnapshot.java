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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Memoizes one resolver answer per operation key for a compilation snapshot.
 *
 * <p>For the snapshot's lifetime, one resource yields one load result, one directory yields one listing, one
 * environment name yields one value and one request/base pair yields one lookup, even when the delegate's host state
 * changes. Cancelled or exceptional calls are not memoized and the next caller retries. Concurrent callers for the same
 * key share one delegate invocation and receive the identical result instance.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=snapshotOneContent :
 * final ResourceSnapshot snapshot = ResourceResolvers.snapshot(delegate);
 * final LoadResult first = snapshot.load(resource, Cancellation.NONE);
 * final LoadResult second = snapshot.load(resource, Cancellation.NONE);
 * final SourceText content = Objects.requireNonNull(snapshot.contentOf(resource));
 * return (first == second) + ":" + content.asString() + ":" + snapshot.loadedResources();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Delegate code is never invoked while the snapshot lock is held. A delegate that re-enters the same key on the owning
 * thread is called directly without memoizing the inner answer, preventing self-deadlock. A cancelled call and every
 * other abnormal delegate exit reset its slot and propagate unchanged. A null delegate result violates the resolver
 * contract and throws {@link NullPointerException} while leaving the slot retryable.
 *
 * <p>Load and list callers check cancellation before consulting a memoized result. Their waiters poll cancellation
 * every 50 milliseconds. Resolve and environment have no cancellation token, so their waiters await completion. An
 * interrupted waiter restores its interrupt flag and delegates directly without memoizing its answer.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. One lock protects all memo tables, but delegate operations run outside it, so unrelated
 * keys proceed concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers#snapshot(ResourceResolver)
 */
public final class ResourceSnapshot implements ResourceResolver {

    /**
     * Maximum wait between cancellation checks for load and list waiters.
     */
    private static final long WAIT_MILLISECONDS = 50L;

    /**
     * Resolver whose operation results are memoized.
     */
    @NotNull
    private final ResourceResolver delegate;

    /**
     * Serializes slot state transitions and snapshot inspection.
     */
    @NotNull
    private final ReentrantLock lock = new ReentrantLock();

    /**
     * Memoized resolution slots keyed by request and optional base.
     */
    @NotNull
    private final Map<ResolveKey, Slot<ResourceLookup>> resolutions = new HashMap<>();

    /**
     * Memoized load slots keyed by canonical identity.
     */
    @NotNull
    private final Map<ResourceId, Slot<LoadResult>> loads = new HashMap<>();

    /**
     * Memoized listing slots keyed by canonical directory identity.
     */
    @NotNull
    private final Map<ResourceId, Slot<ListingResult>> listings = new HashMap<>();

    /**
     * Memoized environment slots keyed by exact variable name.
     */
    @NotNull
    private final Map<String, Slot<EnvironmentValue>> environments = new HashMap<>();

    /**
     * Creates an empty memo table over one delegate.
     *
     * @param delegate the resolver whose answers are memoized
     * @throws NullPointerException if {@code delegate} is {@code null}
     */
    ResourceSnapshot(@NotNull final ResourceResolver delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Resolves each request/base pair through the delegate at most once after a normal return.
     *
     * @param request the language-level request
     * @param base the optional containing resource
     * @return the memoized lookup result
     * @throws NullPointerException if {@code request} is {@code null} or the delegate returns {@code null}
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public ResourceLookup resolve(@NotNull final String request, @Nullable final ResourceId base) {
        Objects.requireNonNull(request, "request");
        final ResolveKey key = new ResolveKey(request, base);
        return this.memoize(this.resolutions, key, null, "resolve",
                () -> this.delegate.resolve(request, base));
    }

    /**
     * Loads each canonical identity through the delegate at most once after a normal return.
     *
     * @param resource the resource to load
     * @param cancellation the token checked before lookup and while waiting
     * @return the memoized loading result
     * @throws NullPointerException if an argument or the delegate result is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public LoadResult load(@NotNull final ResourceId resource, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        return this.memoize(this.loads, resource, cancellation, "load",
                () -> this.delegate.load(resource, cancellation));
    }

    /**
     * Lists each canonical directory through the delegate at most once after a normal return.
     *
     * @param directory the directory to list
     * @param cancellation the token checked before lookup and while waiting
     * @return the memoized listing result
     * @throws NullPointerException if an argument or the delegate result is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    @Blocking
    @CheckReturnValue
    @Override
    public ListingResult list(@NotNull final ResourceId directory, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(directory, "directory");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        return this.memoize(this.listings, directory, cancellation, "list",
                () -> this.delegate.list(directory, cancellation));
    }

    /**
     * Reads each exact environment name through the delegate at most once after a normal return.
     *
     * @param name the exact case-sensitive environment name
     * @return the memoized environment result
     * @throws NullPointerException if {@code name} or the delegate result is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Override
    public EnvironmentValue environment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.memoize(this.environments, name, null, "environment",
                () -> this.delegate.environment(name));
    }

    /**
     * Returns identities whose completed memoized loads succeeded.
     *
     * <p>The returned snapshot is sorted by canonical identity and excludes failed, absent and in-progress loads.
     *
     * @return an unmodifiable sorted snapshot of successfully loaded identities
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ResourceId> loadedResources() {
        this.lock.lock();
        try {
            final List<ResourceId> resources = new ArrayList<>();
            for (final Map.Entry<ResourceId, Slot<LoadResult>> entry : this.loads.entrySet()) {
                final Slot<LoadResult> slot = entry.getValue();
                if (slot.state == SlotState.DONE && slot.result instanceof LoadResult.Loaded) {
                    resources.add(entry.getKey());
                }
            }
            resources.sort(ResourceId::compareTo);
            return List.copyOf(resources);
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns successfully loaded text already present in the memo table.
     *
     * <p>No delegate operation is started. A resource that was never loaded, failed to load or is still in progress
     * returns {@code null}.
     *
     * @param resource the canonical identity to inspect
     * @return memoized source text, or {@code null}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SourceText contentOf(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        this.lock.lock();
        try {
            final Slot<LoadResult> slot = this.loads.get(resource);
            if (slot == null || slot.state != SlotState.DONE) {
                return null;
            }
            return slot.result instanceof final LoadResult.Loaded loaded ? loaded.text() : null;
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Returns the resolver wrapped by the snapshot.
     *
     * @return the exact delegate instance
     */
    @NotNull
    @Contract(pure = true)
    public ResourceResolver delegate() {
        return this.delegate;
    }

    /**
     * Returns a bounded snapshot summary with completed memo counts.
     *
     * <p>The delegate is represented by its runtime class name rather than an identity-hash string.
     *
     * @return the delegate class and completed counts for resolution, load, listing and environment tables
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        this.lock.lock();
        try {
            return "ResourceSnapshot[delegate=" + this.delegate.getClass().getName()
                    + ", resolutions=" + completed(this.resolutions)
                    + ", loads=" + completed(this.loads)
                    + ", listings=" + completed(this.listings)
                    + ", environments=" + completed(this.environments) + "]";
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Coordinates one memoized delegate call without invoking user code under the lock.
     *
     * @param <K> the operation-key type
     * @param <T> the operation-result type
     * @param table the guarded table for one operation family
     * @param key the validated operation key
     * @param cancellation the waiter token, or {@code null} for operations without cancellation
     * @param operation the operation name used in null-contract failures
     * @param invocation the delegate call to run outside the lock
     * @return the memoized, newly computed or direct fallback result
     * @throws NullPointerException if the delegate returns {@code null}
     */
    @NotNull
    // Slot ownership uses thread identity rather than implementation-defined equality.
    @SuppressWarnings("ReferenceEquality")
    private <K, T> T memoize(@NotNull final Map<K, Slot<T>> table, @NotNull final K key,
                             @Nullable final Cancellation cancellation, @NotNull final String operation,
                             @NotNull final Supplier<T> invocation) {
        final Slot<T> slot;
        boolean direct = false;
        this.lock.lock();
        try {
            slot = table.computeIfAbsent(key, ignored -> new Slot<>(this.lock.newCondition()));
            while (slot.state == SlotState.LOADING) {
                if (slot.owner == Thread.currentThread()) {
                    direct = true;
                    break;
                }
                try {
                    if (cancellation == null) {
                        slot.ready.await();
                    } else {
                        slot.ready.await(WAIT_MILLISECONDS, TimeUnit.MILLISECONDS);
                        cancellation.checkCancelled();
                    }
                } catch (final InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                    direct = true;
                    break;
                }
            }
            if (!direct) {
                if (slot.state == SlotState.DONE) {
                    return Objects.requireNonNull(slot.result, "completed slot has no result");
                }
                slot.state = SlotState.LOADING;
                slot.owner = Thread.currentThread();
            }
        } finally {
            this.lock.unlock();
        }

        if (direct) {
            return Objects.requireNonNull(invocation.get(),
                    "resolver returned null from " + operation + "(...)");
        }

        final T result;
        boolean normalReturn = false;
        try {
            result = Objects.requireNonNull(invocation.get(),
                    "resolver returned null from " + operation + "(...)");
            normalReturn = true;
        } finally {
            if (!normalReturn) {
                this.reset(slot);
            }
        }

        this.lock.lock();
        try {
            slot.result = result;
            slot.owner = null;
            slot.state = SlotState.DONE;
            slot.ready.signalAll();
        } finally {
            this.lock.unlock();
        }
        return result;
    }

    /**
     * Makes an abnormally exited slot retryable and wakes every waiter.
     *
     * @param <T> the operation-result type
     * @param slot the slot owned by the failing caller
     */
    private <T> void reset(@NotNull final Slot<T> slot) {
        this.lock.lock();
        try {
            slot.result = null;
            slot.owner = null;
            slot.state = SlotState.EMPTY;
            slot.ready.signalAll();
        } finally {
            this.lock.unlock();
        }
    }

    /**
     * Counts completed slots while the caller holds the snapshot lock.
     *
     * @param table the guarded operation table
     * @return the number of slots in the done state
     */
    private static int completed(@NotNull final Map<?, ? extends Slot<?>> table) {
        int count = 0;
        for (final Slot<?> slot : table.values()) {
            if (slot.state == SlotState.DONE) {
                count++;
            }
        }
        return count;
    }

    /**
     * Identifies one resolution operation by exact request and optional containing resource.
     *
     * @param request the exact request string
     * @param base the optional containing resource
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolveKey(@NotNull String request, @Nullable ResourceId base) {

        /**
         * Rejects a null request while permitting an absent base.
         *
         * @throws NullPointerException if {@code request} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ResolveKey {
            Objects.requireNonNull(request, "request");
        }
    }

    /**
     * Holds one condition-protected memo state for an operation key.
     *
     * @param <T> the operation-result type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Slot<T> {

        /**
         * Condition signalled whenever loading completes or resets.
         */
        @NotNull
        private final Condition ready;

        /**
         * Current slot state under the snapshot lock.
         */
        @NotNull
        private SlotState state = SlotState.EMPTY;

        /**
         * Thread running the delegate call, or {@code null} outside loading.
         */
        @Nullable
        private Thread owner;

        /**
         * Memoized result in the done state, otherwise {@code null}.
         */
        @Nullable
        private T result;

        /**
         * Creates an empty slot associated with the snapshot lock.
         *
         * @param ready the condition signalled on state transitions
         */
        private Slot(@NotNull final Condition ready) {
            this.ready = ready;
        }
    }

    /**
     * Enumerates the guarded lifecycle of a memo slot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum SlotState {

        /**
         * No delegate result is being computed or retained.
         */
        EMPTY,

        /**
         * One owning thread is invoking the delegate outside the lock.
         */
        LOADING,

        /**
         * One non-null delegate result is retained permanently.
         */
        DONE
    }
}

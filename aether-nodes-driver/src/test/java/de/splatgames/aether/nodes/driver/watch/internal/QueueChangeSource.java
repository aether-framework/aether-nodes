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
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Supplies deterministic thread-safe change batches and failures to watch tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class QueueChangeSource implements ChangeSource {

    /**
     * Maximum duration accepted by the queue's nanosecond timeout.
     */
    @NotNull
    private static final Duration MAX_TIMEOUT = Duration.ofNanos(Long.MAX_VALUE);

    /**
     * Queued batches and empty close or failure wake-ups.
     */
    @NotNull
    private final LinkedBlockingQueue<List<FileChange>> batches = new LinkedBlockingQueue<>();

    /**
     * Successful registration attempts in call order.
     */
    @NotNull
    private final List<Path> registrations = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Optional deterministic registration failure.
     */
    @NotNull
    private final AtomicReference<RegistrationFailure> registrationFailure = new AtomicReference<>();

    /**
     * Optional deterministic polling failure.
     */
    @NotNull
    private final AtomicReference<RuntimeException> pollFailure = new AtomicReference<>();

    /**
     * Publishes idempotent closure.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Creates an open source with no queued batches.
     */
    public QueueChangeSource() {
    }

    /**
     * Records registration or throws the configured matching failure.
     *
     * @param directory directory supplied by the code under test
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IOException when the configured predicate matches
     * @throws IllegalStateException if the source is closed
     */
    @Override
    public void register(@NotNull final Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory");
        if (this.closed.get()) {
            throw new IllegalStateException("change source is closed");
        }
        final RegistrationFailure failure = this.registrationFailure.get();
        if (failure != null && failure.predicate().test(directory)) {
            throw failure.exception();
        }
        this.registrations.add(directory);
    }

    /**
     * Takes one queued batch or returns empty on timeout or closure.
     *
     * @param timeout bounded queue wait
     * @return queued immutable batch or an empty list
     * @throws NullPointerException if {@code timeout} is {@code null}
     * @throws IllegalArgumentException if {@code timeout} is negative
     * @throws InterruptedException if interrupted while waiting
     */
    @NotNull
    @Override
    public List<FileChange> poll(@NotNull final Duration timeout) throws InterruptedException {
        Objects.requireNonNull(timeout, "timeout");
        if (timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must not be negative: " + timeout);
        }
        this.throwPollFailure();
        if (this.closed.get()) {
            return List.of();
        }
        final long nanos = timeout.compareTo(MAX_TIMEOUT) > 0 ? Long.MAX_VALUE : timeout.toNanos();
        final List<FileChange> batch = this.batches.poll(nanos, TimeUnit.NANOSECONDS);
        this.throwPollFailure();
        return batch == null || this.closed.get() ? List.of() : batch;
    }

    /**
     * Closes the source and enqueues a wake-up for a blocked poll.
     */
    @Override
    public void close() {
        if (this.closed.compareAndSet(false, true)) {
            this.batches.offer(List.of());
        }
    }

    /**
     * Enqueues one immutable change batch.
     *
     * @param changes ordered changes in the batch
     * @throws NullPointerException if the array or an element is {@code null}
     */
    public void offer(@NotNull final FileChange... changes) {
        Objects.requireNonNull(changes, "changes");
        this.batches.offer(List.copyOf(Arrays.asList(changes)));
    }

    /**
     * Returns successful registrations in call order.
     *
     * @return immutable registration snapshot
     */
    @NotNull
    public @Unmodifiable List<Path> registrations() {
        return List.copyOf(this.registrations);
    }

    /**
     * Reports whether close was called.
     *
     * @return closure state
     */
    public boolean closed() {
        return this.closed.get();
    }

    /**
     * Configures a registration failure for matching paths.
     *
     * @param predicate path selector
     * @param exception exact checked failure to throw
     * @throws NullPointerException if an argument is {@code null}
     */
    public void failRegistration(@NotNull final Predicate<Path> predicate,
            @NotNull final IOException exception) {
        this.registrationFailure.set(new RegistrationFailure(
                Objects.requireNonNull(predicate, "predicate"),
                Objects.requireNonNull(exception, "exception")));
    }

    /**
     * Configures a polling failure and wakes a poll already waiting.
     *
     * @param failure exact runtime failure to throw
     * @throws NullPointerException if {@code failure} is {@code null}
     */
    public void failPoll(@NotNull final RuntimeException failure) {
        this.pollFailure.set(Objects.requireNonNull(failure, "failure"));
        this.batches.offer(List.of());
    }

    /**
     * Throws and retains the configured polling failure.
     */
    private void throwPollFailure() {
        final RuntimeException failure = this.pollFailure.get();
        if (failure != null) {
            throw failure;
        }
    }

    /**
     * Associates a registration predicate with its exact checked failure.
     *
     * @param predicate path selector
     * @param exception failure to throw
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RegistrationFailure(@NotNull Predicate<Path> predicate,
            @NotNull IOException exception) {
    }

    /**
     * Counts source opens while delegating source construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class CountingFactory implements ChangeSource.Factory {

        /**
         * Produces a fresh source for each open.
         */
        @NotNull
        private final Supplier<ChangeSource> supplier;

        /**
         * Counts attempted opens.
         */
        @NotNull
        private final AtomicInteger opens = new AtomicInteger();

        /**
         * Creates a counting wrapper around a non-throwing source supplier.
         *
         * @param supplier source supplier
         * @throws NullPointerException if {@code supplier} is {@code null}
         */
        public CountingFactory(@NotNull final Supplier<ChangeSource> supplier) {
            this.supplier = Objects.requireNonNull(supplier, "supplier");
        }

        /**
         * Counts and delegates one source open.
         *
         * @return fresh delegated source
         */
        @NotNull
        @Override
        public ChangeSource open() {
            this.opens.incrementAndGet();
            return Objects.requireNonNull(this.supplier.get(), "source");
        }

        /**
         * Returns the number of attempted opens.
         *
         * @return current open count
         */
        public int opens() {
            return this.opens.get();
        }
    }
}

/**
 * Supplies manually advanced monotonic nanoseconds to synchronous monitor tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ManualTicker implements java.util.function.LongSupplier {

    /**
     * Current synthetic nanosecond value.
     */
    @NotNull
    private final java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong();

    /**
     * Creates a ticker starting at zero.
     */
    ManualTicker() {
    }

    /**
     * Advances synthetic time by a non-negative duration.
     *
     * @param duration amount to add
     * @throws NullPointerException if {@code duration} is {@code null}
     * @throws IllegalArgumentException if {@code duration} is negative
     * @throws ArithmeticException if the duration or resulting time does not fit in a {@code long}
     */
    void advance(@NotNull final Duration duration) {
        Objects.requireNonNull(duration, "duration");
        if (duration.isNegative()) {
            throw new IllegalArgumentException("duration must not be negative: " + duration);
        }
        this.now.set(Math.addExact(this.now.get(), duration.toNanos()));
    }

    /**
     * Returns the current synthetic monotonic value.
     *
     * @return current nanoseconds
     */
    @Override
    public long getAsLong() {
        return this.now.get();
    }
}

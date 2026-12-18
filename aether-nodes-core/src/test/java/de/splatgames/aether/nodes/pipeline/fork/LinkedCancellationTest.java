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

package de.splatgames.aether.nodes.pipeline.fork;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies local and parent cancellation ordering and concurrent visibility.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LinkedCancellationTest {

    @Test
    @DisplayName("local cancellation changes once and is reflected in the bounded summary")
    void cancelsLocallyOnce() {
        final LinkedCancellation cancellation = new LinkedCancellation(Cancellation.NONE);

        assertAll(
                () -> assertThat(cancellation.parent()).isSameAs(Cancellation.NONE),
                () -> assertThat(cancellation.isCancelledLocally()).isFalse(),
                () -> assertThat(cancellation.isCancelled()).isFalse(),
                () -> assertThat(cancellation.toString())
                        .isEqualTo("LinkedCancellation[local=false, parent=Cancellation.NONE]"),
                () -> assertThat(cancellation.cancel()).isTrue(),
                () -> assertThat(cancellation.cancel()).isFalse(),
                () -> assertThat(cancellation.isCancelledLocally()).isTrue(),
                () -> assertThat(cancellation.isCancelled()).isTrue());
    }

    @Test
    @DisplayName("parent cancellation is visible without changing the local flag")
    void reflectsParent() {
        final AtomicBoolean parentState = new AtomicBoolean();
        final Cancellation parent = parentState::get;
        final LinkedCancellation cancellation = new LinkedCancellation(parent);

        parentState.set(true);

        assertAll(
                () -> assertThat(cancellation.isCancelled()).isTrue(),
                () -> assertThat(cancellation.isCancelledLocally()).isFalse());
    }

    @Test
    @DisplayName("checkCancelled preserves a parent reason before the local shared exception")
    void preservesParentReason() {
        final ReasonCancellation parent = new ReasonCancellation();
        final LinkedCancellation cancellation = new LinkedCancellation(parent);
        cancellation.cancel();

        final ReasonCancelledException thrown =
                assertThrows(ReasonCancelledException.class, cancellation::checkCancelled);

        assertThat(thrown).isSameAs(parent.reason());
    }

    @Test
    @DisplayName("checkCancelled uses the shared exception for local-only cancellation")
    void throwsSharedLocalException() {
        final LinkedCancellation cancellation = new LinkedCancellation(Cancellation.NONE);
        cancellation.cancel();

        final CancelledException thrown = assertThrows(CancelledException.class, cancellation::checkCancelled);

        assertThat(thrown).isSameAs(CancelledException.shared());
    }

    @Test
    @DisplayName("a polling thread observes local cancellation without locking")
    void publishesCancellationAcrossThreads() throws InterruptedException {
        final LinkedCancellation cancellation = new LinkedCancellation(Cancellation.NONE);
        final CountDownLatch started = new CountDownLatch(1);
        final AtomicBoolean observed = new AtomicBoolean();
        final Thread poller = Thread.ofPlatform().start(() -> {
            started.countDown();
            while (!cancellation.isCancelled()) {
                Thread.onSpinWait();
            }
            observed.set(true);
        });

        started.await();
        cancellation.cancel();
        poller.join();

        assertThat(observed).isTrue();
    }

    @Test
    @DisplayName("concurrent cancellation changes the local state exactly once")
    void cancelsAtomicallyAcrossThreads() throws InterruptedException {
        final int callers = 64;
        final LinkedCancellation cancellation = new LinkedCancellation(Cancellation.NONE);
        final CountDownLatch ready = new CountDownLatch(callers);
        final CountDownLatch start = new CountDownLatch(1);
        final AtomicInteger changes = new AtomicInteger();
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            for (int index = 0; index < callers; index++) {
                executor.execute(() -> {
                    ready.countDown();
                    await(start);
                    if (cancellation.cancel()) {
                        changes.incrementAndGet();
                    }
                });
            }
            ready.await();
            start.countDown();
        }

        assertAll(
                () -> assertThat(changes).hasValue(1),
                () -> assertThat(cancellation.isCancelledLocally()).isTrue());
    }

    @Test
    @DisplayName("constructor rejects a null parent by parameter name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullParent() {
        assertThatNullPointerException()
                .isThrownBy(() -> new LinkedCancellation(null))
                .withMessage("parent");
    }

    /**
     * Awaits a test coordination latch while preserving interruption as a test failure.
     *
     * @param latch coordination latch
     */
    private static void await(@NotNull final CountDownLatch latch) {
        try {
            latch.await();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new AssertionError("test interrupted", exception);
        }
    }

    /**
     * Supplies a stable reason-carrying parent token.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancellation implements Cancellation {

        /**
         * Reason instance expected to propagate unchanged.
         */
        @NotNull
        private final ReasonCancelledException reason = new ReasonCancelledException();

        /**
         * Reports a permanent parent cancellation request.
         *
         * @return {@code true}
         */
        @Override
        public boolean isCancelled() {
            return true;
        }

        /**
         * Throws the reason-carrying cancellation signal.
         *
         * @throws ReasonCancelledException always
         */
        @Override
        public void checkCancelled() {
            throw this.reason;
        }

        /**
         * Returns the stable reason expected by the test.
         *
         * @return the reason instance
         */
        @NotNull
        private ReasonCancelledException reason() {
            return this.reason;
        }
    }

    /**
     * Carries a test-only cancellation reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancelledException extends CancelledException {

        /**
         * Serialization identity for the test throwable.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates one stackless reason.
         */
        private ReasonCancelledException() {
            super("test reason", false);
        }
    }
}

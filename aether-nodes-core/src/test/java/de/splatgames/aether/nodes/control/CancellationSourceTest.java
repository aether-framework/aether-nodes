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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.Serial;
import java.lang.reflect.UndeclaredThrowableException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies cancellation-source lifecycle, listeners, linking and iterative propagation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CancellationSourceTest {

    @Test
    @DisplayName("an independent source exposes one token and changes its own flag once")
    void createsAndCancels() {
        final CancellationSource source = CancellationSource.create();
        final Cancellation token = source.token();

        assertAll(
                () -> assertThat(source.isCancelled()).isFalse(),
                () -> assertThat(token).isSameAs(source.token()),
                () -> assertThat(token.toString()).isEqualTo("CancellationSource.token[cancelled=false]"),
                () -> assertThat(source.cancel()).isTrue(),
                () -> assertThat(source.cancel()).isFalse(),
                () -> assertThat(source.isCancelled()).isTrue(),
                () -> assertThat(token.toString()).isEqualTo("CancellationSource.token[cancelled=true]"),
                () -> assertThatThrownBy(token::checkCancelled).isSameAs(CancelledException.shared()));
    }

    @Test
    @DisplayName("listeners run synchronously in registration order")
    void runsListenersInOrder() {
        final CancellationSource source = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        source.onCancel(() -> events.add("a"));
        source.onCancel(() -> events.add("b"));
        source.onCancel(() -> events.add("c"));

        source.cancel();

        assertThat(events).containsExactly("a", "b", "c");
    }

    @Test
    @DisplayName("a listener registered after cancellation runs immediately on the registering thread")
    void runsLateListenerImmediately() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final Thread registeringThread = Thread.currentThread();
        final AtomicReference<Thread> observedThread = new AtomicReference<>();

        final CancellationSource.Registration registration =
                source.onCancel(() -> observedThread.set(Thread.currentThread()));
        registration.close();
        registration.close();

        assertAll(
                () -> assertThat(observedThread.get()).isSameAs(registeringThread),
                () -> assertThat(source.registrationCount()).isZero());
    }

    @Test
    @DisplayName("an inert late registration has a deterministic closed text")
    void rendersInertLateRegistration() {
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        final CancellationSource.Registration registration = source.onCancel(() -> { });
        registration.close();

        assertThat(registration).hasToString("CancellationSource.Registration[closed=true]");
    }

    @Test
    @DisplayName("a late listener failure propagates unchanged from registration")
    void lateListenerFailurePropagatesUnchanged() {
        final CancellationSource source = CancellationSource.create();
        final IOException checked = new IOException("late checked");
        source.cancel();

        final IOException failure = assertThrows(IOException.class,
                () -> source.onCancel(() -> CancellationSourceTest.<RuntimeException>sneakyThrow(checked)));

        assertThat(failure).isSameAs(checked);
    }

    @Test
    @DisplayName("closing a registration is idempotent and prevents its listener")
    void closesRegistration() {
        final CancellationSource source = CancellationSource.create();
        final AtomicInteger calls = new AtomicInteger();
        final CancellationSource.Registration first = source.onCancel(calls::incrementAndGet);
        source.onCancel(calls::incrementAndGet);

        assertThat(source.registrationCount()).isEqualTo(2);
        first.close();
        first.close();
        assertThat(source.registrationCount()).isEqualTo(1);
        assertThat(first).hasToString("CancellationSource.Registration[closed=true]");
        source.cancel();

        assertThat(calls.get()).isEqualTo(1);
    }

    @Test
    @DisplayName("closing middle registrations preserves surviving registration order")
    void closesMiddleRegistrations() {
        final CancellationSource source = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        source.onCancel(() -> events.add("a"));
        final CancellationSource.Registration second = source.onCancel(() -> events.add("b"));
        source.onCancel(() -> events.add("c"));
        final CancellationSource.Registration fourth = source.onCancel(() -> events.add("d"));

        assertThat(source.registrationCount()).isEqualTo(4);
        second.close();
        assertThat(source.registrationCount()).isEqualTo(3);
        source.onCancel(() -> events.add("e"));
        assertThat(source.registrationCount()).isEqualTo(4);
        fourth.close();
        assertThat(source.registrationCount()).isEqualTo(3);
        source.cancel();

        assertAll(
                () -> assertThat(events).containsExactly("a", "c", "e"),
                () -> assertThat(source.registrationCount()).isZero());
    }

    @Test
    @DisplayName("listener failures do not stop later listeners and later failures are suppressed")
    void aggregatesListenerFailures() {
        final CancellationSource source = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        source.onCancel(() -> {
            throw new IllegalStateException("one");
        });
        source.onCancel(() -> events.add("middle"));
        final IllegalArgumentException third = new IllegalArgumentException("three");
        source.onCancel(() -> {
            throw third;
        });

        final IllegalStateException failure = assertThrows(IllegalStateException.class, source::cancel);

        assertAll(
                () -> assertThat(failure).hasMessage("one"),
                () -> assertThat(failure.getSuppressed()).containsExactly(third),
                () -> assertThat(events).containsExactly("middle"),
                () -> assertThat(source.cancel()).isFalse());
    }

    @Test
    @DisplayName("the same throwable from two listeners is rethrown without self-suppression")
    void skipsSelfSuppression() {
        final CancellationSource source = CancellationSource.create();
        final IllegalStateException shared = new IllegalStateException("same");
        source.onCancel(() -> {
            throw shared;
        });
        source.onCancel(() -> {
            throw shared;
        });

        final IllegalStateException failure = assertThrows(IllegalStateException.class, source::cancel);

        assertAll(
                () -> assertThat(failure).isSameAs(shared),
                () -> assertThat(failure.getSuppressed()).isEmpty());
    }

    @Test
    @DisplayName("a suppression-disabled first failure silently drops later failures")
    void supportsSuppressionDisabledFailure() {
        final CancellationSource source = CancellationSource.create();
        final CancelledException shared = CancelledException.shared();
        source.onCancel(() -> {
            throw shared;
        });
        source.onCancel(() -> {
            throw new IllegalStateException("later");
        });

        final CancelledException failure = assertThrows(CancelledException.class, source::cancel);

        assertAll(
                () -> assertThat(failure).isSameAs(shared),
                () -> assertThat(failure.getSuppressed()).isEmpty());
    }

    @Test
    @DisplayName("a sneaky checked listener failure is wrapped after all listeners run")
    void wrapsCheckedListenerFailure() {
        final CancellationSource source = CancellationSource.create();
        final IOException checked = new IOException("checked");
        final AtomicBoolean laterRan = new AtomicBoolean();
        source.onCancel(() -> CancellationSourceTest.<RuntimeException>sneakyThrow(checked));
        source.onCancel(() -> laterRan.set(true));

        final UndeclaredThrowableException failure =
                assertThrows(UndeclaredThrowableException.class, source::cancel);

        assertAll(
                () -> assertThat(failure).hasMessage("cancellation listener threw a checked exception"),
                () -> assertThat(failure.getCause()).isSameAs(checked),
                () -> assertThat(laterRan.get()).isTrue());
    }

    @Test
    @DisplayName("an Error is rethrown only after every listener has run")
    void rethrowsErrorAfterPropagation() {
        final CancellationSource source = CancellationSource.create();
        final AssertionError error = new AssertionError("x");
        final AtomicBoolean laterRan = new AtomicBoolean();
        source.onCancel(() -> {
            throw error;
        });
        source.onCancel(() -> laterRan.set(true));

        final AssertionError failure = assertThrows(AssertionError.class, source::cancel);

        assertAll(
                () -> assertThat(failure).isSameAs(error),
                () -> assertThat(laterRan.get()).isTrue());
    }

    @Test
    @DisplayName("listeners may cancel reentrantly, register immediately and close a pending action")
    void supportsReentrantListenerOperations() {
        final CancellationSource source = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        final AtomicBoolean secondCancel = new AtomicBoolean(true);
        final AtomicReference<CancellationSource.Registration> pending = new AtomicReference<>();
        source.onCancel(() -> {
            events.add("first");
            secondCancel.set(source.cancel());
            source.onCancel(() -> events.add("immediate"));
        });
        source.onCancel(() -> pending.get().close());
        pending.set(source.onCancel(() -> events.add("closed")));

        source.cancel();

        assertAll(
                () -> assertThat(secondCancel.get()).isFalse(),
                () -> assertThat(events).containsExactly("first", "immediate"));
    }

    @Test
    @DisplayName("linking to an already cancelled source starts the child cancelled without registration")
    void linksToAlreadyCancelledParent() {
        final CancellationSource parent = CancellationSource.create();
        parent.cancel();

        final CancellationSource child = CancellationSource.linkedTo(parent.token());

        assertAll(
                () -> assertThat(child.isCancelled()).isTrue(),
                () -> assertThat(child.cancel()).isFalse(),
                () -> assertThat(parent.registrationCount()).isZero());
    }

    @Test
    @DisplayName("a combination parent is observed by polling and does not push child listeners")
    void pollsCombinationParent() {
        final CancellationSource first = CancellationSource.create();
        final CancellationSource second = CancellationSource.create();
        final Cancellation combined = Cancellation.anyOf(first.token(), second.token());
        final CancellationSource child = CancellationSource.linkedTo(combined);
        final AtomicInteger calls = new AtomicInteger();
        child.onCancel(calls::incrementAndGet);

        first.cancel();

        assertAll(
                () -> assertThat(child.isCancelled()).isTrue(),
                () -> assertThat(calls.get()).isZero(),
                () -> assertThat(child.cancel()).isTrue(),
                () -> assertThat(calls.get()).isEqualTo(1));
    }

    @Test
    @DisplayName("direct child cancellation removes its parent link without cancelling the parent")
    void childCancellationDetachesParentLink() {
        final CancellationSource parent = CancellationSource.create();
        final CancellationSource child = CancellationSource.linkedTo(parent.token());

        assertThat(parent.registrationCount()).isEqualTo(1);
        child.cancel();

        assertAll(
                () -> assertThat(parent.registrationCount()).isZero(),
                () -> assertThat(parent.isCancelled()).isFalse(),
                () -> assertThat(child.isCancelled()).isTrue());
    }

    @Test
    @DisplayName("linked propagation uses recursive depth-first registration order without recursion")
    void propagatesInDepthFirstOrder() {
        final CancellationSource root = CancellationSource.create();
        final List<String> events = new ArrayList<>();
        root.onCancel(() -> events.add("r1"));
        final CancellationSource child = CancellationSource.linkedTo(root.token());
        child.onCancel(() -> events.add("c1a"));
        final CancellationSource grandchild = CancellationSource.linkedTo(child.token());
        grandchild.onCancel(() -> events.add("g"));
        child.onCancel(() -> events.add("c1b"));
        root.onCancel(() -> events.add("r2"));

        root.cancel();

        assertThat(events).containsExactly("r1", "c1a", "g", "c1b", "r2");
    }

    @Test
    @DisplayName("a one-hundred-thousand-source chain polls and propagates without stack overflow")
    void handlesDeepLinkedChainIteratively() {
        final CancellationSource root = CancellationSource.create();
        CancellationSource leaf = root;
        for (int depth = 0; depth < 100_000; depth++) {
            leaf = CancellationSource.linkedTo(leaf.token());
        }
        final CancellationSource retainedLeaf = leaf;
        final AtomicInteger calls = new AtomicInteger();
        retainedLeaf.onCancel(calls::incrementAndGet);

        assertThat(retainedLeaf.isCancelled()).isFalse();
        root.cancel();

        assertAll(
                () -> assertThat(retainedLeaf.isCancelled()).isTrue(),
                () -> assertThat(calls.get()).isEqualTo(1));
    }

    @Test
    @DisplayName("closing one million transient child links removes every parent node in constant time")
    void closesManyChildLinks() {
        final CancellationSource parent = CancellationSource.create();
        for (int index = 0; index < 1_000_000; index++) {
            final CancellationSource child = CancellationSource.linkedTo(parent.token());
            child.close();
        }

        assertThat(parent.registrationCount()).isZero();
    }

    @Test
    @DisplayName("retained child links close correctly in creation and reverse order")
    void closesRetainedChildrenInEitherOrder() {
        final CancellationSource forwardParent = CancellationSource.create();
        final List<CancellationSource> forward = new ArrayList<>(10_000);
        for (int index = 0; index < 10_000; index++) {
            forward.add(CancellationSource.linkedTo(forwardParent.token()));
        }
        for (final CancellationSource child : forward) {
            child.close();
        }

        final CancellationSource reverseParent = CancellationSource.create();
        final List<CancellationSource> reverse = new ArrayList<>(10_000);
        for (int index = 0; index < 10_000; index++) {
            reverse.add(CancellationSource.linkedTo(reverseParent.token()));
        }
        for (int index = reverse.size() - 1; index >= 0; index--) {
            reverse.get(index).close();
        }

        assertAll(
                () -> assertThat(forwardParent.registrationCount()).isZero(),
                () -> assertThat(reverseParent.registrationCount()).isZero());
    }

    @Test
    @DisplayName("randomly closing retained child links removes every parent registration")
    void closesRetainedChildrenInRandomOrder() {
        final CancellationSource parent = CancellationSource.create();
        final List<CancellationSource> children = new ArrayList<>(10_000);
        for (int index = 0; index < 10_000; index++) {
            children.add(CancellationSource.linkedTo(parent.token()));
        }
        Collections.shuffle(children, new Random(0L));
        for (final CancellationSource child : children) {
            child.close();
        }

        assertThat(parent.registrationCount()).isZero();
    }

    @Test
    @DisplayName("a closed linked source remains usable and polls its parent without listener propagation")
    void closedChildRemainsUsable() {
        final CancellationSource parent = CancellationSource.create();
        final CancellationSource child = CancellationSource.linkedTo(parent.token());
        final AtomicInteger calls = new AtomicInteger();
        child.onCancel(calls::incrementAndGet);
        child.close();
        child.close();

        parent.cancel();
        final boolean ownCancellation = child.cancel();

        assertAll(
                () -> assertThat(parent.registrationCount()).isZero(),
                () -> assertThat(child.isCancelled()).isTrue(),
                () -> assertThat(calls.get()).isEqualTo(1),
                () -> assertThat(ownCancellation).isTrue());
    }

    @Test
    @DisplayName("a foreign parent's cancellation subtype propagates unchanged through a child and budget")
    void preservesForeignParentReason() {
        final TestCancelled reason = new TestCancelled("revision superseded");
        final CancellationSource child = CancellationSource.linkedTo(new ReasonCancellation(reason));
        final Budget budget = Budget.create(BudgetLimits.defaults(), child.token());

        assertAll(
                () -> assertThatThrownBy(child.token()::checkCancelled).isSameAs(reason),
                () -> assertThatThrownBy(budget::step).isSameAs(reason));
    }

    @Test
    @DisplayName("source text distinguishes unlinked, linked, cancelled and closed state")
    void rendersLifecycleState() {
        final CancellationSource unlinked = CancellationSource.linkedTo(Cancellation.NONE);
        final CancellationSource parent = CancellationSource.create();
        final CancellationSource linked = CancellationSource.linkedTo(parent.token());
        linked.cancel();
        linked.close();

        assertAll(
                () -> assertThat(unlinked)
                        .hasToString("CancellationSource[cancelled=false, linked=false, closed=false]"),
                () -> assertThat(linked)
                        .hasToString("CancellationSource[cancelled=true, linked=true, closed=true]"));
    }

    @Test
    @DisplayName("linking and listener registration reject null parameters by name")
    void rejectsNulls() {
        final CancellationSource source = CancellationSource.create();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CancellationSource.linkedTo(null))
                        .withMessage("parent"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> source.onCancel(null))
                        .withMessage("action"));
    }

    /**
     * Throws an arbitrary checked throwable through a functional interface that declares no checked exception.
     *
     * @param <T> unchecked type inferred by the call site
     * @param thrown the actual throwable to propagate
     * @throws T always, with {@code thrown} as the runtime object
     */
    // Type erasure permits the test to exercise checked-listener wrapping without reflection.
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void sneakyThrow(@NotNull final Throwable thrown) throws T {
        throw (T) thrown;
    }

    /**
     * Always reports cancellation and throws one preallocated reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ReasonCancellation implements Cancellation {

        /**
         * Exact cancellation reason expected by callers.
         */
        @NotNull
        private final TestCancelled reason;

        /**
         * Creates a foreign reason token.
         *
         * @param reason the exception to propagate
         */
        private ReasonCancellation(@NotNull final TestCancelled reason) {
            this.reason = reason;
        }

        /**
         * Reports permanent cancellation.
         *
         * @return always {@code true}
         */
        @Override
        public boolean isCancelled() {
            return true;
        }

        /**
         * Throws the preallocated reason.
         *
         * @throws TestCancelled always
         */
        @Override
        public void checkCancelled() {
            throw this.reason;
        }
    }

    /**
     * Exposes a stackless custom cancellation reason.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TestCancelled extends CancelledException {

        /**
         * Serialization version for the test subtype.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * Creates a stackless reason.
         *
         * @param message the reason text
         */
        private TestCancelled(@NotNull final String message) {
            super(message, false);
        }
    }
}

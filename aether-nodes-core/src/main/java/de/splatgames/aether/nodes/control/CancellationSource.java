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

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.VisibleForTesting;

import java.lang.reflect.UndeclaredThrowableException;
import java.util.ArrayDeque;
import java.util.Objects;

/**
 * Owns a settable cancellation token and synchronously notifies registered listeners.
 *
 * <h2>Usage</h2>
 * A linked source follows a request-wide or server-wide parent while retaining an independent cancellation switch. The
 * link is a registration and should be closed when the child operation finishes.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=linkedSource :
 * final CancellationSource server = CancellationSource.create();
 * final List<String> events = new ArrayList<>();
 * final List<String> result;
 * try (CancellationSource request = CancellationSource.linkedTo(server.token())) {
 *     request.onCancel(() -> events.add("request cancelled"));
 *     server.cancel();
 *     events.add(String.valueOf(request.isCancelled()));
 *     result = List.copyOf(events);
 * }
 * return result;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Cancellation and listeners</h2>
 * {@link #cancel()} sets the source's own flag once, returns whether that call changed it, and runs open listeners on
 * the cancelling thread in registration order. Linked descendants are cancelled in depth-first pre-order without
 * recursion. Every listener and open linked descendant is processed even if a listener fails. The first failure is
 * rethrown
 * after propagation; later failures are attached as suppressed exceptions when the first failure permits suppression.
 *
 * <p>A listener registered after the own flag is set runs immediately on the registering thread. If registration races
 * an in-progress cancellation, that immediate listener can run before an earlier listener has finished. Closing a
 * registration prevents its action when close wins the race and is idempotent.
 *
 * <h2>Link lifecycle</h2>
 * A child linked directly to another source's token receives listener propagation. A child linked to any other
 * cancellation implementation, including an {@link Cancellation#anyOf(java.util.Collection)} combination, follows it
 * only by polling. Closing the child removes an open direct registration without cancelling either source. The child
 * remains usable after close and continues to observe its parent by polling; a close racing parent cancellation may
 * still lose the race and receive propagation.
 *
 * <p>A linked child holds its parent strongly for its lifetime. A source parent holds the child only until the link is
 * closed, the child is cancelled, or the parent detaches the link during cancellation.
 *
 * <h2>Thread safety</h2>
 * All methods are thread-safe. {@link #token()} and {@link #isCancelled()} are lock-free. Mutation takes at most one
 * source monitor at a time, and no monitor is held while user actions run. Parent-chain polling and linked propagation
 * are iterative with respect to source depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cancellation
 */
public final class CancellationSource implements AutoCloseable {

    /**
     * Registration returned after an action has already run.
     */
    @NotNull
    private static final Registration NO_REGISTRATION = new InertRegistration();

    /**
     * Guards the intrusive listener list, lifecycle flag and parent-link handle.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Own cancellation state, written while holding {@link #lock} and read lock-free.
     */
    private volatile boolean cancelled;

    /**
     * Parent token retained for polling, or {@code null} for an unlinked source.
     */
    @Nullable
    private final Cancellation parent;

    /**
     * Registration node stored in a source parent while the direct link is open.
     */
    @Nullable
    private Node parentLink;

    /**
     * First open registration, guarded by {@link #lock}.
     */
    @Nullable
    private Node head;

    /**
     * Last open registration, guarded by {@link #lock}.
     */
    @Nullable
    private Node tail;

    /**
     * Number of open listener and child-link registrations, guarded by {@link #lock}.
     */
    private int count;

    /**
     * Whether {@link #close()} has detached the parent registration, guarded by {@link #lock}.
     */
    private boolean closed;

    /**
     * Stable read-only view returned to consumers.
     */
    @NotNull
    private final Token token;

    /**
     * Creates an unpublished source retaining an optional parent for polling.
     *
     * @param parent the parent token, or {@code null} for no link
     */
    private CancellationSource(@Nullable final Cancellation parent) {
        this.parent = parent;
        this.token = new Token(this);
    }

    /**
     * Creates an independent source whose token is initially not cancelled.
     *
     * @return a new unlinked source
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static CancellationSource create() {
        return new CancellationSource(null);
    }

    /**
     * Creates a source that observes a parent token in addition to its own flag.
     *
     * <p>A parent that is exactly {@link Cancellation#NONE} produces an unlinked source. When the parent is a source
     * token, the new child registers for synchronous propagation unless that source is already cancelled. Other parent
     * implementations are polled and do not cause child listeners to run on their own.
     *
     * @param parent the cancellation token to observe
     * @return a new linked source, or an ordinary unlinked source for {@link Cancellation#NONE}
     * @throws NullPointerException if {@code parent} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    // Cancellation.NONE is the documented identity value for normalization and linking.
    @SuppressWarnings("ReferenceEquality")
    public static CancellationSource linkedTo(@NotNull final Cancellation parent) {
        Objects.requireNonNull(parent, "parent");
        if (parent == Cancellation.NONE) {
            return create();
        }

        final CancellationSource source = new CancellationSource(parent);
        if (parent instanceof Token parentToken) {
            final CancellationSource parentSource = parentToken.source;
            synchronized (parentSource.lock) {
                if (parentSource.cancelled) {
                    source.cancelled = true;
                } else {
                    final Node link = new Node(parentSource, null, source);
                    parentSource.append(link);
                    source.parentLink = link;
                }
            }
        }
        return source;
    }

    /**
     * Returns the stable read-only token for the source.
     *
     * @return the same token instance on every invocation
     */
    @NotNull
    @Contract(pure = true)
    public Cancellation token() {
        return this.token;
    }

    /**
     * Sets the source's own cancellation flag and propagates to open registrations.
     *
     * <p>A source that only observes cancellation through its parent still changes its own flag and returns
     * {@code true} on its first direct cancellation. Listeners run synchronously in registration order. Reentrant
     * cancellation of the same source returns {@code false}; a reentrantly registered listener runs immediately.
     *
     * @return {@code true} only when this call changed the source's own flag
     * @throws RuntimeException if the first listener failure is a runtime exception
     * @throws Error if the first listener failure is an error
     * @throws UndeclaredThrowableException if the first listener failure is a checked throwable
     */
    public boolean cancel() {
        final Node[] initial = detach(this);
        if (initial == null) {
            return false;
        }

        final ArrayDeque<Node> work = new ArrayDeque<>();
        pushReverse(work, initial);
        Throwable failure = null;
        while (!work.isEmpty()) {
            final Node node = work.pop();
            if (node.closed) {
                continue;
            }
            final CancellationSource child = node.child;
            if (child != null) {
                final Node[] childNodes = detach(child);
                if (childNodes != null) {
                    pushReverse(work, childNodes);
                }
                continue;
            }

            final Runnable action = node.action;
            if (action != null) {
                try {
                    action.run();
                } catch (final Throwable thrown) {
                    if (failure == null) {
                        failure = thrown;
                    } else {
                        addSuppressedIfDistinct(failure, thrown);
                    }
                }
            }
        }

        if (failure instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure != null) {
            throw new UndeclaredThrowableException(failure, "cancellation listener threw a checked exception");
        }
        return true;
    }

    /**
     * Reports whether this source or any parent in its token chain is currently cancelled.
     *
     * @return {@code true} if own or inherited cancellation is visible
     */
    @Contract(pure = true)
    public boolean isCancelled() {
        return this.token.isCancelled();
    }

    /**
     * Registers an action to run synchronously when the source's own flag is set.
     *
     * <p>If that flag is already set, the action runs before the method returns on the calling thread and the returned
     * registration is an inert handle. Cancellation observed only through a polling parent does not make registration
     * immediate.
     *
     * @param action the listener action
     * @return a handle whose idempotent close detaches the listener
     * @throws NullPointerException if {@code action} is {@code null}
     * @throws RuntimeException if an immediately run action throws a runtime exception
     * @throws Error if an immediately run action throws an error
     */
    @NotNull
    public Registration onCancel(@NotNull final Runnable action) {
        Objects.requireNonNull(action, "action");
        synchronized (this.lock) {
            if (!this.cancelled) {
                final Node node = new Node(this, action, null);
                this.append(node);
                return node;
            }
        }
        action.run();
        return NO_REGISTRATION;
    }

    /**
     * Removes the open registration on a source parent without requesting cancellation.
     *
     * <p>Closing is idempotent. The source, token, listeners and direct cancellation remain usable afterwards, and the
     * retained parent is still observed by polling.
     */
    @Override
    public void close() {
        final Node link;
        synchronized (this.lock) {
            if (this.closed) {
                return;
            }
            this.closed = true;
            link = this.parentLink;
            this.parentLink = null;
        }
        if (link != null) {
            link.close();
        }
    }

    /**
     * Renders own cancellation, whether a parent was configured, and link-close state.
     *
     * <p>The inherited cancellation state is deliberately not substituted for the own flag.
     *
     * @return a bounded lifecycle summary
     */
    @NotNull
    @Override
    public String toString() {
        final boolean isClosed;
        synchronized (this.lock) {
            isClosed = this.closed;
        }
        return "CancellationSource[cancelled=" + this.cancelled + ", linked=" + (this.parent != null)
                + ", closed=" + isClosed + "]";
    }

    /**
     * Returns the number of listener and child-link nodes currently attached to the source.
     *
     * @return the current registration count
     */
    @VisibleForTesting
    int registrationCount() {
        synchronized (this.lock) {
            return this.count;
        }
    }

    /**
     * Appends a newly linked node in registration order while the owner lock is held.
     *
     * @param node the node owned by this source
     */
    private void append(@NotNull final Node node) {
        final Node previous = this.tail;
        node.prev = previous;
        node.linked = true;
        if (previous == null) {
            this.head = node;
        } else {
            previous.next = node;
        }
        this.tail = node;
        this.count++;
    }

    /**
     * Removes an open node in constant time while the owner lock is held.
     *
     * @param node the linked node owned by this source
     */
    private void unlink(@NotNull final Node node) {
        final Node previous = node.prev;
        final Node next = node.next;
        if (previous == null) {
            this.head = next;
        } else {
            previous.next = next;
        }
        if (next == null) {
            this.tail = previous;
        } else {
            next.prev = previous;
        }
        node.prev = null;
        node.next = null;
        node.linked = false;
        this.count--;
    }

    /**
     * Atomically sets one source's own flag and detaches its registrations for lock-free processing.
     *
     * @param source the source to cancel
     * @return detached nodes in registration order, an empty array when none exist, or {@code null} when already
     *         cancelled
     */
    @Nullable
    private static Node[] detach(@NotNull final CancellationSource source) {
        final Node[] nodes;
        final Node link;
        synchronized (source.lock) {
            if (source.cancelled) {
                return null;
            }
            source.cancelled = true;
            nodes = new Node[source.count];
            int index = 0;
            for (Node node = source.head; node != null; node = node.next) {
                nodes[index++] = node;
                node.linked = false;
                node.prev = null;
            }
            for (final Node node : nodes) {
                node.next = null;
            }
            source.head = null;
            source.tail = null;
            source.count = 0;
            link = source.parentLink;
            source.parentLink = null;
        }
        if (link != null) {
            link.close();
        }
        return nodes;
    }

    /**
     * Pushes a detached list backwards so stack popping preserves registration order.
     *
     * @param work the explicit propagation stack
     * @param nodes detached nodes in registration order
     */
    private static void pushReverse(@NotNull final ArrayDeque<Node> work, @NotNull final Node[] nodes) {
        for (int index = nodes.length - 1; index >= 0; index--) {
            work.push(nodes[index]);
        }
    }

    /**
     * Adds a later listener failure unless it is the exact same throwable as the first.
     *
     * @param first the first listener failure
     * @param later a subsequent listener failure
     */
    // Throwable rejects self-suppression even when suppression is disabled, so identity must be checked first.
    @SuppressWarnings("ReferenceEquality")
    private static void addSuppressedIfDistinct(@NotNull final Throwable first, @NotNull final Throwable later) {
        if (first != later) {
            first.addSuppressed(later);
        }
    }

    /**
     * Detaches one cancellation listener or linked child from its source.
     *
     * <p>Closing is idempotent. If close completes before cancellation reaches the node, the listener does not run and
     * a linked child is not cancelled by that propagation. A race may still let the node run, but never more than once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Registration extends AutoCloseable {

        /**
         * Detaches the registration without requesting cancellation.
         */
        @Override
        void close();
    }

    /**
     * Represents the already-completed registration returned after an immediate listener action.
     *
     * <p>The singleton has no owner-list node to detach, so it is permanently closed and renders with the same stable
     * registration format as a detached node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class InertRegistration implements Registration {

        /**
         * Completes the idempotent no-op close operation for an already-completed registration.
         */
        @Override
        public void close() {
        }

        /**
         * Renders the completed lifecycle state without a generated lambda identity.
         *
         * @return a stable closed registration summary
         */
        @NotNull
        @Override
        public String toString() {
            return "CancellationSource.Registration[closed=true]";
        }
    }

    /**
     * Provides the stable read-only view and recognizes source-parent chains for iterative polling.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Token implements Cancellation {

        /**
         * Source whose own flag and parent chain the token observes.
         */
        @NotNull
        private final CancellationSource source;

        /**
         * Creates the sole token view for a source.
         *
         * @param source the owning source
         */
        private Token(@NotNull final CancellationSource source) {
            this.source = source;
        }

        /**
         * Walks source-token parents without recursion and delegates only at a foreign parent.
         *
         * @return {@code true} if an own source flag or foreign parent currently reports cancellation
         */
        @Override
        @Contract(pure = true)
        public boolean isCancelled() {
            CancellationSource current = this.source;
            while (true) {
                if (current.cancelled) {
                    return true;
                }
                final Cancellation currentParent = current.parent;
                if (currentParent == null) {
                    return false;
                }
                if (currentParent instanceof Token parentToken) {
                    current = parentToken.source;
                } else {
                    return currentParent.isCancelled();
                }
            }
        }

        /**
         * Walks source-token parents and preserves a foreign parent's cancellation exception instance.
         *
         * @throws CancelledException if an own source flag or foreign parent requests cancellation
         */
        @Override
        public void checkCancelled() {
            CancellationSource current = this.source;
            while (true) {
                if (current.cancelled) {
                    throw CancelledException.shared();
                }
                final Cancellation currentParent = current.parent;
                if (currentParent == null) {
                    return;
                }
                if (currentParent instanceof Token parentToken) {
                    current = parentToken.source;
                } else {
                    currentParent.checkCancelled();
                    return;
                }
            }
        }

        /**
         * Renders the inherited cancellation state without exposing the source mutator.
         *
         * @return a bounded token summary
         */
        @NotNull
        @Override
        public String toString() {
            return "CancellationSource.token[cancelled=" + this.isCancelled() + "]";
        }
    }

    /**
     * Stores one O(1)-removable listener or child link in an owner's intrusive list.
     *
     * <p>Exactly one of {@link #action} and {@link #child} is non-null. Link fields are guarded by the owner's lock;
     * {@link #closed} is volatile so detached propagation can observe a concurrent close without taking that lock.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node implements Registration {

        /**
         * Source whose intrusive list contains the node while linked.
         */
        @NotNull
        private final CancellationSource owner;

        /**
         * User action for a listener node, or {@code null} for a child link.
         */
        @Nullable
        private final Runnable action;

        /**
         * Linked child for a propagation node, or {@code null} for a listener.
         */
        @Nullable
        private final CancellationSource child;

        /**
         * Previous node while linked, guarded by the owner lock.
         */
        @Nullable
        private Node prev;

        /**
         * Next node while linked, guarded by the owner lock.
         */
        @Nullable
        private Node next;

        /**
         * Whether the node is currently in the owner list, guarded by the owner lock.
         */
        private boolean linked;

        /**
         * Whether the registration has been closed.
         */
        private volatile boolean closed;

        /**
         * Creates one listener or child-link node from already validated mutually exclusive payloads.
         *
         * @param owner the list owner
         * @param action the listener action, or {@code null} for a child link
         * @param child the linked child, or {@code null} for a listener
         */
        private Node(@NotNull final CancellationSource owner, @Nullable final Runnable action,
                     @Nullable final CancellationSource child) {
            this.owner = owner;
            this.action = action;
            this.child = child;
        }

        /**
         * Marks the registration closed before removing an open node in constant time.
         */
        @Override
        public void close() {
            this.closed = true;
            synchronized (this.owner.lock) {
                if (this.linked) {
                    this.owner.unlink(this);
                }
            }
        }

        /**
         * Renders only the lifecycle state relevant to registration users.
         *
         * @return a bounded registration summary
         */
        @NotNull
        @Override
        public String toString() {
            return "CancellationSource.Registration[closed=" + this.closed + "]";
        }
    }
}

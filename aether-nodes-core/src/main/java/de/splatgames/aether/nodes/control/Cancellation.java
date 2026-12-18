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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Exposes a thread-safe cooperative cancellation request to long-running work.
 *
 * <h2>Usage</h2>
 * Operations poll at a documented bounded interval and call {@link #checkCancelled()} when a request should abort the
 * current operation. Several independent reasons can be combined without nesting.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=polling :
 * final CancellationSource user = CancellationSource.create();
 * final CancellationSource shutdown = CancellationSource.create();
 * final Cancellation cancellation = Cancellation.anyOf(user.token(), shutdown.token());
 * int processed = 0;
 * try {
 *     for (int item = 0; item < 10; item++) {
 *         cancellation.checkCancelled();
 *         processed++;
 *         if (processed == 4) {
 *             user.cancel();
 *         }
 *     }
 * } catch (final CancelledException ignored) {
 *     // The API boundary represents cancellation in its result.
 * }
 * return processed;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A {@code true} result from {@link #isCancelled()} means cancellation is requested at that instant. Implementations
 * normally keep that state permanently, but callers must not depend on stickiness because a polling implementation may
 * later return {@code false}. The default check throws the shared stackless exception. An override may throw a
 * {@link CancelledException} subclass that carries a more specific reason, and combinations preserve that exception by
 * delegating checks to their components in order.
 *
 * <p>{@link #anyOf(Cancellation, Cancellation)} and {@link #anyOf(Collection)} flatten existing combinations, discard
 * {@link #NONE}, and remove repeated components by identity while preserving first-occurrence order. Empty combinations
 * are {@code NONE}; a one-component combination is that same component instance. Collection normalization snapshots the
 * collection first and takes quadratic time in the number of distinct components.
 *
 * <h2>Thread safety</h2>
 * Implementations must be thread-safe because worker threads poll while another thread requests cancellation.
 * Implementations must also make polling cheap and non-blocking for use inside hot loops. {@code NONE} and combinations
 * are immutable and thread-safe; a combination is usable concurrently when each component satisfies this contract.
 *
 * <h2>Implementing</h2>
 * Nodes modules and applications may implement the interface for linked or snapshot-specific tokens. An implementation
 * of {@link #checkCancelled()} returns normally or throws only {@code CancelledException} or one of its subclasses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CancellationSource#token()
 */
@FunctionalInterface
public interface Cancellation {

    /**
     * Represents the absence of cancellation.
     *
     * <p>Operations without a cancellation parameter use this identity-compared value. It is never cancelled, its check
     * is a no-op, and its string form is {@code "Cancellation.NONE"}.
     */
    @NotNull
    // NeverCancelled is instantiated only here, so initialization cannot begin through the implementation class.
    @SuppressWarnings("ClassInitializationDeadlock")
    Cancellation NONE = new NeverCancelled();

    /**
     * Reports whether cancellation is requested at the instant of the call.
     *
     * @return {@code true} when the current operation should stop
     */
    @Contract(pure = true)
    boolean isCancelled();

    /**
     * Aborts when cancellation is requested.
     *
     * @throws CancelledException if cancellation is requested
     */
    default void checkCancelled() {
        if (this.isCancelled()) {
            throw CancelledException.shared();
        }
    }

    /**
     * Returns the canonical token that never requests cancellation.
     *
     * @return {@link #NONE}, by identity
     */
    @NotNull
    @Contract(pure = true)
    static Cancellation none() {
        return NONE;
    }

    /**
     * Combines two cancellation reasons in polling order.
     *
     * <p>Existing combinations are flattened, {@link #NONE} is discarded, and identity duplicates are removed. If only
     * one component remains, that exact component is returned.
     *
     * @param first the component checked first
     * @param second the component checked second
     * @return the normalized cancellation token
     * @throws NullPointerException if {@code first} or {@code second} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static Cancellation anyOf(@NotNull final Cancellation first, @NotNull final Cancellation second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        final List<Cancellation> kept = new ArrayList<>(2);
        append(first, kept);
        append(second, kept);
        return finish(kept);
    }

    /**
     * Combines a snapshot of cancellation reasons in iteration order.
     *
     * <p>The collection is converted to an array before its elements are inspected. A null-element message therefore
     * reports the index in that snapshot. Normalization takes quadratic time in the number of distinct components.
     *
     * @param cancellations the components to combine
     * @return the normalized cancellation token, or {@link #NONE} for an empty collection
     * @throws NullPointerException if {@code cancellations} is {@code null} or its snapshot contains a null element
     */
    @NotNull
    @Contract(pure = true)
    static Cancellation anyOf(@NotNull final Collection<? extends Cancellation> cancellations) {
        Objects.requireNonNull(cancellations, "cancellations");
        final Object[] snapshot = cancellations.toArray();
        final List<Cancellation> kept = new ArrayList<>(snapshot.length);
        for (int index = 0; index < snapshot.length; index++) {
            final Object component = snapshot[index];
            if (component == null) {
                throw new NullPointerException("cancellations contains null at index " + index);
            }
            append((Cancellation) component, kept);
        }
        return finish(kept);
    }

    /**
     * Adds one component or the flattened contents of one combination.
     *
     * @param component the non-null component to normalize
     * @param kept the mutable first-occurrence list
     */
    private static void append(@NotNull final Cancellation component, @NotNull final List<Cancellation> kept) {
        if (component instanceof AnyCancellation combination) {
            for (final Cancellation nested : combination.components()) {
                addIfNew(nested, kept);
            }
        } else {
            addIfNew(component, kept);
        }
    }

    /**
     * Discards the no-cancellation identity and prior occurrences of the same object.
     *
     * @param component the component to consider
     * @param kept the mutable first-occurrence list
     */
    // Cancellation normalization deliberately uses identity rather than implementation-defined equality.
    @SuppressWarnings("ReferenceEquality")
    private static void addIfNew(@NotNull final Cancellation component, @NotNull final List<Cancellation> kept) {
        if (component == NONE) {
            return;
        }
        for (final Cancellation previous : kept) {
            if (previous == component) {
                return;
            }
        }
        kept.add(component);
    }

    /**
     * Chooses the canonical representation for normalized components.
     *
     * @param kept the normalized components in polling order
     * @return {@link #NONE}, the sole component, or a new immutable combination
     */
    @NotNull
    private static Cancellation finish(@NotNull final List<Cancellation> kept) {
        return switch (kept.size()) {
            case 0 -> NONE;
            case 1 -> kept.getFirst();
            default -> new AnyCancellation(kept.toArray(Cancellation[]::new));
        };
    }
}

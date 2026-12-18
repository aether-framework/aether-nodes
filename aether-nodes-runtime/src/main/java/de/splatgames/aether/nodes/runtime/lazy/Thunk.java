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

package de.splatgames.aether.nodes.runtime.lazy;

import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.nodes.runtime.ThunkCycleDetected;
import de.splatgames.aether.nodes.runtime.internal.ContextAccess;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Memoizes one call-by-need computation with blackholing cycle detection.
 *
 * <h2>States</h2>
 * <table>
 *     <caption>State transitions</caption>
 *     <tr><th>State</th><th>Force behaviour</th><th>Next state</th></tr>
 *     <tr><td>pending</td><td>enters a guest call and runs the computation</td><td>done, failed or pending</td></tr>
 *     <tr><td>forcing</td><td>reports {@code AN0658} with the cycle</td><td>pending after unwind</td></tr>
 *     <tr><td>done</td><td>charges one step and returns the memoized value</td><td>done</td></tr>
 *     <tr><td>failed</td><td>charges one step and rethrows the recorded throwable</td><td>failed</td></tr>
 * </table>
 *
 * <p>A pending force counts as a guest call named {@code force <description>} at the caller's current location, so
 * the context's call-depth limit applies. A same-context cycle produces a {@link ThunkCycleDetected} whose
 * outermost-first chain contains at most {@code maxCallDepth + 1} entries and whose final entry repeats the first
 * cycle value. A cross-context re-entry contains at most {@code maxCallDepth + 2} entries because it includes the
 * re-entered thunk at both ends. Outer forcing calls that are not part of the cycle remain visible in the guest stack
 * trace but are excluded from the dependency chain.
 *
 * <p>An {@link EvaluationAbort}, a virtual-machine resource error, or a throwable for which cancellation,
 * interruption or a deadline becomes observable while it is handled returns the thunk to pending so a fresh context can
 * try again. A computation that returns after swallowing an abort also returns the thunk to pending and the sticky
 * abort is rethrown. Any other runtime exception or error is
 * recorded and rethrown by identity on every later force. A checked throwable raised through an unchecked mechanism is
 * wrapped once in an {@link IllegalStateException} and that wrapper is recorded. A settled force always charges one
 * step, including a failed force, so a poisoned context rethrows its abort before exposing a value or failure.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=forceLazyValue :
 * final int[] calls = new int[1];
 * final Thunk<Long> value = Thunk.of("answer", null, context -> {
 *     calls[0]++;
 *     context.step();
 *     return 42L;
 * });
 * final ExecutionContext context = ExecutionContext.builder().build();
 * return value.force(context) + " " + value.force(context) + " " + calls[0];
 * }
 * <!-- @formatter:on -->
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=detectThunkCycle :
 * final AtomicReference<Thunk<Long>> self = new AtomicReference<>();
 * final Thunk<Long> loop = Thunk.of("loop", null, context -> self.get().force(context));
 * self.set(loop);
 * try {
 *     loop.force(ExecutionContext.builder().build());
 *     return "unexpected";
 * } catch (final ThunkCycleDetected cycle) {
 *     return cycle.getMessage() + " " + cycle.chain().size();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * A thunk is confined to one evaluating thread at a time. Concurrent forcing is unsupported: a second thread can
 * observe the forcing state and report a false cycle. Transfer to another thread requires a happens-before edge after
 * the former
 * owner stops using it. A thunk must not be stored as a memoized query result because its context-dependent failure and
 * retry semantics are independent of query invalidation.
 *
 * @param <V> the memoized value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ThunkComputation
 * @see ThunkCycleDetected
 */
public final class Thunk<V> {

    /**
     * Computation has not completed and can be forced.
     */
    private static final int PENDING = 0;

    /**
     * Computation is active and re-entry is a cycle.
     */
    private static final int FORCING = 1;

    /**
     * Computation completed normally and its value is memoized.
     */
    private static final int DONE = 2;

    /**
     * Computation threw a persistent non-abort failure.
     */
    private static final int FAILED = 3;

    /**
     * Human-readable value name used in calls and diagnostics.
     */
    @NotNull
    private final String description;

    /**
     * Optional source location where the lazy value was defined.
     */
    @Nullable
    private final Span definition;

    /**
     * Pending computation, cleared after normal completion or a persistent failure.
     */
    @Nullable
    private ThunkComputation<? extends V> computation;

    /**
     * One of the four private state constants.
     */
    private int state;

    /**
     * Memoized value, which may itself be {@code null}.
     */
    @Nullable
    private V value;

    /**
     * Recorded runtime exception or error in the failed state.
     */
    @Nullable
    private Throwable failure;

    /**
     * Next outer forcing thunk in the active context, retained only while forcing.
     */
    @Nullable
    private Thunk<?> forcingParent;

    /**
     * Context that owns the active forcing state, retained only while forcing.
     */
    @Nullable
    private ExecutionContext forcingContext;

    /**
     * Creates one pending or ready thunk with owned state.
     *
     * @param description the non-null human-readable description
     * @param definition the optional definition location
     * @param computation the pending computation, or {@code null} for a ready thunk
     * @param state the initial state
     * @param value the initial ready value, or {@code null}
     */
    private Thunk(@NotNull final String description, @Nullable final Span definition,
                  @Nullable final ThunkComputation<? extends V> computation, final int state,
                  @Nullable final V value) {
        this.description = description;
        this.definition = definition;
        this.computation = computation;
        this.state = state;
        this.value = value;
    }

    /**
     * Creates a pending lazy value.
     *
     * <p>The description may be empty. It is used verbatim in guest call frames and cycle diagnostics, but bounded to
     * 80 UTF-16 units where it appears in exceptions and string representations.
     *
     * @param <V> the value type
     * @param description the human-readable value name
     * @param definition the optional definition location carried into cycle frames
     * @param computation the computation invoked on the first force attempt
     * @return a new pending thunk
     * @throws NullPointerException if {@code description} or {@code computation} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static <V> Thunk<V> of(@NotNull final String description, @Nullable final Span definition,
                                  @NotNull final ThunkComputation<? extends V> computation) {
        return new Thunk<>(Objects.requireNonNull(description, "description"), definition,
                Objects.requireNonNull(computation, "computation"), PENDING, null);
    }

    /**
     * Creates a thunk whose possibly null value is already memoized.
     *
     * @param <V> the value type
     * @param value the ready value, which may be {@code null}
     * @return a new done thunk with description {@code <ready>}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static <V> Thunk<V> ready(@Nullable final V value) {
        return new Thunk<>("<ready>", null, null, DONE, value);
    }

    /**
     * Forces the computation or returns its settled outcome.
     *
     * <p>A pending force enters and always leaves exactly one guest call when entry succeeds. The context's previous
     * forcing link and depth are restored after success, abort or failure. A call-depth failure occurs before state is
     * changed. Re-entry while forcing does not enter an additional guest call; it poisons the supplied context with
     * {@code AN0658}, so the trace begins with the innermost active forcing call at the re-entry location. When the
     * thunk is active in a different context, the cycle chain begins with this thunk, includes this context's active
     * forcing chain, and ends with this thunk again.
     *
     * @param context the context used for calls, steps, cycle reporting and computation charges
     * @return the memoized or newly computed value, which may be {@code null}
     * @throws NullPointerException if {@code context} is {@code null}
     * @throws EvaluationAbort if a resource limit, cancellation, deadline or lazy cycle aborts evaluation
     * @throws RuntimeException if the computation fails with a runtime exception or checked throwable wrapper
     * @throws Error if the computation fails with an error
     */
    @Nullable
    public V force(@NotNull final ExecutionContext context) {
        Objects.requireNonNull(context, "context");
        switch (this.state) {
            case DONE -> {
                context.step();
                return this.value;
            }
            case FAILED -> {
                context.step();
                throw this.recordedFailure();
            }
            case FORCING -> throw ContextAccess.cycle(context, this.chainTo(context));
            case PENDING -> {
                context.enterCall(new GuestCallSite("force " + this.description, context.currentLocation()));
                this.forcingParent = (Thunk<?>) ContextAccess.forcing(context);
                this.forcingContext = context;
                ContextAccess.setForcing(context, this);
                this.state = FORCING;
                try {
                    final V computed = this.computation.compute(context);
                    final EvaluationAbort sticky = context.abort();
                    if (sticky != null) {
                        this.state = PENDING;
                        throw sticky;
                    }
                    this.value = computed;
                    this.computation = null;
                    this.state = DONE;
                    return computed;
                } catch (final EvaluationAbort abort) {
                    this.state = PENDING;
                    throw abort;
                } catch (final Throwable throwable) {
                    if (throwable instanceof VirtualMachineError || context.abort() != null) {
                        this.state = PENDING;
                        throw throwable;
                    }
                    this.state = PENDING;
                    context.checkpoint();
                    final Throwable recorded;
                    if (throwable instanceof RuntimeException || throwable instanceof Error) {
                        recorded = throwable;
                    } else {
                        recorded = new IllegalStateException("thunk " + this.boundedDescription()
                                + " threw checked " + throwable.getClass().getName(), throwable);
                    }
                    this.failure = recorded;
                    this.computation = null;
                    this.state = FAILED;
                    throw this.recordedFailure();
                } finally {
                    ContextAccess.setForcing(context, this.forcingParent);
                    this.forcingParent = null;
                    this.forcingContext = null;
                    context.exitCall();
                }
            }
            default -> throw new AssertionError("unknown thunk state: " + this.state);
        }
    }

    /**
     * Reports whether the computation completed normally.
     *
     * @return {@code true} only in the done state
     */
    @Contract(pure = true)
    public boolean isDone() {
        return this.state == DONE;
    }

    /**
     * Reports whether the computation is currently active.
     *
     * @return {@code true} only in the forcing state
     */
    @Contract(pure = true)
    public boolean isForcing() {
        return this.state == FORCING;
    }

    /**
     * Reports whether a persistent throwable was recorded.
     *
     * @return {@code true} only in the failed state
     */
    @Contract(pure = true)
    public boolean hasFailed() {
        return this.state == FAILED;
    }

    /**
     * Returns the memoized value without charging a step.
     *
     * @return the done value, which may be {@code null}
     * @throws IllegalStateException if the thunk is pending, forcing or failed
     */
    @Nullable
    @Contract(pure = true)
    public V value() {
        if (this.state != DONE) {
            throw new IllegalStateException("thunk " + this.boundedDescription() + " is not evaluated ("
                    + this.lowerStateName() + ")");
        }
        return this.value;
    }

    /**
     * Returns the complete human-readable description.
     *
     * @return the description supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public String description() {
        return this.description;
    }

    /**
     * Returns the optional definition location carried into cycle frames.
     *
     * @return the definition span, or {@code null} when unknown
     */
    @Nullable
    @Contract(pure = true)
    public Span definition() {
        return this.definition;
    }

    /**
     * Returns a bounded description and current state without rendering the value or failure.
     *
     * @return a bounded diagnostic representation
     */
    @NotNull
    @Override
    public String toString() {
        return "Thunk[" + this.boundedDescription() + ", " + this.upperStateName() + "]";
    }

    /**
     * Builds the dependency cycle ending at this re-entered thunk.
     *
     * @param context the context in which re-entry occurred
     * @return the non-empty cycle with this thunk repeated at the end
     */
    @NotNull
    private List<GuestFrame> chainTo(@NotNull final ExecutionContext context) {
        final boolean sameContext = this.forcingContext == context;
        final List<GuestFrame> chain = new ArrayList<>();
        Thunk<?> node = (Thunk<?>) ContextAccess.forcing(context);
        while (node != null) {
            chain.add(node.frame());
            if (sameContext && node == this) {
                break;
            }
            node = node.forcingParent;
        }
        Collections.reverse(chain);
        if (!sameContext) {
            chain.add(0, this.frame());
        }
        chain.add(this.frame());
        return List.copyOf(chain);
    }

    /**
     * Materializes this thunk's cycle frame.
     *
     * @return a new frame retaining the complete description and optional definition
     */
    @NotNull
    private GuestFrame frame() {
        return new GuestFrame(this.description, this.definition);
    }

    /**
     * Returns the stable lower-case name used in invalid value-access messages.
     *
     * @return {@code pending}, {@code forcing} or {@code failed}
     * @throws AssertionError if called in the done state or with corrupted state
     */
    @NotNull
    private String lowerStateName() {
        return switch (this.state) {
            case PENDING -> "pending";
            case FORCING -> "forcing";
            case FAILED -> "failed";
            case DONE -> throw new AssertionError("done thunk has a value");
            default -> throw new AssertionError("unknown thunk state: " + this.state);
        };
    }

    /**
     * Returns the stable upper-case state name used in string representations.
     *
     * @return one of {@code PENDING}, {@code FORCING}, {@code DONE} or {@code FAILED}
     * @throws AssertionError if the state is corrupted
     */
    @NotNull
    private String upperStateName() {
        return switch (this.state) {
            case PENDING -> "PENDING";
            case FORCING -> "FORCING";
            case DONE -> "DONE";
            case FAILED -> "FAILED";
            default -> throw new AssertionError("unknown thunk state: " + this.state);
        };
    }

    /**
     * Bounds a description to 80 UTF-16 units without splitting a surrogate pair.
     *
     * @return the complete description, or a cut prefix followed by three dots
     */
    @NotNull
    private String boundedDescription() {
        if (this.description.length() <= 80) {
            return this.description;
        }
        final int end = Character.isHighSurrogate(this.description.charAt(79)) ? 79 : 80;
        return this.description.substring(0, end) + "...";
    }

    /**
     * Returns a recorded runtime exception or throws a recorded error by identity.
     *
     * @return the recorded runtime exception
     * @throws Error if the recorded throwable is an error
     * @throws IllegalStateException if no valid failure was recorded
     */
    @NotNull
    private RuntimeException recordedFailure() {
        final Throwable recorded = this.failure;
        if (recorded instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        if (recorded instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException("failed thunk has no recorded throwable");
    }
}

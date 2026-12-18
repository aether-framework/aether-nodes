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

package de.splatgames.aether.nodes.runtime.debug;

import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestCallSite;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Observes guest statements, calls and aborts during one or more evaluations.
 *
 * <p>Hooks are intended for tracers and future debug adapters. They observe execution but do not provide a pause,
 * breakpoint or variable-inspection protocol. Every method has a no-op default so implementations can select only the
 * events they need.
 *
 * <h2>Usage</h2>
 * An instance is installed on an {@link ExecutionContext} builder or on an evaluator builder. Statement events require
 * opting in through {@link #wantsStatements()}; call and abort events are independent of statement mode.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=recordHookEvents :
 * final List<String> events = new ArrayList<>();
 * final ExecutionHooks hooks = new ExecutionHooks() {
 *     @Override
 *     public boolean wantsStatements() {
 *         return true;
 *     }
 *
 *     @Override
 *     public void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
 *         events.add("statement " + location.start() + " at depth " + context.depth());
 *     }
 *
 *     @Override
 *     public void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
 *         events.add("enter " + site.calleeName());
 *     }
 *
 *     @Override
 *     public void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
 *         events.add("exit " + site.calleeName());
 *     }
 * };
 * final ExecutionContext context = ExecutionContext.builder().hooks(hooks).build();
 * context.statement(Span.of(0, 0, 8));
 * context.enterCall(new GuestCallSite("square", Span.of(0, 4, 8)));
 * try {
 *     context.statement(Span.of(0, 20, 30));
 * } finally {
 *     context.exitCall();
 * }
 * return String.join(", ", events);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Events</h2>
 * Callbacks run synchronously on the thread using the context, within the operation that raised the event. Cancellation
 * requests never invoke a callback directly. A statement event follows an accepted {@link ExecutionContext#statement}
 * charge. A call-enter event follows a successful shadow-stack push. The context attempts call-exit callbacks before
 * their pops and also, innermost first, for frames removed by {@link ExecutionContext#unwindTo(int)}. An abort event
 * follows the first sticky poison of a context and is raised at most once.
 *
 * <h2>Statement mode</h2>
 * {@link #wantsStatements()} is queried when a context is built and at every fuel-window slow path. Returning
 * {@code true} makes the context grant a zero-size window, so every later positive charge checks limits, cancellation
 * and the deadline. A change from {@code false} to {@code true} takes effect at the next slow path, after at most the
 * configured check window of further charges, or immediately after {@link ExecutionContext#checkpoint()}. A change
 * back to {@code false} takes effect at the next positive charge. Plain step and checkpoint operations never raise
 * statement events. Statement mode changes no deterministic counter or abort location, but linked-budget exhaustion
 * becomes exact rather than fuel-window granular and cancellation or deadline expiry is observed by the next positive
 * charge.
 *
 * <h2>Failures</h2>
 * Implementations must not throw. If {@link #wantsStatements()} fails while a context is built, construction propagates
 * the same throwable and produces no context. If it fails at a slow path, the triggering charge remains accepted and
 * the closed fuel window makes the next positive charge query statement mode again.
 *
 * <p>If an event callback throws any {@link Throwable}, the same throwable propagates after the context reaches a
 * consistent state. A failed enter callback rolls back its stack push and prior location. A failed exit callback still
 * pops the affected frame; a failed unwind callback removes all remaining frames down to the requested mark without
 * raising more events. Failed event callbacks are never retried. In particular, native-stack exhaustion can prevent an
 * {@link ExecutionContext#exitCall()} operation or its callback from starting or completing while Java {@code finally}
 * blocks unwind. A callback failure reached by the exit operation still pops that operation's frame, but an invocation
 * that the virtual machine cannot enter performs no cleanup. When a later outer {@code finally} block enters
 * {@code exitCall()}, its callback reports and pops the then-innermost retained frame, so the reported site can belong
 * to a deeper call than the Java frame whose cleanup invoked it. No compensating event is emitted, so enter and exit
 * event counts need not balance and the poisoned context may retain unpopped shadow frames after native-stack
 * exhaustion. If no call operation is invoked on the same context while an event callback is active, then at the abort
 * boundary completed exit callbacks plus {@link ExecutionContext#depth()} never exceeds successful enter callbacks.
 * Re-entrant call operations are deliberately silent, so their frames have no corresponding enter event; a later outer
 * cleanup can report and pop one of those frames. Consequently, the count bound does not apply to an evaluation whose
 * callback performs re-entrant call operations. A failed statement callback leaves its step charged. A failed abort
 * callback leaves the original abort sticky, and later work rethrows that abort.
 *
 * <p>An evaluator converts an ordinary hook failure to
 * {@link de.splatgames.aether.nodes.runtime.EvaluationResult.Failed} unless a sticky abort or requested stop takes
 * precedence, in which case it returns {@link de.splatgames.aether.nodes.runtime.EvaluationResult.Aborted}. A
 * non-stack {@link VirtualMachineError} propagates from the evaluator; a {@link StackOverflowError} raised by an event
 * callback is converted to the context's native-stack abort unless an earlier sticky abort already won.
 *
 * <h2>Re-entrancy</h2>
 * While a callback runs, operations on the same context execute normally but raise no nested hook events. A slow path
 * may still query {@link #wantsStatements()}, because it is a mode query rather than an event. If work performed by a
 * callback aborts, no nested abort callback runs; the abort instead escapes the callback's own context operation.
 *
 * <h2>Pausing</h2>
 * A callback may block while an external debugger is paused, but the context deadline keeps running. Pool-mode
 * evaluation interrupts the worker when a deadline, linked cancellation or evaluator closure requests a stop. A
 * blocking callback must return promptly and preserve the interrupt status after catching {@link InterruptedException};
 * the next positive charge or explicit checkpoint then observes the stop. Ignoring interruption beyond the evaluator's
 * grace produces an unresponsive result.
 *
 * <h2>Thread safety</h2>
 * A context invokes its hooks only on the thread currently using that context and never concurrently for one context.
 * An instance installed on an evaluator is shared by all its runs, so callbacks for different contexts may occur
 * concurrently and the implementation must be thread-safe. Mutable statement-mode state changed by another thread must
 * be safely published, for example through a {@code volatile} field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext.Builder#hooks(ExecutionHooks)
 * @see de.splatgames.aether.nodes.runtime.Evaluator.Builder#hooks(ExecutionHooks)
 */
@ApiStatus.Experimental
@ApiStatus.OverrideOnly
public interface ExecutionHooks {

    /**
     * Reports whether statement mode is currently requested.
     *
     * <p>The framework queries the method at context construction and after every successful slow-path check. Returning
     * {@code true} closes the fuel window so every positive charge takes the slow path; it does not make plain step
     * operations raise {@link #onStatement(ExecutionContext, Span)}. A zero-cost {@link ExecutionContext#step(long)}
     * remains a no-op; {@link ExecutionContext#checkpoint()} performs an explicit query and poll.
     *
     * @return {@code true} to request statement mode, otherwise {@code false}
     */
    default boolean wantsStatements() {
        return false;
    }

    /**
     * Observes an accepted statement charge while statement mode is active.
     *
     * <p>The callback runs only from {@link ExecutionContext#statement(Span)}, after all checks accept its step. The
     * supplied location is the statement argument and the context's current location; its accepted-step count already
     * includes that charge. A rejected statement raises an abort event instead. Plain steps and checkpoints never
     * invoke the callback.
     *
     * @param context context whose statement was accepted
     * @param location non-null statement location supplied to the context
     */
    default void onStatement(@NotNull final ExecutionContext context, @NotNull final Span location) {
    }

    /**
     * Observes a call after its frame is pushed successfully.
     *
     * <p>The context depth includes the new frame, its current location is {@code null}, and a captured trace has the
     * callee as frame zero. A call rejected by the depth limit raises an abort event without invoking the callback. If
     * an implementation throws, the push and previous location are rolled back before the same throwable escapes.
     *
     * @param context context containing the newly entered frame
     * @param site innermost entered call site
     */
    default void onCallEnter(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
    }

    /**
     * Observes a call immediately before its frame is popped.
     *
     * <p>The context depth still includes the exiting frame. Normal exits and explicit unwinds invoke the callback;
     * unwinds report removed frames innermost first. Cleanup after an abort also attempts exit events. If an
     * implementation throws during a normal exit, the frame is still popped and the callback is not retried. During an
     * unwind, every remaining frame down to the mark is removed without further callbacks before the same throwable
     * escapes. Native-stack exhaustion may prevent the exit operation or its callback from starting during Java stack
     * unwinding. A callback failure after the operation starts still pops its frame, but an operation that the virtual
     * machine cannot enter leaves its frame retained. A later outer cleanup that enters the operation then reports the
     * retained innermost frame and pops it, so its site can be shifted relative to the Java cleanup frame; no
     * compensating event is
     * emitted.
     *
     * @param context context whose innermost frame is about to leave
     * @param site innermost exiting call site
     */
    default void onCallExit(@NotNull final ExecutionContext context, @NotNull final GuestCallSite site) {
    }

    /**
     * Observes the first abort after it permanently poisons a context.
     *
     * <p>The context already exposes the supplied abort through {@link ExecutionContext#abort()}, and its work fast
     * paths are closed. Later rethrows of the sticky abort do not invoke the callback again. If an implementation
     * throws, the same throwable escapes that operation while the supplied abort remains sticky for later work.
     *
     * @param context newly poisoned context
     * @param abort first and permanently retained abort
     */
    default void onAbort(@NotNull final ExecutionContext context, @NotNull final EvaluationAbort abort) {
    }
}

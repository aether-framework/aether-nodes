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

package de.splatgames.aether.nodes.process.isolation.task;

import de.splatgames.aether.nodes.json.codec.JsonCodec;
import de.splatgames.aether.nodes.process.isolation.limit.BudgetKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Evaluates untrusted input as trusted code inside one worker JVM.
 *
 * <h2>Example task</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=isolatedTask :
 * public static final class WordCount implements IsolatedTask<String, Integer> {
 *
 *     public WordCount() {
 *     }
 *
 *     @NotNull
 *     @Override
 *     public JsonCodec<String> inputCodec() {
 *         return JsonCodecs.STRING;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public JsonCodec<Integer> outputCodec() {
 *         return JsonCodecs.INT;
 *     }
 *
 *     @NotNull
 *     @Override
 *     public Integer run(@NotNull final String input, @NotNull final TaskContext context) {
 *         for (int index = 0; index < input.length(); index++) {
 *             context.budget().step();
 *         }
 *         return input.length();
 *     }
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Lifecycle</h2>
 * The worker creates one task instance during initialization and reuses it for every run until the worker exits. A task
 * keeps no guest-specific state between runs because a worker pool may serve unrelated inputs sequentially. The
 * standard reflective launcher requires a public, non-abstract class with a public no-argument constructor. A public
 * static nested class is valid even when its enclosing class is not public.
 *
 * <h2>Execution contract</h2>
 * Input decoding, {@link #run(Object, TaskContext)} and output encoding all execute on the worker's single large-stack
 * evaluation thread. Returning a value completes the run. A task reports guest diagnostics through
 * {@link TaskContext#diagnostics()} and returns {@link TaskContext#fail()}, or reports a cooperative limit through
 * {@link TaskContext#exceeded(BudgetKind)}. A core budget exception is converted to the corresponding budget status;
 * deadline exhaustion has its own status. Tasks poll {@link TaskContext#cancellation()} during proportional work.
 *
 * <p>Returning {@code null}, a codec failure, or any other thrown {@link Throwable} is a task implementation failure. A
 * cancellation exception is cancellation only when the supplied context token is actually cancelled; otherwise it is a
 * task implementation failure. Objects and resources created outside the supplied context remain the task's
 * responsibility.
 *
 * <h2>Thread safety</h2>
 * The task instance is confined to the evaluation thread by the standard worker. Implementations need not be
 * thread-safe unless they publish state independently.
 *
 * @param <I> decoded input type
 * @param <O> encoded output type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TaskContext
 * @see TaskRegistry
 */
@ApiStatus.OverrideOnly
public interface IsolatedTask<I, O> {

    /**
     * Supplies the immutable codec used to decode each run's input on the evaluation thread.
     *
     * @return the non-null input codec
     */
    @NotNull
    JsonCodec<I> inputCodec();

    /**
     * Supplies the immutable codec used to encode each completed run's output on the evaluation thread.
     *
     * @return the non-null output codec
     */
    @NotNull
    JsonCodec<O> outputCodec();

    /**
     * Evaluates one decoded input with per-run sources, diagnostics, limits and cancellation.
     *
     * @param input non-null value produced by {@link #inputCodec()}
     * @param context context valid for this invocation
     * @return the non-null completed value, or the never-returning result of a context outcome method
     * @throws Exception if task execution fails; the worker converts it to a task implementation error
     */
    @NotNull
    O run(@NotNull final I input, @NotNull final TaskContext context) throws Exception;
}

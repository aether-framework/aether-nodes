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

package de.splatgames.aether.nodes.runtime.code;

import de.splatgames.aether.nodes.runtime.EvaluationAbort;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Runs explicitly deferred recursive computations on a constant Java stack.
 *
 * <p>Each {@link Bounce.More} processed charges exactly one context step before its callback runs. An initial
 * {@link Bounce.Done} charges no steps. A callback that returns {@code null} violates the code contract and causes a
 * {@link NullPointerException}. Context aborts and language exceptions propagate unchanged.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=trampolineSumDown :
 * final ExecutionContext context = ExecutionContext.builder()
 *         .limits(ExecutionLimits.UNLIMITED)
 *         .build();
 * final long[] state = {1_000L, 0L};
 * final AtomicReference<BounceStep<Long>> step = new AtomicReference<>();
 * step.set(ignored -> {
 *     state[1] += state[0]--;
 *     return state[0] == 0L ? Bounce.done(state[1]) : Bounce.more(step.get());
 * });
 * final Long result = Trampoline.run(Bounce.more(step.get()), context);
 * return result + " after " + context.stepsUsed() + " steps";
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * The runner holds no state and is thread-safe. A bounce chain and its context remain confined according to their own
 * contracts. Running time is linear in the number of deferred bounces and Java stack use is constant.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Bounce
 * @see ExecutionContext#step()
 */
public final class Trampoline {

    /**
     * Prevents construction of the stateless runner.
     */
    private Trampoline() {
    }

    /**
     * Runs deferred steps until a completed value is reached.
     *
     * @param <T> the completed value type
     * @param start the first deferred or completed bounce
     * @param context the evaluation context charged once per deferred bounce
     * @return the completed value, including {@code null}
     * @throws NullPointerException if {@code start}, {@code context}, or a bounce-step result is {@code null}
     * @throws EvaluationAbort if a step charge or bounce callback aborts evaluation
     * @throws RuntimeException if a bounce callback fails
     */
    @Nullable
    public static <T> T run(@NotNull final Bounce<T> start, @NotNull final ExecutionContext context) {
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(context, "context");
        Bounce<T> current = start;
        while (current instanceof Bounce.More<T> more) {
            context.step();
            current = Objects.requireNonNull(more.next().next(context), "bounce step returned null");
        }
        return ((Bounce.Done<T>) current).value();
    }
}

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

package de.splatgames.aether.nodes.runtime;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Computes one guest-language value under a fresh cooperative execution context.
 *
 * <p>The evaluator creates the context on the evaluating thread and confines it to that thread while the callback runs,
 * except for the context's documented cancellation operations. The callback must not retain or use the context after
 * returning. It may return {@code null}.
 *
 * <h2>Outcomes</h2>
 * An {@link EvaluationAbort} becomes an {@link EvaluationResult.Aborted}. Any other throwable becomes
 * {@link EvaluationResult.Failed}, except that a throwable caused by an evaluator stop is converted to that stop's
 * abort. A value returned after guest code intercepted an abort is discarded and reported as an intercepted abort. A
 * {@link StackOverflowError} becomes a native-stack call-depth abort; every other {@link VirtualMachineError}
 * propagates
 * from {@link Evaluator#run(Evaluation)} unchanged.
 *
 * <h2>Thread safety</h2>
 * The evaluator may invoke one callback instance concurrently from independent runs. Implementations define their own
 * state-safety policy; each supplied context remains confined to its evaluating thread.
 *
 * @param <R> result value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Evaluator
 * @see EvaluationResult
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface Evaluation<R> {

    /**
     * Computes the guest result using the supplied fresh context.
     *
     * @param context the context owned by the current evaluation for the duration of this call
     * @return the computed value, including {@code null}
     * @throws Exception if evaluation fails with a checked host exception
     */
    @Nullable
    R evaluate(@NotNull final ExecutionContext context) throws Exception;
}

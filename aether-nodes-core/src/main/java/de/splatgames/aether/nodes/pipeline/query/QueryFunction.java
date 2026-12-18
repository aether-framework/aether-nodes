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

package de.splatgames.aether.nodes.pipeline.query;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Computes one immutable query value from an explicit dependency context and key.
 *
 * <h2>Contract</h2>
 * Implementations obey all of the following rules:
 * <ol>
 *     <li>The result is deterministic in the key and values read through {@code context}.</li>
 *     <li>Outside state is read only through an {@link InputDef}; providers otherwise have no ambient state.</li>
 *     <li>Side effects are limited to the return value, {@link QueryContext#accumulate(Accumulator, Object)} and
 *         {@link QueryContext#diagnostics()}.</li>
 *     <li>{@link QueryException}, control exceptions and broad runtime failures from context reads are never caught.
 *         A swallowed provider-failure or depth signal is detected and rethrown while the returned value is
 *         discarded. A provider outside a cycle may recover from a cycle signal only after every cycle participant
 *         has reverted its slot. Fixpoint recovery may re-invoke a provider for the same key, discarding every
 *         intermediate result until the connected loop converges.</li>
 *     <li>A loop proportional to input size calls {@link QueryContext#checkCancelled()} at least every 4,096
 *         iterations.</li>
 * </ol>
 * The returned value is non-null, immutable and structurally comparable. Values carrying source spans, diagnostics or
 * mutable thunks use a definition declared with {@link QueryDef.Builder#noBackdate()}. Returning {@code null} is a
 * provider contract violation converted to {@link QueryFailedException}. Recursive context reads use the Java stack
 * and are bounded by the evaluator's maximum depth.
 *
 * <h2>Thread safety</h2>
 * Each provider invocation and its context are confined to one active task, but an evaluator may invoke the same
 * provider concurrently for distinct keys. Cross-task cycle resolution may retry an invocation, and fixpoint recovery
 * may repeatedly invoke the same key before publishing its converged result. Implementations must therefore keep no
 * invocation state in shared mutable fields and must safely access every captured object.
 *
 * @param <K> the structural key type
 * @param <V> the immutable result type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QueryDef
 * @see QueryContext
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface QueryFunction<K, V> {

    /**
     * Computes a non-null result while recording every dependency through the supplied context.
     *
     * @param context the active execution context
     * @param key the non-null structural key
     * @return the immutable non-null query value
     * @throws QueryException if a dependency cycle, depth limit or provider failure aborts the computation
     * @throws NullPointerException if the implementation returns {@code null}, wrapped in a query failure by the engine
     */
    @NotNull
    V compute(@NotNull final QueryContext context, @NotNull final K key);
}

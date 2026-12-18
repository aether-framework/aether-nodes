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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies one deferred transition to the trampoline runner.
 *
 * <p>Languages implement this callback and pass it to {@link Bounce#more(BounceStep)}. Only {@link Trampoline} invokes
 * it. The context is non-null, and a result must never be {@code null}.
 *
 * @param <T> the completed trampoline value type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Trampoline
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface BounceStep<T> {

    /**
     * Computes the next deferred or completed bounce.
     *
     * @param context the current evaluation context
     * @return the non-null next bounce
     * @throws EvaluationAbort if a charged context operation aborts evaluation
     * @throws RuntimeException if language-defined execution fails
     */
    @NotNull
    Bounce<T> next(@NotNull final ExecutionContext context);
}

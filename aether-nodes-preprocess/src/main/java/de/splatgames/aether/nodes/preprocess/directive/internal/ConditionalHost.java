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

package de.splatgames.aether.nodes.preprocess.directive.internal;

import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Adapts engine-specific condition evaluation and trailing-argument reporting to the generic conditional stack.
 *
 * <p>The stack calls evaluation methods only when a non-empty condition can affect branch selection. Defined-form
 * evaluation returns {@link Condition.True} for a defined name and {@link Condition.False} for an undefined name; it
 * returns {@link Condition.Invalid} after reporting an invalid argument. {@link #extraArgument} is called only for a
 * structurally valid active-parent {@code else} or {@code endif} with a non-empty argument.
 *
 * <p>Exceptions propagate from the stack. Its state is then unspecified, and the engine abandons the preprocessing
 * session. Implementations are session-confined and need not be thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConditionalStack
 */
@ApiStatus.Internal
public interface ConditionalHost {

    /**
     * Evaluates an expression-style condition whose result matters.
     *
     * @param line an {@code if} or {@code elif} line with a non-empty argument
     * @return a non-null condition result
     */
    @NotNull
    Condition evaluate(@NotNull final DirectiveLine line);

    /**
     * Tests the name supplied to a defined-family condition whose result matters.
     *
     * @param line an enabled defined-family line with a non-empty argument
     * @return true for a defined name, false for an undefined name, or invalid after a reported error
     */
    @NotNull
    Condition isDefined(@NotNull final DirectiveLine line);

    /**
     * Reports or otherwise handles extra text after a structurally valid {@code else} or {@code endif}.
     *
     * @param line the line carrying a non-empty argument
     */
    void extraArgument(@NotNull final DirectiveLine line);
}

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

package de.splatgames.aether.nodes.preprocess.directive;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Exposes the conditional nesting and activity visible at a directive callback.
 *
 * <p>Depth counts all open groups, including groups in enclosing include levels and nesting beyond the configured
 * limit. The innermost opener is the innermost allocated group's keyword span, or the first opener beyond the limit
 * while nesting overflows. While a {@link Directive#handle} callback runs, the reported region is always active because
 * handlers are never executed in skipped text. During condition
 * evaluation, the state includes the branch's group for subsequent branches but not a new opener that has not yet been
 * pushed.
 *
 * <h2>Thread safety</h2>
 * The state is a live, session-confined view. It is valid only during the engine callback that supplies its owning
 * context and must not be accessed concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DirectiveContext#conditionals()
 */
@ApiStatus.NonExtendable
public interface ConditionalState {

    /**
     * Returns the number of open conditional groups across entered source units.
     *
     * @return the non-negative conditional nesting depth
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int depth();

    /**
     * Reports whether ordinary text at the current position is active.
     *
     * @return {@code true} when the current region is processed normally, otherwise {@code false}
     */
    @Contract(pure = true)
    boolean isActive();

    /**
     * Returns the keyword span of the innermost tracked conditional opener.
     *
     * @return the innermost allocated opener, the first opener beyond the limit while nesting overflows, or
     *         {@code null} when no group is open
     */
    @Nullable
    @Contract(pure = true)
    Span innermostOpener();
}

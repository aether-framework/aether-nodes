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
import de.splatgames.aether.nodes.runtime.frame.Frame;
import org.jetbrains.annotations.NotNull;

/**
 * Executes a compiled guest statement and reports its structured completion.
 *
 * <p>Implementations are both supplied by languages and returned by {@link Codes}. Callers invoke the method directly;
 * the interface is not callback-only. The frame and context must be non-null, but implementations may omit null checks
 * on this compiled-code hot path. A result must never be {@code null}. New operations are added only as default methods
 * so language implementations remain source and binary compatible.
 *
 * <p>An implementation states its own sharing guarantees. Products returned by {@link Codes} are immutable and may be
 * shared when their child code is safe to share; each frame and context remains confined to its evaluation thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Completion
 * @see Codes
 */
@FunctionalInterface
public interface StatementCode {

    /**
     * Executes the statement against one activation frame and execution context.
     *
     * @param frame the current activation frame
     * @param context the current evaluation context
     * @return the non-null completion to propagate or consume
     * @throws EvaluationAbort if a charged context operation aborts evaluation
     * @throws RuntimeException if language-defined execution fails
     */
    @NotNull
    Completion execute(@NotNull final Frame frame, @NotNull final ExecutionContext context);
}

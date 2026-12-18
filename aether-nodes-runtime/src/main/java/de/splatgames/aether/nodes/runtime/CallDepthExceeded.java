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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.io.Serial;

/**
 * Reports that guest calls reached their configured depth or exhausted the evaluating thread's native stack.
 *
 * <p>A shadow-stack failure rejects the next call and records the active depth, which equals the configured limit. A
 * native-stack failure records the active guest depth observed at the evaluation boundary. Instances are immutable,
 * stackless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExecutionContext#enterCall(GuestCallSite)
 */
public final class CallDepthExceeded extends EvaluationAbort {

    /**
     * Preserves the serialized scalar form across releases.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Configured guest call-depth maximum.
     */
    private final int limit;

    /**
     * Active guest call count when the failure occurred.
     */
    private final int depth;

    /**
     * Whether the Java native stack, rather than the shadow limit, was exhausted.
     */
    private final boolean nativeStack;

    /**
     * Creates a call-depth abort.
     *
     * @param limit the configured active-call maximum
     * @param depth the active guest call count at failure
     * @param nativeStack whether the evaluating thread's native stack was exhausted
     * @param trace the guest stack at failure
     * @throws NullPointerException if {@code trace} is {@code null}
     */
    CallDepthExceeded(final int limit,
            final int depth,
            final boolean nativeStack,
            @NotNull final GuestStackTrace trace) {
        super(trace);
        this.limit = limit;
        this.depth = depth;
        this.nativeStack = nativeStack;
    }

    /**
     * Returns the configured active-call maximum.
     *
     * @return the call-depth limit
     */
    @Contract(pure = true)
    public @Range(from = 1, to = ExecutionLimits.MAX_CALL_DEPTH) int limit() {
        return this.limit;
    }

    /**
     * Returns the active guest call count at failure.
     *
     * @return the non-negative observed depth
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int depth() {
        return this.depth;
    }

    /**
     * Reports whether the evaluating thread's native stack was exhausted.
     *
     * @return {@code true} for a native-stack failure, {@code false} for the configured shadow-stack limit
     */
    @Contract(pure = true)
    public boolean nativeStack() {
        return this.nativeStack;
    }

    /**
     * Returns the call-depth classification.
     *
     * @return {@link AbortKind#CALL_DEPTH}
     */
    @NotNull
    @Override
    public AbortKind kind() {
        return AbortKind.CALL_DEPTH;
    }

    /**
     * Selects the shadow-stack or native-stack diagnostic declaration.
     *
     * @return {@code AN0651} for the configured depth or {@code AN0652} for native-stack exhaustion
     */
    @NotNull
    @Override
    RuntimeCodes code() {
        return this.nativeStack ? RuntimeCodes.NATIVE_STACK_EXHAUSTED : RuntimeCodes.CALL_DEPTH_EXCEEDED;
    }

    /**
     * Binds the depth field required by the selected diagnostic declaration.
     *
     * @return a fresh one-element argument array
     */
    @NotNull
    @Override
    Arg[] arguments() {
        return this.nativeStack
                ? new Arg[]{Arg.number("depth", this.depth)}
                : new Arg[]{Arg.number("limit", this.limit)};
    }

    /**
     * Adds recovery guidance for native-stack exhaustion.
     *
     * @param builder the diagnostic builder
     */
    @Override
    @SuppressWarnings("CheckReturnValue")
    void addDetails(@NotNull final Diagnostic.Builder builder) {
        if (this.nativeStack) {
            builder.help("lower the call depth limit or raise the evaluation stack size");
        }
    }
}

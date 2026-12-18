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

package de.splatgames.aether.nodes.control;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;

/**
 * Aborts cooperative work after a cancellation request becomes visible.
 *
 * <p>Cancellation never produces a diagnostic. Framework operations propagate the exception unchanged until an API
 * boundary represents the cancelled operation in its result. Callers catch {@code CancelledException}, rather than only
 * the shared instance's exact class, to include reason-carrying subclasses supplied by other Nodes modules.
 *
 * <p>{@link #shared()} avoids allocation and stack walking on polling hot paths. Its stack trace is empty, its cause is
 * {@code null}, and suppression is disabled. Modules that need a distinct cancellation reason may subclass via the
 * protected constructor; ordinary users normally do not need a custom subtype.
 *
 * <h2>Thread safety</h2>
 * Instances are effectively immutable. The shared stackless instance is safe to throw concurrently from any number of
 * threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cancellation#checkCancelled()
 */
public non-sealed class CancelledException extends ControlException {

    /**
     * Serialization version for the cancellation exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Reusable cancellation signal whose throwable state cannot be mutated.
     */
    // The stackless instance has no cause or suppressed list, so sharing it cannot leak mutable throwable state.
    @SuppressWarnings("StaticAssignmentOfThrowable")
    private static final CancelledException SHARED = new CancelledException("operation cancelled", false);

    /**
     * Creates a cancellation abort for a reason-carrying subclass.
     *
     * <p>Suppression and the cause are disabled regardless of the stack-trace choice.
     *
     * @param message the cancellation reason
     * @param writableStackTrace whether construction and {@link #fillInStackTrace()} record stack frames
     * @throws NullPointerException if {@code message} is {@code null}
     */
    protected CancelledException(@NotNull final String message, final boolean writableStackTrace) {
        super(message, writableStackTrace);
    }

    /**
     * Returns the preallocated stackless cancellation signal.
     *
     * <p>The returned instance always has message {@code "operation cancelled"}. Its stack trace and suppressed list
     * are empty, and its cause is {@code null}. Every invocation returns the same instance.
     *
     * @return the shared cancellation exception
     */
    @NotNull
    @Contract(pure = true)
    public static CancelledException shared() {
        return SHARED;
    }
}

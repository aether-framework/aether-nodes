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

import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Aborts cooperative work because it was cancelled or exceeded a resource budget.
 *
 * <p>Control exceptions are unchecked signals rather than diagnostics. Framework boundaries catch them and turn them
 * into the boundary's result form. Code between those boundaries must not wrap them or swallow them in a generic catch
 * block; a catch-all handler catches {@code ControlException} first and rethrows it unchanged.
 *
 * <p>The permitted set is permanently closed to {@link CancelledException} and {@link BudgetExceededException}, so an
 * exhaustive pattern switch over those cases is supported. Instances have no cause or suppressed-exception list. They
 * are stackless unless a cancellation subclass explicitly requests a writable stack trace.
 *
 * <h2>Thread safety</h2>
 * Instances are effectively immutable and may be shared across threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Cancellation#checkCancelled()
 * @see Budget#check()
 */
public abstract sealed class ControlException extends RuntimeException
        permits CancelledException, BudgetExceededException {

    /**
     * Serialization version for the frozen exception representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a control-flow abort with suppression disabled and no cause.
     *
     * @param message the actionable description of the abort
     * @param writableStackTrace whether construction and {@link #fillInStackTrace()} record stack frames
     * @throws NullPointerException if {@code message} is {@code null}
     */
    protected ControlException(@NotNull final String message, final boolean writableStackTrace) {
        Objects.requireNonNull(message, "message");
        super(message, null, false, writableStackTrace);
    }
}

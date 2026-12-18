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

package de.splatgames.aether.nodes.jvm.internal;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.jvm.JvmEmitFailure;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Stops a class body after a line mapper has produced a diagnosed emission failure.
 *
 * <p>The exception is stackless because it is a private control transfer between a mapper and the emitter. The first
 * instance is retained by its session and rethrown after every later mark so a body cannot continue producing a
 * partially mapped class by swallowing it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LineAbort extends RuntimeException {

    /**
     * Serialization identifier for the stackless control exception.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Stable result classification returned by the emitter.
     */
    @NotNull
    private final JvmEmitFailure failure;

    /**
     * Complete diagnostic carrying the mark's source location.
     */
    @NotNull
    private final Diagnostic diagnostic;

    /**
     * Creates a stackless abort from one diagnosed line-mapping failure.
     *
     * @param failure the result classification
     * @param diagnostic the complete failure diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    public LineAbort(@NotNull final JvmEmitFailure failure, @NotNull final Diagnostic diagnostic) {
        super(message(diagnostic), null, false, false);
        this.failure = Objects.requireNonNull(failure, "failure");
        this.diagnostic = Objects.requireNonNull(diagnostic, "diagnostic");
    }

    /**
     * Returns the emission failure represented by the abort.
     *
     * @return the stable line-mapping classification
     */
    @NotNull
    public JvmEmitFailure failure() {
        return this.failure;
    }

    /**
     * Returns the complete line-mapping diagnostic.
     *
     * @return the diagnostic retained by identity
     */
    @NotNull
    public Diagnostic diagnostic() {
        return this.diagnostic;
    }

    /**
     * Extracts the plain diagnostic text before the superclass constructor runs.
     *
     * @param diagnostic the diagnostic supplying the exception message
     * @return the deterministic plain message
     * @throws NullPointerException if {@code diagnostic} is {@code null}
     */
    @NotNull
    private static String message(@NotNull final Diagnostic diagnostic) {
        return Objects.requireNonNull(diagnostic, "diagnostic").message().toPlainString();
    }
}

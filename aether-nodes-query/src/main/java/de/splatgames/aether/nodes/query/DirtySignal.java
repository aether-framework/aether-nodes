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

package de.splatgames.aether.nodes.query;

import org.jetbrains.annotations.NotNull;

import java.io.Serial;
import java.util.Objects;

/**
 * Requests re-execution of the lowest verification entry participating in a recoverable cycle.
 *
 * <p>A verification frame has no provider value to hand to fallback recovery and cannot consume a provisional fixpoint
 * value. The stackless signal therefore unwinds to its exact target before cycle strategy dispatch is retried with an
 * execution frame. Suppression is disabled because fan-out may retain the signal at more than one level.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DirtySignal extends RuntimeException {

    /**
     * Serialization identity for the internal signal representation.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Lowest verification entry that must become an execution.
     */
    @NotNull
    final transient VerifyEntry target;

    /**
     * Creates one fresh restart signal for an exact verification entry.
     *
     * @param target the entry that must re-execute
     * @throws NullPointerException if {@code target} is {@code null}
     */
    DirtySignal(@NotNull final VerifyEntry target) {
        super("a verification entry must re-execute before its cycle can be recovered", null, false, false);
        this.target = Objects.requireNonNull(target, "target");
    }
}

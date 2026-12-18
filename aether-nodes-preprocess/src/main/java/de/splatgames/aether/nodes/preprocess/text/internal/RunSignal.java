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

package de.splatgames.aether.nodes.preprocess.text.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Unwinds a text session after a sticky stop or one invocation's recoverable overflow.
 *
 * <p>Each session owns and compares its signal instances by identity, so a user exception of the same type cannot be
 * mistaken for engine control flow. Stack traces and suppression are disabled because the signals are hot-path
 * sentinels.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RunSignal extends RuntimeException {

    /**
     * Serialization version for the stackless runtime exception.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Creates a stackless session-private signal.
     *
     * @param message the stable internal signal name
     * @throws NullPointerException if {@code message} is {@code null}
     */
    public RunSignal(@NotNull final String message) {
        super(java.util.Objects.requireNonNull(message, "message"), null, false, false);
    }
}

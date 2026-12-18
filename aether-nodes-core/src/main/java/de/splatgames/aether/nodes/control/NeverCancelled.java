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

/**
 * Gives the no-cancellation token deterministic behavior without a run-dependent lambda class name.
 *
 * <p>Only the {@link Cancellation#NONE} initializer may reference or instantiate the implementation. Initializing the
 * implementation first from another location could contend with initialization of the implemented interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NeverCancelled implements Cancellation {

    /**
     * Creates the sole no-cancellation implementation for the interface initializer.
     */
    NeverCancelled() {
    }

    /**
     * Reports that cancellation is never requested.
     *
     * @return always {@code false}
     */
    @Override
    @Contract(pure = true)
    public boolean isCancelled() {
        return false;
    }

    /**
     * Returns normally because cancellation is impossible.
     */
    @Override
    public void checkCancelled() {
    }

    /**
     * Returns the stable public name of the no-cancellation token.
     *
     * @return {@code "Cancellation.NONE"}
     */
    @NotNull
    @Override
    public String toString() {
        return "Cancellation.NONE";
    }
}

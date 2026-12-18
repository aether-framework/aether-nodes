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

import java.util.StringJoiner;

/**
 * Polls a normalized flat array so nested cancellation combinations never recurse.
 *
 * <p>Construction is restricted to {@link Cancellation} normalization, which supplies a fresh array containing at
 * least two non-null, distinct components other than {@link Cancellation#NONE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AnyCancellation implements Cancellation {

    /**
     * Strong references to the normalized components in polling order.
     */
    @NotNull
    private final Cancellation[] components;

    /**
     * Creates a flat combination from a fresh, already validated array.
     *
     * @param components the normalized components, with length at least two
     */
    AnyCancellation(@NotNull final Cancellation[] components) {
        this.components = components;
    }

    /**
     * Exposes the private normalized array for read-only normalization by {@link Cancellation}.
     *
     * @return the internal component array; callers must not mutate it
     */
    @NotNull
    Cancellation[] components() {
        return this.components;
    }

    /**
     * Polls components in order and stops at the first visible request.
     *
     * @return {@code true} if any component is currently cancelled
     */
    @Override
    @Contract(pure = true)
    public boolean isCancelled() {
        for (final Cancellation component : this.components) {
            if (component.isCancelled()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Delegates in order so a component's reason-carrying exception propagates unchanged.
     *
     * @throws CancelledException if the first cancelled component aborts the check
     */
    @Override
    public void checkCancelled() {
        for (final Cancellation component : this.components) {
            component.checkCancelled();
        }
    }

    /**
     * Renders the flat polling order without recursively rendering combinations.
     *
     * @return a value such as {@code "Cancellation.anyOf[user, shutdown]"}
     */
    @NotNull
    @Override
    public String toString() {
        final StringJoiner joiner = new StringJoiner(", ", "Cancellation.anyOf[", "]");
        for (final Cancellation component : this.components) {
            joiner.add(component.toString());
        }
        return joiner.toString();
    }
}

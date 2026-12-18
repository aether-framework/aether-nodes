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

package de.splatgames.aether.nodes.runtime.capability;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.time.Instant;
import java.util.Objects;

/**
 * Supplies the only guest-visible source of wall-clock time granted by the host.
 *
 * <p>An evaluation has no clock unless its {@link CapabilitySet} grants one. Deterministic evaluations grant
 * {@link #fixed(Instant)} or a language-specific clock; they never grant {@link #system()}, whose result follows the
 * host's UTC wall clock. Implementations must return a non-null instant.
 *
 * <h2>Thread safety</h2>
 * The standard system and fixed clocks are immutable and thread-safe. A user implementation defines its own
 * thread-safety contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CapabilitySet
 */
@FunctionalInterface
public interface GuestClock extends Capability {

    /**
     * Reads the current guest-visible instant.
     *
     * @return the non-null instant exposed to the guest
     */
    @NotNull
    Instant now();

    /**
     * Returns the shared clock backed by the host's UTC wall clock.
     *
     * @return the shared non-deterministic system clock
     */
    @NotNull
    @Contract(pure = true)
    static GuestClock system() {
        return StandardCapabilities.SystemClock.INSTANCE;
    }

    /**
     * Creates a clock that always returns one instant.
     *
     * @param instant the instant exposed on every read
     * @return a new fixed clock
     * @throws NullPointerException if {@code instant} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static GuestClock fixed(@NotNull final Instant instant) {
        return new StandardCapabilities.FixedClock(Objects.requireNonNull(instant, "instant"));
    }
}

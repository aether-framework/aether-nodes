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
import org.jetbrains.annotations.Range;

/**
 * Supplies the only guest-visible stream of pseudo-random bits granted by the host.
 *
 * <p>The abstract operation produces uniformly distributed 64-bit values. The bounded-integer and floating-point
 * operations have fixed default algorithms so a user generator's derived stream is reproducible wherever its
 * {@link #nextLong()} stream is reproducible.
 *
 * <h2>Seeded stream</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=seededGuestRandom :
 * final GuestRandom longs = GuestRandom.seeded(42L);
 * final GuestRandom derived = GuestRandom.seeded(42L);
 * return longs.nextLong() + " " + derived.nextInt(10) + " " + derived.nextDouble();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * A generator returned by {@link #seeded(long)} is mutable and confined to one thread at a time. A user implementation
 * defines its own thread-safety contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CapabilitySet
 */
@FunctionalInterface
public interface GuestRandom extends Capability {

    /**
     * Draws the next uniformly distributed 64-bit value.
     *
     * @return the next value in the generator's stream
     */
    long nextLong();

    /**
     * Draws a uniformly distributed integer from zero inclusive to a positive bound exclusive.
     *
     * <p>The method applies Lemire's multiply-and-reject mapping to the high 32 bits of successive
     * {@link #nextLong()} results. It consumes one result per attempt and has no fixed attempt cap. For a uniform
     * source, the expected attempt count is below two. A degenerate implementation whose high 32 bits remain in the
     * rejection
     * interval can therefore fail to terminate.
     *
     * @param bound the exclusive positive upper bound
     * @return a value in {@code [0, bound)}
     * @throws IllegalArgumentException if {@code bound} is not positive
     */
    default int nextInt(@Range(from = 1, to = Integer.MAX_VALUE) final int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive: " + bound);
        }
        while (true) {
            final long bits = this.nextLong() >>> 32;
            final long product = bits * bound;
            final long low = product & 0xFFFF_FFFFL;
            if (low < bound) {
                final long threshold = (0x1_0000_0000L - bound) % bound;
                if (low < threshold) {
                    continue;
                }
            }
            return (int) (product >>> 32);
        }
    }

    /**
     * Draws a uniformly distributed floating-point value using 53 random bits.
     *
     * <p>The method consumes exactly one {@link #nextLong()} result and maps its high 53 bits into {@code [0, 1)}.
     *
     * @return a value greater than or equal to zero and strictly less than one
     */
    default double nextDouble() {
        return (this.nextLong() >>> 11) * 0x1.0p-53;
    }

    /**
     * Creates a SplitMix64 generator whose initial state is the supplied seed.
     *
     * <p>Each draw first adds {@code 0x9E3779B97F4A7C15}, then applies xor-shifts 30, 27 and 31 with multiplication by
     * {@code 0xBF58476D1CE4E5B9} and {@code 0x94D049BB133111EB} between them. All operations use Java {@code long}
     * wraparound, fixing the sequence across JVMs and platforms.
     *
     * @param seed the initial 64-bit state
     * @return a new independent seeded generator
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static GuestRandom seeded(final long seed) {
        return new StandardCapabilities.SeededRandom(seed);
    }
}

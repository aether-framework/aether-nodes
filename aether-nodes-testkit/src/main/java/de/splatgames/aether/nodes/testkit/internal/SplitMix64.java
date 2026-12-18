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

package de.splatgames.aether.nodes.testkit.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Locale;

/**
 * Produces the fixed SplitMix64 sequence used by seeded testkit generators.
 *
 * <p>The bit sequence, bounded-draw algorithm and draw count are compatibility contracts. They do not follow the JDK's
 * random-generator implementations and must not be replaced by one. An instance is mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class SplitMix64 {

    /**
     * Golden-ratio increment used by the reference transition.
     */
    private static final long INCREMENT = 0x9e3779b97f4a7c15L;

    /**
     * First avalanche multiplier used by the reference mixer.
     */
    private static final long FIRST_MULTIPLIER = 0xbf58476d1ce4e5b9L;

    /**
     * Second avalanche multiplier used by the reference mixer.
     */
    private static final long SECOND_MULTIPLIER = 0x94d049bb133111ebL;

    /**
     * Current state before the next increment.
     */
    private long state;

    /**
     * Creates a generator positioned before the first draw.
     *
     * @param seed initial state
     */
    private SplitMix64(final long seed) {
        this.state = seed;
    }

    /**
     * Creates a generator whose first draw is determined by {@code seed}.
     *
     * @param seed initial state
     * @return a new mutable generator
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SplitMix64 of(final long seed) {
        return new SplitMix64(seed);
    }

    /**
     * Advances the state once and returns the mixed 64-bit value.
     *
     * @return the next value in the frozen sequence
     */
    public long nextLong() {
        this.state += INCREMENT;
        long mixed = this.state;
        mixed = (mixed ^ mixed >>> 30) * FIRST_MULTIPLIER;
        mixed = (mixed ^ mixed >>> 27) * SECOND_MULTIPLIER;
        return mixed ^ mixed >>> 31;
    }

    /**
     * Returns an unbiased value between zero inclusive and {@code bound} exclusive.
     *
     * <p>The method uses the unsigned high half of one 64-bit draw and Lemire rejection. Rejection consumes another
     * complete draw, so the exact sequence and number of draws remain reproducible.
     *
     * @param bound positive exclusive upper bound
     * @return a value in {@code [0, bound)}
     * @throws IllegalArgumentException if {@code bound} is not positive
     */
    public int nextInt(@Range(from = 1, to = Integer.MAX_VALUE) final int bound) {
        if (bound <= 0) {
            throw new IllegalArgumentException("bound must be positive: " + bound);
        }
        final long threshold = Integer.toUnsignedLong(-bound) % bound;
        while (true) {
            final long random = this.nextLong() >>> 32;
            final long product = random * bound;
            final long low = Integer.toUnsignedLong((int) product);
            if (low >= threshold) {
                return (int) (product >>> 32);
            }
        }
    }

    /**
     * Returns a fair coin derived from the sign bit of one complete draw.
     *
     * @return {@code true} when the next mixed value is negative
     */
    public boolean nextBoolean() {
        return this.nextLong() < 0L;
    }

    /**
     * Renders the current state needed to resume a failing seeded test.
     *
     * @return fixed-width hexadecimal state rendering
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "SplitMix64[state=0x" + String.format(Locale.ROOT, "%016x", this.state) + ']';
    }
}

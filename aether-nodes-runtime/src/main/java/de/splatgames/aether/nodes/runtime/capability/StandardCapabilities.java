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

import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Clock;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Houses the non-public implementations returned by the standard capability factories.
 *
 * <p>Keeping the implementations together avoids publishing implementation types while leaving each capability
 * interface focused on its contract and factories.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StandardCapabilities {

    /**
     * Prevents construction of the implementation holder.
     */
    private StandardCapabilities() {
        throw new AssertionError("no instances");
    }

    /**
     * Shared stateless UTC wall clock.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SystemClock implements GuestClock {

        /**
         * Shared system-clock capability.
         */
        @NotNull
        static final SystemClock INSTANCE = new SystemClock();

        /**
         * UTC clock used for each read.
         */
        @NotNull
        private static final Clock CLOCK = Clock.systemUTC();

        /**
         * Restricts construction to the singleton.
         */
        private SystemClock() {
        }

        /**
         * Reads the host's current UTC wall-clock instant.
         *
         * @return the current UTC instant
         */
        @NotNull
        @Override
        public Instant now() {
            return CLOCK.instant();
        }

        /**
         * Returns the factory expression without exposing clock state.
         *
         * @return the fixed system-clock description
         */
        @NotNull
        @Override
        public String toString() {
            return "GuestClock.system()";
        }
    }

    /**
     * Immutable clock that exposes one instant.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class FixedClock implements GuestClock {

        /**
         * Instant returned by every read.
         */
        @NotNull
        private final Instant instant;

        /**
         * Stores the fixed instant.
         *
         * @param instant the instant returned by every read
         * @throws NullPointerException if {@code instant} is {@code null}
         */
        FixedClock(@NotNull final Instant instant) {
            this.instant = Objects.requireNonNull(instant, "instant");
        }

        /**
         * Returns the instant stored at construction.
         *
         * @return the fixed instant
         */
        @NotNull
        @Override
        public Instant now() {
            return this.instant;
        }

        /**
         * Returns the factory expression and immutable instant.
         *
         * @return the bounded fixed-clock description
         */
        @NotNull
        @Override
        public String toString() {
            return "GuestClock.fixed(" + this.instant + ")";
        }
    }

    /**
     * Mutable SplitMix64 stream with seed-as-initial-state semantics.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SeededRandom implements GuestRandom {

        /**
         * Weyl-sequence increment used before every mix.
         */
        private static final long GAMMA = 0x9E37_79B9_7F4A_7C15L;

        /**
         * First SplitMix64 multiplication constant.
         */
        private static final long MIX_1 = 0xBF58_476D_1CE4_E5B9L;

        /**
         * Second SplitMix64 multiplication constant.
         */
        private static final long MIX_2 = 0x94D0_49BB_1331_11EBL;

        /**
         * Current stream state, mutated once per draw.
         */
        private long state;

        /**
         * Starts the stream at the supplied state.
         *
         * @param seed the initial state
         */
        SeededRandom(final long seed) {
            this.state = seed;
        }

        /**
         * Advances the Weyl state and applies the fixed SplitMix64 mixer.
         *
         * @return the next mixed 64-bit value
         */
        @Override
        public long nextLong() {
            this.state += GAMMA;
            long mixed = this.state;
            mixed = (mixed ^ (mixed >>> 30)) * MIX_1;
            mixed = (mixed ^ (mixed >>> 27)) * MIX_2;
            return mixed ^ (mixed >>> 31);
        }

        /**
         * Returns a state-free description so logging does not change or expose the stream position.
         *
         * @return the fixed seeded-generator description
         */
        @NotNull
        @Override
        public String toString() {
            return "GuestRandom.seeded";
        }
    }

    /**
     * Output sink that delegates to a host appendable.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class AppendableOutput implements GuestOutput {

        /**
         * Host target receiving delivered text.
         */
        @NotNull
        private final Appendable target;

        /**
         * Stores the target without copying or synchronizing it.
         *
         * @param target the host appendable
         * @throws NullPointerException if {@code target} is {@code null}
         */
        AppendableOutput(@NotNull final Appendable target) {
            this.target = Objects.requireNonNull(target, "target");
        }

        /**
         * Appends a delivered sequence and converts checked host I/O failure to an unchecked boundary failure.
         *
         * @param text the accounted guest text
         * @throws UncheckedIOException if the appendable reports an I/O failure
         */
        @Override
        public void deliver(@NotNull final CharSequence text) {
            try {
                this.target.append(text);
            } catch (final IOException exception) {
                throw new UncheckedIOException("guest output could not be written", exception);
            }
        }

        /**
         * Describes the target type without invoking its potentially content-bearing string conversion.
         *
         * @return the bounded appendable-output description
         */
        @NotNull
        @Override
        public String toString() {
            return "GuestOutput.to(" + this.target.getClass().getName() + ")";
        }
    }

    /**
     * Shared output sink whose delivery callback has no host side effect.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class DiscardingOutput implements GuestOutput {

        /**
         * Shared stateless discarding capability.
         */
        @NotNull
        static final DiscardingOutput INSTANCE = new DiscardingOutput();

        /**
         * Restricts construction to the singleton.
         */
        private DiscardingOutput() {
        }

        /**
         * Accepts accounted text without retaining it.
         *
         * @param text the accounted guest text
         * @throws NullPointerException if {@code text} is {@code null}
         */
        @Override
        public void deliver(@NotNull final CharSequence text) {
            Objects.requireNonNull(text, "text");
        }

        /**
         * Returns the factory expression.
         *
         * @return the fixed discarding-output description
         */
        @NotNull
        @Override
        public String toString() {
            return "GuestOutput.discarding()";
        }
    }

    /**
     * Immutable naturally ordered environment snapshot.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class SnapshotEnvironment implements GuestEnvironment {

        /**
         * Sorted values behind an unmodifiable view of an owned map.
         */
        @NotNull
        private final SortedMap<String, String> variables;

        /**
         * Copies validated values into owned sorted storage.
         *
         * @param variables the validated sorted snapshot
         * @throws NullPointerException if {@code variables} is {@code null}
         */
        SnapshotEnvironment(@NotNull final SortedMap<String, String> variables) {
            final TreeMap<String, String> owned = new TreeMap<>(Objects.requireNonNull(variables, "variables"));
            this.variables = Collections.unmodifiableSortedMap(owned);
        }

        /**
         * Looks up one exact name in the immutable snapshot.
         *
         * @param name the exact variable name
         * @return the snapshotted value, or {@code null} when absent
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @Nullable
        @Override
        public String variable(@NotNull final String name) {
            return this.variables.get(Objects.requireNonNull(name, "name"));
        }

        /**
         * Lists a bounded prefix of sorted names without revealing any value.
         *
         * @return at most 16 names and a count of omitted names
         */
        @NotNull
        @Override
        public String toString() {
            final List<String> visible = this.variables.keySet().stream().limit(16L).toList();
            final StringBuilder result = new StringBuilder("GuestEnvironment[");
            result.append(String.join(", ", visible));
            final int remaining = this.variables.size() - visible.size();
            if (remaining > 0) {
                if (!visible.isEmpty()) {
                    result.append(", ");
                }
                result.append("... (").append(remaining).append(" more)");
            }
            return result.append(']').toString();
        }
    }

    /**
     * Immutable wrapper around a host resource resolver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class ResolverResources implements GuestResources {

        /**
         * Resolver and policy granted to the guest.
         */
        @NotNull
        private final ResourceResolver resolver;

        /**
         * Stores the resolver by identity.
         *
         * @param resolver the resolver to grant
         * @throws NullPointerException if {@code resolver} is {@code null}
         */
        ResolverResources(@NotNull final ResourceResolver resolver) {
            this.resolver = Objects.requireNonNull(resolver, "resolver");
        }

        /**
         * Returns the resolver supplied at construction by identity.
         *
         * @return the wrapped resolver
         */
        @NotNull
        @Override
        public ResourceResolver resolver() {
            return this.resolver;
        }

        /**
         * Describes the resolver type without invoking its implementation's string conversion.
         *
         * @return the bounded resolver-wrapper description
         */
        @NotNull
        @Override
        public String toString() {
            return "GuestResources.of(" + this.resolver.getClass().getName() + ")";
        }
    }
}

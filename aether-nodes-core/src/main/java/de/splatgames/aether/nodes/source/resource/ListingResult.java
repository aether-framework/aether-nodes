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

package de.splatgames.aether.nodes.source.resource;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Represents a deterministic directory listing, a policy refusal or a listing failure.
 *
 * <p>The permitted set is closed forever, so callers may use an exhaustive pattern switch. Successful entries are
 * strictly ascending by {@link DirectoryEntry#name()} in {@link String#compareTo(String)} order. Every variant is
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolver#list(de.splatgames.aether.nodes.source.ResourceId,
 *         de.splatgames.aether.nodes.control.Cancellation)
 */
public sealed interface ListingResult permits ListingResult.Listed, ListingResult.Denied, ListingResult.Failed {

    /**
     * Carries a sorted snapshot of accepted immediate directory entries.
     *
     * @param entries the entries in strictly ascending name order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Listed(@NotNull @Unmodifiable List<DirectoryEntry> entries) implements ListingResult {

        /**
         * Copies the entries and validates deterministic ordering and uniqueness.
         *
         * @throws NullPointerException if {@code entries} or one of its elements is {@code null}
         * @throws IllegalArgumentException if names are not strictly ascending
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Listed {
            entries = List.copyOf(entries);
            for (int index = 1; index < entries.size(); index++) {
                final String previous = entries.get(index - 1).name();
                final String current = entries.get(index).name();
                if (previous.compareTo(current) >= 0) {
                    throw new IllegalArgumentException(
                            "listing entries must be sorted by name in ascending order: \""
                                    + previous + "\" before \"" + current + "\"");
                }
            }
        }
    }

    /**
     * Records a stable reason why sandbox policy refused directory listing.
     *
     * @param reason the lower-case refusal reason without a trailing period
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Denied(@NotNull String reason) implements ListingResult {

        /**
         * Rejects a null refusal reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Denied {
            Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Records a stable reason why a listing could not be produced.
     *
     * @param reason the failure reason without a framework-added trailing period
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Failed(@NotNull String reason) implements ListingResult {

        /**
         * Rejects a null failure reason.
         *
         * @throws NullPointerException if {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(reason, "reason");
        }
    }
}

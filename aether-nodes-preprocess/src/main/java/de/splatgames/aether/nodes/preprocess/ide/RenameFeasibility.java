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

package de.splatgames.aether.nodes.preprocess.ide;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes whether preprocessing occurrences can be renamed through one-to-one argument provenance.
 *
 * <p>The permitted set is closed forever, so exhaustive switches are safe. An {@link Allowed} result contains the
 * editable source ranges to change. A {@link Rejected} result identifies the first occurrence that cannot be mapped and
 * explains why.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=renameFeasibilitySwitch :
 * final RenameFeasibility feasibility = navigator.renameFeasibility(List.of(output.span(3, 4)));
 * return switch (feasibility) {
 *     case RenameFeasibility.Allowed allowed -> allowed.edits().size() + " edits";
 *     case RenameFeasibility.Rejected rejected ->
 *             "cannot rename: " + rejected.reason() + " of " + rejected.macroName();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Every variant is immutable and thread-safe. {@link Allowed} defensively copies its edit list.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExpansionNavigator#renameFeasibility(java.util.Collection)
 */
public sealed interface RenameFeasibility permits RenameFeasibility.Allowed, RenameFeasibility.Rejected {

    /**
     * Permits a rename through the listed editable source ranges.
     *
     * <p>The navigator returns distinct edits sorted by source-unit index, start, and end. Directly constructed values
     * preserve the caller's order and duplicates.
     *
     * @param edits the editable source ranges; no element is {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Allowed(@NotNull @Unmodifiable List<Span> edits) implements RenameFeasibility {

        /**
         * Copies the edit list and rejects missing values.
         *
         * @throws NullPointerException if {@code edits} or one of its elements is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Allowed {
            edits = List.copyOf(Objects.requireNonNull(edits, "edits"));
        }

        /**
         * Returns a bounded summary containing at most the first sixteen edits.
         *
         * @return the bounded edit summary
         */
        @NotNull
        @Override
        public String toString() {
            final StringBuilder result = new StringBuilder("Allowed[edits=[");
            final int shown = Math.min(16, this.edits.size());
            for (int index = 0; index < shown; index++) {
                if (index > 0) {
                    result.append(", ");
                }
                result.append(this.edits.get(index));
            }
            if (this.edits.size() > shown) {
                result.append(", ... (").append(this.edits.size() - shown).append(" more)");
            }
            return result.append("]]").toString();
        }
    }

    /**
     * Rejects a rename because one occurrence cannot map to one editable source range.
     *
     * @param blocker the caller-supplied occurrence that first blocks the rename
     * @param macroName the responsible macro or template name when it can be identified without ambiguity, otherwise
     *        {@code null}
     * @param reason the mapping failure category
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Rejected(@NotNull Span blocker,
            @Nullable String macroName,
            @NotNull RejectReason reason) implements RenameFeasibility {

        /**
         * Rejects a missing blocker or reason while accepting an absent macro name.
         *
         * @throws NullPointerException if {@code blocker} or {@code reason} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Rejected {
            Objects.requireNonNull(blocker, "blocker");
            Objects.requireNonNull(reason, "reason");
        }
    }
}

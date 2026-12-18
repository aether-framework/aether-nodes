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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.kind.KindSet;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Objects;
import java.util.Set;

/**
 * Restricts which literal tokens or delimiter openers may immediately follow a named fragment kind.
 *
 * <p>The fragment component names {@link Fragment#name()}, not a metavariable. A follower is allowed when its kind is
 * in {@link #allowedKinds()} or its exact spelling is in {@link #allowedTexts()}. End of a delimited body and end of a
 * rule are always allowed. The text set is copied and used only for membership lookup, so its iteration order is
 * irrelevant. Values are immutable and thread-safe.
 *
 * @param fragment the non-empty fragment name
 * @param allowedKinds the allowed literal kinds and delimiter openers
 * @param allowedTexts the allowed exact literal spellings
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PatternMacro.Builder#followSets(java.util.Collection)
 */
@ApiStatus.Experimental
public record FollowSet(@NotNull String fragment,
        @NotNull KindSet allowedKinds,
        @NotNull @Unmodifiable Set<String> allowedTexts) {

    /**
     * Validates the name and snapshots the text set.
     *
     * @throws NullPointerException if a component or text-set element is {@code null}
     * @throws IllegalArgumentException if {@code fragment} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FollowSet {
        Objects.requireNonNull(fragment, "fragment");
        Objects.requireNonNull(allowedKinds, "allowedKinds");
        allowedTexts = Set.copyOf(Objects.requireNonNull(allowedTexts, "allowedTexts"));
        if (fragment.isEmpty()) {
            throw new IllegalArgumentException("fragment name must not be empty");
        }
    }

    /**
     * Returns a bounded count-only description.
     *
     * @return the fragment name and allowed kind and text counts
     */
    @NotNull
    @Override
    public String toString() {
        return "FollowSet[" + bounded(this.fragment) + ", " + this.allowedKinds.size() + " kinds, "
                + this.allowedTexts.size() + " texts]";
    }

    /**
     * Bounds a displayed fragment name without splitting a surrogate pair.
     *
     * @param value the complete fragment name
     * @return the name or a 64-unit prefix with an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 64) {
            return value;
        }
        int end = 64;
        if (Character.isHighSurrogate(value.charAt(end - 1)) && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end) + "…";
    }
}

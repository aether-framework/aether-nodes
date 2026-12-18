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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Locates one optional source-level signature feature.
 *
 * <p>Offsets form a half-open range in UTF-16 units of the signature text. Values are immutable and thread-safe.
 *
 * @param feature the feature present in the source
 * @param start the inclusive UTF-16 offset
 * @param end the exclusive UTF-16 offset
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureFeature
 */
public record FeatureUse(@NotNull SignatureFeature feature,
        @Range(from = 0, to = Integer.MAX_VALUE) int start,
        @Range(from = 0, to = Integer.MAX_VALUE) int end) {

    /**
     * Validates the feature and its half-open source range.
     *
     * @throws NullPointerException if {@code feature} is {@code null}
     * @throws IllegalArgumentException if {@code start} is negative or {@code end} precedes {@code start}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FeatureUse {
        Objects.requireNonNull(feature, "feature");
        if (start < 0 || end < start) {
            throw new IllegalArgumentException("invalid feature range [" + start + ", " + end + ")");
        }
    }

    /**
     * Returns a bounded feature and range rendering.
     *
     * @return text such as {@code FeatureUse[ANNOTATIONS@0..9]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "FeatureUse[" + this.feature + "@" + this.start + ".." + this.end + "]";
    }
}

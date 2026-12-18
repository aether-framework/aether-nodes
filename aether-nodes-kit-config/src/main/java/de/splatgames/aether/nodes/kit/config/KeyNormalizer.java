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

package de.splatgames.aether.nodes.kit.config;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Defines how the spelling of each configuration path segment maps to key identity.
 *
 * <p>Two segments denote the same key exactly when their normalized strings are equal. Implementations receive
 * non-empty
 * strings and must return non-empty strings. They must be deterministic, side-effect free, and safe for concurrent
 * calls.
 * An implementation exception propagates unchanged. Returning {@code null} or an empty string is a contract violation
 * detected by {@link #normalizePath(ConfigPath)}.
 *
 * <p>The three built-in normalizers are immutable, thread-safe singletons. {@link #asciiLowerCase()} is suitable for
 * locale-free protocol-style names. {@link #lowerCaseRoot()} uses context-sensitive Unicode lower-casing and is not a
 * Unicode case fold: U+0130 becomes {@code i} plus a combining dot, and a final capital sigma may become final sigma
 * while a lone capital sigma becomes ordinary small sigma.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConfigPath
 */
@FunctionalInterface
public interface KeyNormalizer {

    /**
     * Normalizes one non-empty path segment.
     *
     * @param segment the non-empty verbatim segment
     * @return the non-empty normalized spelling used for key identity
     * @throws NullPointerException if {@code segment} is {@code null}
     */
    @ApiStatus.OverrideOnly
    @NotNull
    String normalize(@NotNull final String segment);

    /**
     * Normalizes every segment of a path in order.
     *
     * <p>The original path instance is returned when every normalized segment is equal to its input. Otherwise a new
     * path
     * is returned. The operation is linear in the path depth and invokes {@link #normalize(String)} once per segment.
     *
     * @param path the path to normalize
     * @return {@code path} itself when unchanged, or a new normalized path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalStateException if the normalizer returns {@code null} or an empty string
     */
    @NotNull
    default ConfigPath normalizePath(@NotNull final ConfigPath path) {
        Objects.requireNonNull(path, "path");
        final List<String> normalized = new ArrayList<>(path.depth());
        for (final String segment : path.segments()) {
            final String result = this.normalize(segment);
            if (result == null) {
                throw invalidResult("null", segment);
            }
            if (result.isEmpty()) {
                throw invalidResult("an empty string", segment);
            }
            normalized.add(result);
        }
        return normalized.equals(path.segments()) ? path : ConfigPath.of(normalized);
    }

    /**
     * Returns the exact, case-sensitive normalizer.
     *
     * <p>Normalization returns the supplied string instance unchanged.
     *
     * @return the shared exact normalizer
     */
    @Contract(pure = true)
    @NotNull
    static KeyNormalizer exact() {
        return StandardNormalizer.EXACT;
    }

    /**
     * Returns a normalizer that maps only ASCII {@code A}-{@code Z} to {@code a}-{@code z}.
     *
     * <p>Every other UTF-16 unit, including U+0130, U+00C4, and the Kelvin sign, remains unchanged. A string containing
     * no ASCII upper-case letter is returned as the same instance.
     *
     * @return the shared ASCII lower-case normalizer
     */
    @Contract(pure = true)
    @NotNull
    static KeyNormalizer asciiLowerCase() {
        return StandardNormalizer.ASCII_LOWER_CASE;
    }

    /**
     * Returns a normalizer backed by {@link String#toLowerCase(java.util.Locale)} with the root locale.
     *
     * <p>The result is independent of the process default locale. It is context-sensitive lower-casing rather than case
     * folding, so normalization can change length and does not make all Unicode case variants identical.
     *
     * @return the shared root-locale lower-case normalizer
     */
    @Contract(pure = true)
    @NotNull
    static KeyNormalizer lowerCaseRoot() {
        return StandardNormalizer.LOWER_CASE_ROOT;
    }

    /**
     * Creates the exception used when an implementation violates the result contract.
     *
     * @param resultDescription description of the invalid result
     * @param segment the segment passed to the implementation
     * @return an exception naming the normalizer, invalid result, and input segment
     */
    @Contract(value = "_, _ -> new", pure = true)
    @NotNull
    private IllegalStateException invalidResult(@NotNull final String resultDescription,
            @NotNull final String segment
    ) {
        return new IllegalStateException(
                "key normalizer " + this + " returned " + resultDescription + " for segment \"" + segment + "\"");
    }
}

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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Associates opaque, path-independent {@code #line} names with guest source units.
 *
 * <p>Keys contain only ASCII letters, digits, dots, underscores, and hyphens. They contain no separator, colon, quote,
 * space, or backslash, so a diagnostic parser cannot confuse a key with a path. Registration order resolves collisions
 * deterministically. Values are immutable and thread-safe; {@link Builder} is mutable, reusable, and confined to one
 * thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LocationMapper
 */
public final class PresumedNames {

    /**
     * Maximum base key length before a collision suffix is appended.
     */
    private static final int MAX_BASE_LENGTH = 64;

    /**
     * Exact key-to-unit snapshot.
     */
    @NotNull
    private final Map<String, SourceId> byName;

    /**
     * Exact unit-to-key snapshot.
     */
    @NotNull
    private final Map<SourceId, String> byUnit;

    /**
     * Stores independent immutable snapshots.
     *
     * @param byName exact key-to-unit associations
     * @param byUnit exact unit-to-key associations
     */
    private PresumedNames(@NotNull final Map<String, SourceId> byName,
            @NotNull final Map<SourceId, String> byUnit) {
        this.byName = Map.copyOf(byName);
        this.byUnit = Map.copyOf(byUnit);
    }

    /**
     * Creates an empty reusable registration builder.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Finds the source unit registered under an exact presumed name.
     *
     * @param presumedName exact key printed by the tool
     * @return the source id, or {@code null} when unknown
     * @throws NullPointerException if {@code presumedName} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SourceId unitOf(@NotNull final String presumedName) {
        return this.byName.get(Objects.requireNonNull(presumedName, "presumedName"));
    }

    /**
     * Finds the presumed key assigned to one source id.
     *
     * @param unit source id in the registration lineage
     * @return exact key, or {@code null} when the unit was not registered
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String nameOf(@NotNull final SourceId unit) {
        return this.byUnit.get(Objects.requireNonNull(unit, "unit"));
    }

    /**
     * Returns the number of registered source units.
     *
     * @return non-negative association count
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        return this.byName.size();
    }

    /**
     * Returns a bounded association-count summary without exposing names.
     *
     * @return {@code PresumedNames[n keys]}
     */
    @NotNull
    @Override
    public String toString() {
        return "PresumedNames[" + this.byName.size() + " keys]";
    }

    /**
     * Registers source units and creates independent presumed-name snapshots.
     *
     * <p>Registration is idempotent by {@link SourceUnit#id()}. Each build copies current associations; later
     * registrations cannot change a built value. Builders are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see PresumedNames#builder()
     */
    public static final class Builder {

        /**
         * Mutable exact key-to-unit associations.
         */
        @NotNull
        private final Map<String, SourceId> byName = new HashMap<>();

        /**
         * Mutable exact unit-to-key associations.
         */
        @NotNull
        private final Map<SourceId, String> byUnit = new HashMap<>();

        /**
         * Next collision suffix to try for each base key.
         */
        @NotNull
        private final Map<String, Integer> nextSuffix = new HashMap<>();

        /**
         * Creates an empty registration builder.
         */
        private Builder() {
        }

        /**
         * Registers one unit and returns its stable opaque key.
         *
         * <p>The file-name suffix after the final slash or backslash is sanitised, cut to 64 UTF-16 units, and replaced
         * by {@code unit} when empty or made only of dots. A collision receives the first free suffix {@code -2},
         * {@code -3}, and so on.
         *
         * @param unit source unit to associate
         * @return existing or newly allocated presumed key
         * @throws NullPointerException if {@code unit} is {@code null}
         */
        @NotNull
        public String register(@NotNull final SourceUnit unit) {
            Objects.requireNonNull(unit, "unit");
            final String existing = this.byUnit.get(unit.id());
            if (existing != null) {
                return existing;
            }
            final String base = baseName(unit.name());
            String candidate = base;
            int suffix = this.nextSuffix.getOrDefault(base, 2);
            while (this.byName.containsKey(candidate)) {
                candidate = base + '-' + suffix;
                suffix++;
            }
            this.nextSuffix.put(base, suffix);
            this.byName.put(candidate, unit.id());
            this.byUnit.put(unit.id(), candidate);
            return candidate;
        }

        /**
         * Creates an independent snapshot of all current registrations.
         *
         * @return a new immutable association value
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        public PresumedNames build() {
            return new PresumedNames(this.byName, this.byUnit);
        }

        /**
         * Derives the bounded safe base key from a source name.
         *
         * @param name source display name
         * @return non-empty safe base
         */
        @NotNull
        private static String baseName(@NotNull final String name) {
            final int separator = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
            final String leaf = name.substring(separator + 1);
            final StringBuilder safe = new StringBuilder(Math.min(MAX_BASE_LENGTH, leaf.length()));
            for (int index = 0; index < leaf.length() && safe.length() < MAX_BASE_LENGTH; index++) {
                final char character = leaf.charAt(index);
                safe.append(isSafe(character) ? character : '_');
            }
            if (safe.isEmpty() || onlyDots(safe)) {
                return "unit";
            }
            return safe.toString();
        }

        /**
         * Reports whether one character survives key sanitisation.
         *
         * @param character candidate character
         * @return {@code true} for the documented ASCII key alphabet
         */
        private static boolean isSafe(final char character) {
            return character >= 'A' && character <= 'Z'
                    || character >= 'a' && character <= 'z'
                    || character >= '0' && character <= '9'
                    || character == '.' || character == '_' || character == '-';
        }

        /**
         * Reports whether a built key has no character other than a dot.
         *
         * @param text non-empty key candidate
         * @return {@code true} when every character is a dot
         */
        private static boolean onlyDots(@NotNull final CharSequence text) {
            for (int index = 0; index < text.length(); index++) {
                if (text.charAt(index) != '.') {
                    return false;
                }
            }
            return true;
        }
    }
}

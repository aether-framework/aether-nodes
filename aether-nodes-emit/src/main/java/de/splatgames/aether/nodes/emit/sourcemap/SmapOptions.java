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

package de.splatgames.aether.nodes.emit.sourcemap;

import de.splatgames.aether.nodes.diagnostic.render.PathFormatter;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Configures JSR-45 SMAP stratum and source resolution.
 *
 * <h2>Defaults</h2>
 * The shared default uses stratum {@code Guest}, resolves editable display locations and formats files with
 * {@link PathFormatter#unitName()}.
 *
 * <h2>Value semantics and thread safety</h2>
 * Every {@code with} method returns a new immutable instance. The path formatter compares by identity. Instances are
 * thread-safe when their formatter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SmapWriter
 */
public final class SmapOptions {

    /**
     * Shared immutable default option set.
     */
    @NotNull
    private static final SmapOptions DEFAULTS = new SmapOptions(
            "Guest", SpanResolution.DISPLAY, PathFormatter.unitName());

    /**
     * User stratum written into header and section marker.
     */
    @NotNull
    private final String stratum;

    /**
     * Span provenance selection.
     */
    @NotNull
    private final SpanResolution resolution;

    /**
     * Formatter for file paths.
     */
    @NotNull
    private final PathFormatter paths;

    /**
     * Creates one immutable option value.
     *
     * @param stratum the validated non-Java stratum id
     * @param resolution the source location selection
     * @param paths the file-path formatter
     */
    private SmapOptions(@NotNull final String stratum, @NotNull final SpanResolution resolution,
                        @NotNull final PathFormatter paths) {
        this.stratum = stratum;
        this.resolution = resolution;
        this.paths = paths;
    }

    /**
     * Returns the shared default option set.
     *
     * @return Guest stratum, display resolution and registered unit names
     */
    @NotNull
    @Contract(pure = true)
    public static SmapOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns options with a different user stratum.
     *
     * <p>The accepted grammar is {@code [A-Za-z_][A-Za-z0-9_]*}. {@code Java} is reserved for the implicit base
     * stratum and would shadow a user stratum of the same name.
     *
     * @param stratum the user stratum id
     * @return a new immutable option value
     * @throws NullPointerException if {@code stratum} is {@code null}
     * @throws IllegalArgumentException if the id violates the grammar or equals {@code Java}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SmapOptions withStratum(@NotNull final String stratum) {
        Objects.requireNonNull(stratum, "stratum");
        if (stratum.equals("Java")) {
            throw new IllegalArgumentException(
                    "the Java stratum is implicit and shadows a user stratum of that name");
        }
        if (!isStratum(stratum)) {
            throw new IllegalArgumentException(
                    "stratum must match [A-Za-z_][A-Za-z0-9_]*: \"" + stratum + "\"");
        }
        return new SmapOptions(stratum, this.resolution, this.paths);
    }

    /**
     * Returns options with a different provenance resolution mode.
     *
     * @param resolution the source location selection
     * @return a new immutable option value
     * @throws NullPointerException if {@code resolution} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SmapOptions withResolution(@NotNull final SpanResolution resolution) {
        return new SmapOptions(
                this.stratum, Objects.requireNonNull(resolution, "resolution"), this.paths);
    }

    /**
     * Returns options with a different file-path formatter.
     *
     * @param formatter the non-I/O formatter used for resolved source units
     * @return a new immutable option value
     * @throws NullPointerException if {@code formatter} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SmapOptions withPaths(@NotNull final PathFormatter formatter) {
        return new SmapOptions(
                this.stratum, this.resolution, Objects.requireNonNull(formatter, "formatter"));
    }

    /**
     * Returns the user stratum id.
     *
     * @return a valid non-Java stratum
     */
    @NotNull
    @Contract(pure = true)
    public String stratum() {
        return this.stratum;
    }

    /**
     * Returns the provenance resolution mode.
     *
     * @return original or editable display resolution
     */
    @NotNull
    @Contract(pure = true)
    public SpanResolution resolution() {
        return this.resolution;
    }

    /**
     * Returns the source path formatter.
     *
     * @return the formatter retained by identity
     */
    @NotNull
    @Contract(pure = true)
    public PathFormatter paths() {
        return this.paths;
    }

    /**
     * Compares scalar values and the formatter by identity.
     *
     * @param other the object to compare
     * @return {@code true} for equal stratum and resolution with the same formatter object
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final SmapOptions options
                && this.stratum.equals(options.stratum)
                && this.resolution == options.resolution
                && this.paths == options.paths);
    }

    /**
     * Returns a deterministic hash of scalar option fields.
     *
     * <p>The identity-compared formatter is deliberately omitted, so options with distinct formatters may share a hash.
     * Equal options always retain the same formatter and therefore still have equal hashes.
     *
     * @return a deterministic hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.stratum.hashCode();
        return 31 * result + this.resolution.name().hashCode();
    }

    /**
     * Returns a bounded summary that does not invoke a custom formatter.
     *
     * @return stratum, resolution and supplied-versus-custom path mode
     */
    @NotNull
    @Override
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        final String pathKind = this.paths == PathFormatter.unitName() ? "unitName" : "custom";
        return "SmapOptions[stratum=" + this.stratum
                + ", resolution=" + this.resolution
                + ", paths=" + pathKind + "]";
    }

    /**
     * Applies the deliberately ASCII subset of the JSR-45 stratum identifier grammar.
     *
     * @param value the candidate stratum
     * @return {@code true} for one leading ASCII letter or underscore followed by ASCII letters, digits or underscores
     */
    @Contract(pure = true)
    private static boolean isStratum(@NotNull final String value) {
        if (value.isEmpty() || (!isLetter(value.charAt(0)) && value.charAt(0) != '_')) {
            return false;
        }
        for (int index = 1; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (!isLetter(character) && !isDigit(character) && character != '_') {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether one code unit is an ASCII letter.
     *
     * @param character the code unit to classify
     * @return {@code true} for A-Z or a-z
     */
    @Contract(pure = true)
    private static boolean isLetter(final char character) {
        return (character >= 'A' && character <= 'Z') || (character >= 'a' && character <= 'z');
    }

    /**
     * Reports whether one code unit is an ASCII digit.
     *
     * @param character the code unit to classify
     * @return {@code true} for 0-9
     */
    @Contract(pure = true)
    private static boolean isDigit(final char character) {
        return character >= '0' && character <= '9';
    }
}

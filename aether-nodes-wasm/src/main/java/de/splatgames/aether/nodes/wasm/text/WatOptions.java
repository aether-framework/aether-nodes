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

package de.splatgames.aether.nodes.wasm.text;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Selects optional names and byte-offset comments for WebAssembly text rendering.
 *
 * <p>Defaults use the decoded name section when one is available and omit offset comments. Instructions always use the
 * flat form and indentation is always two spaces. Withers return new immutable values even when the flag is unchanged.
 * Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WatPrinter
 */
public final class WatOptions {

    /**
     * Shared default using names without offsets.
     */
    @NotNull
    private static final WatOptions DEFAULTS = new WatOptions(true, false);

    /**
     * Whether the interpreted name section supplies identifiers.
     */
    private final boolean names;

    /**
     * Whether instruction lines carry module-absolute byte offsets.
     */
    private final boolean offsets;

    /**
     * Creates one immutable pair of flags.
     *
     * @param names whether names are used
     * @param offsets whether offsets are shown
     */
    private WatOptions(final boolean names, final boolean offsets) {
        this.names = names;
        this.offsets = offsets;
    }

    /**
     * Returns names enabled and offsets disabled.
     *
     * @return shared default value
     */
    @NotNull
    @Contract(pure = true)
    public static WatOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a value selecting whether decoded names become identifiers.
     *
     * @param useNameSection whether the interpreted name section is used
     * @return new option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public WatOptions withNames(final boolean useNameSection) {
        return new WatOptions(useNameSection, this.offsets);
    }

    /**
     * Returns a value selecting module-byte comments on instruction lines.
     *
     * @param comments whether offsets are shown
     * @return new option value
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public WatOptions withOffsets(final boolean comments) {
        return new WatOptions(this.names, comments);
    }

    /**
     * Reports whether decoded names become identifiers.
     *
     * @return {@code true} when names are requested
     */
    @Contract(pure = true)
    public boolean names() {
        return this.names;
    }

    /**
     * Reports whether instruction offsets are shown.
     *
     * @return {@code true} when offsets are requested
     */
    @Contract(pure = true)
    public boolean offsets() {
        return this.offsets;
    }

    /**
     * Compares both rendering flags.
     *
     * @param other candidate value
     * @return {@code true} when both flags match
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof final WatOptions options
                && this.names == options.names && this.offsets == options.offsets;
    }

    /**
     * Hashes both rendering flags.
     *
     * @return deterministic two-flag hash
     */
    @Override
    public int hashCode() {
        return 31 * Boolean.hashCode(this.names) + Boolean.hashCode(this.offsets);
    }

    /**
     * Returns both rendering flags.
     *
     * @return bounded option description
     */
    @NotNull
    @Override
    public String toString() {
        return "WatOptions[names=" + this.names + ", offsets=" + this.offsets + ']';
    }
}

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

package de.splatgames.aether.nodes.wasm.feature;

import de.splatgames.aether.nodes.wasm.internal.TypeHandleAccess;
import de.splatgames.aether.nodes.wasm.internal.module.TypeHandleMinter;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Represents an immutable explicit set of enabled WebAssembly features.
 *
 * <p>The set has no implication closure: adding {@link WasmFeature#GC} adds only that feature. Each construct checks
 * the feature that introduces it, while the two Lime subsets are also accepted when their complete proposal feature is
 * present. Set iteration and text follow {@link WasmFeature} declaration order.
 *
 * <h2>Presets</h2>
 * {@link #wasm3()} is the complete WebAssembly 3.0 profile. Earlier standard and Lime profiles are available for
 * compatibility. Preset instances may be shared; {@link #with(WasmFeature)} and {@link #without(WasmFeature)} always
 * return a fresh value, even when membership does not change.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmFeaturePresets :
 * final WasmFeatures features = WasmFeatures.wasm2().with(WasmFeature.TAIL_CALL).without(WasmFeature.SIMD);
 * return features.has(WasmFeature.TAIL_CALL) + " " + features.has(WasmFeature.SIMD)
 *         + " " + features.asSet().size();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmFeature
 */
public final class WasmFeatures {

    /**
     * Shared WebAssembly 1.0 plus mutable-global import and export profile.
     */
    @NotNull
    private static final WasmFeatures WASM1;

    /**
     * Shared WebAssembly 2.0 profile.
     */
    @NotNull
    private static final WasmFeatures WASM2;

    /**
     * Shared WebAssembly 3.0 profile.
     */
    @NotNull
    private static final WasmFeatures WASM3;

    /**
     * Shared Lime1 portable-Web profile.
     */
    @NotNull
    private static final WasmFeatures LIME1;

    static {
        final WasmFeature[] features = WasmFeature.values();
        if (features.length > Long.SIZE) {
            throw new IllegalStateException("WasmFeature has " + features.length + " constants; the mask supports 64");
        }
        // The decoder needs package-private TypeHandle construction without exposing it as public API.
        TypeHandleAccess.install(new TypeHandleMinter());
        WASM1 = new WasmFeatures(mask(WasmFeature.MUTABLE_GLOBALS));
        WASM2 = new WasmFeatures(mask(
                WasmFeature.MUTABLE_GLOBALS,
                WasmFeature.SIGN_EXTENSION,
                WasmFeature.NON_TRAPPING_FLOAT_TO_INT,
                WasmFeature.MULTI_VALUE,
                WasmFeature.REFERENCE_TYPES,
                WasmFeature.BULK_MEMORY,
                WasmFeature.BULK_MEMORY_OPT,
                WasmFeature.CALL_INDIRECT_OVERLONG,
                WasmFeature.SIMD));
        WASM3 = new WasmFeatures(features.length == Long.SIZE ? -1L : (1L << features.length) - 1);
        LIME1 = new WasmFeatures(mask(
                WasmFeature.MUTABLE_GLOBALS,
                WasmFeature.SIGN_EXTENSION,
                WasmFeature.NON_TRAPPING_FLOAT_TO_INT,
                WasmFeature.MULTI_VALUE,
                WasmFeature.BULK_MEMORY_OPT,
                WasmFeature.EXTENDED_CONST,
                WasmFeature.CALL_INDIRECT_OVERLONG));
    }

    /**
     * One bit per {@link WasmFeature#ordinal()} value.
     */
    private final long mask;

    /**
     * Creates an immutable set from an already validated bit mask.
     *
     * @param mask the feature membership bits
     */
    private WasmFeatures(final long mask) {
        this.mask = mask;
    }

    /**
     * Returns the WebAssembly 1.0 profile with mutable globals across module boundaries.
     *
     * <p>The profile contains only {@link WasmFeature#MUTABLE_GLOBALS}. The returned instance may be shared.
     *
     * @return the immutable WebAssembly 1.0 compatibility profile
     */
    @NotNull
    @Contract(pure = true)
    public static WasmFeatures wasm1() {
        return WASM1;
    }

    /**
     * Returns the WebAssembly 2.0 profile.
     *
     * @return the immutable nine-feature WebAssembly 2.0 profile; the instance may be shared
     */
    @NotNull
    @Contract(pure = true)
    public static WasmFeatures wasm2() {
        return WASM2;
    }

    /**
     * Returns the complete WebAssembly 3.0 profile.
     *
     * @return an immutable set containing every currently declared feature; the instance may be shared
     */
    @NotNull
    @Contract(pure = true)
    public static WasmFeatures wasm3() {
        return WASM3;
    }

    /**
     * Returns the Lime1 portable-Web profile.
     *
     * @return the immutable seven-feature Lime1 profile; the instance may be shared
     */
    @NotNull
    @Contract(pure = true)
    public static WasmFeatures lime1() {
        return LIME1;
    }

    /**
     * Reports whether one feature is explicitly present.
     *
     * <p>No implication closure is applied by this membership query.
     *
     * @param feature the feature to query
     * @return {@code true} when the feature's bit is present
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @Contract(pure = true)
    public boolean has(@NotNull final WasmFeature feature) {
        Objects.requireNonNull(feature, "feature");
        return (this.mask & bit(feature)) != 0;
    }

    /**
     * Returns a fresh set with one feature present.
     *
     * @param feature the feature to add
     * @return a new value, including when the feature was already present
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public WasmFeatures with(@NotNull final WasmFeature feature) {
        Objects.requireNonNull(feature, "feature");
        return new WasmFeatures(this.mask | bit(feature));
    }

    /**
     * Returns a fresh set with one feature absent.
     *
     * @param feature the feature to remove
     * @return a new value, including when the feature was already absent
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public WasmFeatures without(@NotNull final WasmFeature feature) {
        Objects.requireNonNull(feature, "feature");
        return new WasmFeatures(this.mask & ~bit(feature));
    }

    /**
     * Returns an unmodifiable snapshot in feature declaration order.
     *
     * <p>Each call creates a fresh view and changes to it are unsupported.
     *
     * @return an unmodifiable ordered set of explicitly present features
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<WasmFeature> asSet() {
        final EnumSet<WasmFeature> result = EnumSet.noneOf(WasmFeature.class);
        for (final WasmFeature feature : WasmFeature.values()) {
            if (has(feature)) {
                result.add(feature);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Compares explicit feature membership.
     *
     * @param other the candidate value
     * @return {@code true} for another feature set with the same membership mask
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof WasmFeatures features && this.mask == features.mask;
    }

    /**
     * Returns a deterministic hash of the membership mask.
     *
     * @return {@link Long#hashCode(long)} of the mask
     */
    @Override
    public int hashCode() {
        return Long.hashCode(this.mask);
    }

    /**
     * Returns all present constant names in declaration order.
     *
     * @return text in the form {@code WasmFeatures[MUTABLE_GLOBALS, SIGN_EXTENSION]}
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("WasmFeatures[");
        boolean first = true;
        for (final WasmFeature feature : WasmFeature.values()) {
            if (has(feature)) {
                if (!first) {
                    result.append(", ");
                }
                result.append(feature.name());
                first = false;
            }
        }
        return result.append(']').toString();
    }

    /**
     * Builds a membership mask from distinct or repeated feature constants.
     *
     * @param features the features whose bits are set
     * @return the combined mask
     */
    private static long mask(@NotNull final WasmFeature @NotNull ... features) {
        long result = 0;
        for (final WasmFeature feature : features) {
            result |= bit(feature);
        }
        return result;
    }

    /**
     * Returns the bit assigned by declaration order.
     *
     * @param feature the non-null feature
     * @return one membership bit
     */
    private static long bit(@NotNull final WasmFeature feature) {
        return 1L << feature.ordinal();
    }
}

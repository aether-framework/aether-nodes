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

package de.splatgames.aether.nodes.kit.jvmsig.internal.compile;

import de.splatgames.aether.nodes.kit.jvmsig.FeaturePolicy;
import de.splatgames.aether.nodes.kit.jvmsig.Imports;
import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.UnknownClassPolicy;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * Retains immutable compiler-wide settings shared by independent compile sessions.
 *
 * @param oracle class metadata source
 * @param imports source-style import configuration
 * @param unknownClasses unknown-class policy
 * @param featurePolicies ordinal-indexed policies
 * @param javaLangTable whether the built-in java.lang table is enabled
 * @param warningsAsErrors whether warnings are promoted while emitted
 * @param maxInputLength maximum UTF-16 input length
 * @param maxTypeNesting maximum parser type nesting
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
@SuppressWarnings({"ArrayRecordComponent", "EnumOrdinal"})
public record CompilerSettings(@NotNull ClassOracle oracle,
        @NotNull Imports imports,
        @NotNull UnknownClassPolicy unknownClasses,
        @NotNull FeaturePolicy[] featurePolicies,
        boolean javaLangTable,
        boolean warningsAsErrors,
        int maxInputLength,
        int maxTypeNesting) {

    /**
     * Validates references and copies the policy array.
     *
     * @throws NullPointerException if a reference component or array element is {@code null}
     * @throws IllegalArgumentException if the policy array does not contain one element per feature
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CompilerSettings {
        Objects.requireNonNull(oracle, "oracle");
        Objects.requireNonNull(imports, "imports");
        Objects.requireNonNull(unknownClasses, "unknownClasses");
        Objects.requireNonNull(featurePolicies, "featurePolicies");
        if (featurePolicies.length != SignatureFeature.values().length) {
            throw new IllegalArgumentException("featurePolicies length does not match SignatureFeature constants");
        }
        for (int index = 0; index < featurePolicies.length; index++) {
            Objects.requireNonNull(featurePolicies[index], "featurePolicies[" + index + "]");
        }
        featurePolicies = featurePolicies.clone();
    }

    /**
     * Returns an independent policy-array copy.
     *
     * @return a copied ordinal-indexed array
     */
    @Override
    @NotNull
    public FeaturePolicy[] featurePolicies() {
        return this.featurePolicies.clone();
    }

    /**
     * Returns the policy for one feature without copying the complete array.
     *
     * @param feature feature to query
     * @return configured policy
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @NotNull
    public FeaturePolicy feature(@NotNull final SignatureFeature feature) {
        return this.featurePolicies[Objects.requireNonNull(feature, "feature").ordinal()];
    }

    /**
     * Returns a deterministic structural hash including all feature policies.
     *
     * @return settings hash
     */
    @Override
    public int hashCode() {
        int result = Objects.hash(this.oracle, this.imports, this.unknownClasses, this.javaLangTable,
                this.warningsAsErrors, this.maxInputLength, this.maxTypeNesting);
        result = 31 * result + Arrays.hashCode(this.featurePolicies);
        return result;
    }

    /**
     * Compares all scalar settings and feature policies structurally.
     *
     * @param other candidate value
     * @return {@code true} when all settings match
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final CompilerSettings settings
                && this.javaLangTable == settings.javaLangTable
                && this.warningsAsErrors == settings.warningsAsErrors
                && this.maxInputLength == settings.maxInputLength
                && this.maxTypeNesting == settings.maxTypeNesting
                && this.oracle.equals(settings.oracle)
                && this.imports.equals(settings.imports)
                && this.unknownClasses == settings.unknownClasses
                && Arrays.equals(this.featurePolicies, settings.featurePolicies));
    }
}

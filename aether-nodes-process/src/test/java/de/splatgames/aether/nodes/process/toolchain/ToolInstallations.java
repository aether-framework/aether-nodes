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

package de.splatgames.aether.nodes.process.toolchain;

import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Creates discovered-installation fixtures without starting external processes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ToolInstallations {

    /**
     * Stable lower-case SHA-256 fixture text.
     */
    @NotNull
    private static final String FINGERPRINT = "a".repeat(64);

    /**
     * Prevents construction of the fixture utility.
     */
    private ToolInstallations() {
    }

    /**
     * Creates an installation without prefix arguments.
     *
     * @param kind requested tool kind
     * @param vendor version vendor
     * @param executable executable path
     * @param features successful feature probes
     * @return immutable installation fixture
     * @throws NullPointerException if an argument or feature is {@code null}
     */
    @NotNull
    public static ToolInstallation of(@NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            @NotNull final Path executable,
            @NotNull final ToolFeature @NotNull ... features) {
        return of(kind, vendor, executable, List.of(), features);
    }

    /**
     * Creates an installation with explicit prefix arguments.
     *
     * @param kind requested tool kind
     * @param vendor version vendor
     * @param executable executable path
     * @param prefixArguments arguments inserted before operation arguments
     * @param features successful feature probes
     * @return immutable installation fixture
     * @throws NullPointerException if an argument, prefix element, or feature is {@code null}
     */
    @NotNull
    public static ToolInstallation of(@NotNull final ToolKind kind,
            @NotNull final ToolVendor vendor,
            @NotNull final Path executable,
            @NotNull final List<String> prefixArguments,
            @NotNull final ToolFeature @NotNull ... features) {
        return create(
                kind,
                new ToolVersion(
                        Objects.requireNonNull(vendor, "vendor"),
                        "",
                        1,
                        0,
                        0,
                        OptionalInt.empty(),
                        "fixture 1.0.0"),
                executable,
                prefixArguments,
                features);
    }

    /**
     * Creates an installation with an explicit parsed version and no prefix arguments.
     *
     * @param kind requested tool kind
     * @param version complete version identity
     * @param executable executable path
     * @param features successful feature probes
     * @return immutable installation fixture
     * @throws NullPointerException if an argument or feature is {@code null}
     */
    @NotNull
    public static ToolInstallation versioned(@NotNull final ToolKind kind,
            @NotNull final ToolVersion version,
            @NotNull final Path executable,
            @NotNull final ToolFeature @NotNull ... features) {
        return create(kind, version, executable, List.of(), features);
    }

    /**
     * Constructs one fixture after copying the feature and prefix collections.
     *
     * @param kind requested tool kind
     * @param version complete version identity
     * @param executable executable path
     * @param prefixArguments arguments inserted before operation arguments
     * @param features successful feature probes
     * @return immutable installation fixture
     * @throws NullPointerException if an argument, prefix element, or feature is {@code null}
     */
    @NotNull
    private static ToolInstallation create(@NotNull final ToolKind kind,
            @NotNull final ToolVersion version,
            @NotNull final Path executable,
            @NotNull final List<String> prefixArguments,
            @NotNull final ToolFeature @NotNull ... features) {
        Objects.requireNonNull(features, "features");
        final Set<ToolFeature> featureSet = features.length == 0
                ? EnumSet.noneOf(ToolFeature.class)
                : EnumSet.copyOf(Arrays.asList(features));
        final Path normalized = Objects.requireNonNull(executable, "executable").toAbsolutePath().normalize();
        return new ToolInstallation(
                Objects.requireNonNull(kind, "kind"),
                normalized,
                normalized,
                "configured",
                Objects.requireNonNull(version, "version"),
                null,
                List.copyOf(Objects.requireNonNull(prefixArguments, "prefixArguments")),
                featureSet,
                FINGERPRINT);
    }
}

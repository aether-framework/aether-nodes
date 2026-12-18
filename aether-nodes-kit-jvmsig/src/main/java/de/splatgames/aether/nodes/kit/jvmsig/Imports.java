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

package de.splatgames.aether.nodes.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.syntax.SignatureLexer;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Describes source-style imports used while resolving signature type names.
 *
 * <p>Single-type imports, package on-demand imports, and member-type on-demand imports retain declaration order.
 * Duplicates are removed at {@link Builder#build()} while preserving their first position. A current package is used
 * only when configured; {@code ""} denotes the unnamed package and {@code null} denotes no current-package lookup.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=importsBuilder :
 * final Imports imports = Imports.builder()
 *         .single("java.time.Instant")
 *         .onDemand("java.util")
 *         .currentPackage("com.example.model")
 *         .build();
 * // imports.singleTypeImports() -> [java.time.Instant]
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and thread-safe. Builders are mutable, reusable, and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SignatureCompiler.Builder#imports(Imports)
 * @see Builder
 */
public final class Imports {

    /**
     * Shared implicit-java.lang-only value.
     */
    @NotNull
    private static final Imports JAVA_LANG = new Imports(List.of(), List.of(), List.of(), null, true);

    /**
     * Shared value with no resolution steps.
     */
    @NotNull
    private static final Imports NONE = new Imports(List.of(), List.of(), List.of(), null, false);

    /**
     * Single-type imports in declaration order.
     */
    @NotNull
    private final List<String> singleTypeImports;

    /**
     * Package on-demand imports in declaration order.
     */
    @NotNull
    private final List<String> onDemandPackages;

    /**
     * Member-type on-demand imports in declaration order.
     */
    @NotNull
    private final List<String> onDemandMemberTypes;

    /**
     * Current package, unnamed-package sentinel, or no-step sentinel.
     */
    @Nullable
    private final String currentPackage;

    /**
     * Whether the implicit java.lang lookup step is enabled.
     */
    private final boolean implicitJavaLang;

    /**
     * Copies one validated import configuration.
     *
     * @param singleTypeImports single-type imports
     * @param onDemandPackages package on-demand imports
     * @param onDemandMemberTypes member-type on-demand imports
     * @param currentPackage current package or {@code null}
     * @param implicitJavaLang whether java.lang is searched
     */
    private Imports(@NotNull final List<String> singleTypeImports,
            @NotNull final List<String> onDemandPackages,
            @NotNull final List<String> onDemandMemberTypes,
            @Nullable final String currentPackage,
            final boolean implicitJavaLang) {
        this.singleTypeImports = List.copyOf(singleTypeImports);
        this.onDemandPackages = List.copyOf(onDemandPackages);
        this.onDemandMemberTypes = List.copyOf(onDemandMemberTypes);
        this.currentPackage = currentPackage;
        this.implicitJavaLang = implicitJavaLang;
    }

    /**
     * Returns the shared configuration containing only the implicit {@code java.lang} lookup step.
     *
     * @return the immutable shared value
     */
    @NotNull
    @Contract(pure = true)
    public static Imports javaLang() {
        return JAVA_LANG;
    }

    /**
     * Returns the shared configuration with no imports, current package, or implicit java.lang lookup.
     *
     * @return the immutable shared value
     */
    @NotNull
    @Contract(pure = true)
    public static Imports none() {
        return NONE;
    }

    /**
     * Starts an empty import builder whose implicit java.lang step is enabled.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns single-type imports in declaration order.
     *
     * @return an unmodifiable list of dotted source names
     */
    @NotNull
    public @Unmodifiable List<String> singleTypeImports() {
        return this.singleTypeImports;
    }

    /**
     * Returns package on-demand imports in declaration order.
     *
     * @return an unmodifiable list of dotted package names
     */
    @NotNull
    public @Unmodifiable List<String> onDemandPackages() {
        return this.onDemandPackages;
    }

    /**
     * Returns member-type on-demand imports in declaration order.
     *
     * @return an unmodifiable list of dotted type names
     */
    @NotNull
    public @Unmodifiable List<String> onDemandMemberTypes() {
        return this.onDemandMemberTypes;
    }

    /**
     * Returns the configured current package.
     *
     * @return the dotted package, {@code ""} for the unnamed package, or {@code null} when that lookup is disabled
     */
    @Nullable
    public String currentPackage() {
        return this.currentPackage;
    }

    /**
     * Reports whether simple names are searched in {@code java.lang} after configured on-demand imports.
     *
     * @return {@code true} when the implicit lookup is enabled
     */
    public boolean implicitJavaLang() {
        return this.implicitJavaLang;
    }

    /**
     * Compares all import lists, current-package state, and the java.lang setting structurally.
     *
     * @param other the candidate value
     * @return {@code true} when both values describe the same ordered lookup steps
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final Imports imports
                && this.implicitJavaLang == imports.implicitJavaLang
                && this.singleTypeImports.equals(imports.singleTypeImports)
                && this.onDemandPackages.equals(imports.onDemandPackages)
                && this.onDemandMemberTypes.equals(imports.onDemandMemberTypes)
                && Objects.equals(this.currentPackage, imports.currentPackage));
    }

    /**
     * Returns the structural hash of all lookup settings.
     *
     * @return a deterministic structural hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.singleTypeImports, this.onDemandPackages, this.onDemandMemberTypes,
                this.currentPackage, this.implicitJavaLang);
    }

    /**
     * Returns a bounded settings summary containing counts rather than imported names.
     *
     * @return text no longer than 256 UTF-16 code units
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        final String current = this.currentPackage == null
                ? "none" : bounded(this.currentPackage, 160);
        return "Imports[single=" + this.singleTypeImports.size()
                + ", packages=" + this.onDemandPackages.size()
                + ", members=" + this.onDemandMemberTypes.size()
                + ", current=" + current
                + ", javaLang=" + this.implicitJavaLang + "]";
    }

    /**
     * Truncates text to a fixed display width.
     *
     * @param text source text
     * @param limit maximum returned length
     * @return the original or a suffix-marked prefix
     */
    @NotNull
    private static String bounded(@NotNull final String text, final int limit) {
        return text.length() <= limit ? text : text.substring(0, limit - 1) + "…";
    }

    /**
     * Accumulates import settings before validating and creating immutable snapshots.
     *
     * <p>Adders only reject {@code null}; dotted-name validation and conflicting single-import detection happen at
     * {@link #build()} so the failure identifies the complete setting being built. Calling {@code build()} repeatedly
     * is supported and each returned value owns independent immutable lists.
     *
     * <h2>Thread safety</h2>
     * <p>A builder is mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see Imports#builder()
     */
    public static final class Builder {

        /**
         * Pending single imports.
         */
        @NotNull
        private final List<String> singleTypeImports = new ArrayList<>();

        /**
         * Pending package on-demand imports.
         */
        @NotNull
        private final List<String> onDemandPackages = new ArrayList<>();

        /**
         * Pending member on-demand imports.
         */
        @NotNull
        private final List<String> onDemandMemberTypes = new ArrayList<>();

        /**
         * Pending current package or no-step sentinel.
         */
        @Nullable
        private String currentPackage;

        /**
         * Pending implicit java.lang setting.
         */
        private boolean implicitJavaLang = true;

        /**
         * Creates a builder with no explicit imports and implicit java.lang enabled.
         */
        private Builder() {
        }

        /**
         * Appends a single-type import for later validation.
         *
         * @param typeName dotted source type name
         * @return this builder
         * @throws NullPointerException if {@code typeName} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder single(@NotNull final String typeName) {
            this.singleTypeImports.add(Objects.requireNonNull(typeName, "typeName"));
            return this;
        }

        /**
         * Appends a package on-demand import for later validation.
         *
         * @param packageName non-empty dotted package name
         * @return this builder
         * @throws NullPointerException if {@code packageName} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder onDemand(@NotNull final String packageName) {
            this.onDemandPackages.add(Objects.requireNonNull(packageName, "packageName"));
            return this;
        }

        /**
         * Appends a member-type on-demand import for later validation.
         *
         * @param typeName non-empty dotted source type name
         * @return this builder
         * @throws NullPointerException if {@code typeName} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder onDemandMembers(@NotNull final String typeName) {
            this.onDemandMemberTypes.add(Objects.requireNonNull(typeName, "typeName"));
            return this;
        }

        /**
         * Replaces the current package; an empty string selects the unnamed package.
         *
         * @param packageName dotted package name or {@code ""}
         * @return this builder
         * @throws NullPointerException if {@code packageName} is {@code null}
         */
        @Contract("_ -> this")
        @NotNull
        public Builder currentPackage(@NotNull final String packageName) {
            this.currentPackage = Objects.requireNonNull(packageName, "packageName");
            return this;
        }

        /**
         * Enables or disables the implicit {@code java.lang} lookup step.
         *
         * @param enabled whether the lookup is enabled
         * @return this builder
         */
        @Contract("_ -> this")
        @NotNull
        public Builder implicitJavaLang(final boolean enabled) {
            this.implicitJavaLang = enabled;
            return this;
        }

        /**
         * Validates names, removes identical duplicates, and creates an immutable snapshot.
         *
         * @return a new import configuration
         * @throws IllegalArgumentException if a dotted name is malformed or two different single imports have the same
         *         simple name
         */
        @Contract("-> new")
        @CheckReturnValue
        @NotNull
        public Imports build() {
            final List<String> singles = distinctValidated(this.singleTypeImports, "single", false);
            final Map<String, String> bySimpleName = new LinkedHashMap<>();
            for (final String typeName : singles) {
                final String simpleName = typeName.substring(typeName.lastIndexOf('.') + 1);
                final String prior = bySimpleName.putIfAbsent(simpleName, typeName);
                if (prior != null && !prior.equals(typeName)) {
                    throw new IllegalArgumentException("single imports for " + bounded(simpleName, 80)
                            + " conflict: " + bounded(prior, 80) + " and " + bounded(typeName, 80));
                }
            }
            final List<String> packages = distinctValidated(this.onDemandPackages, "onDemand", false);
            final List<String> members = distinctValidated(this.onDemandMemberTypes, "onDemandMembers", false);
            if (this.currentPackage != null && !this.currentPackage.isEmpty()) {
                requireDottedName(this.currentPackage, "currentPackage", false);
            }
            return new Imports(singles, packages, members, this.currentPackage, this.implicitJavaLang);
        }

        /**
         * Validates and de-duplicates one declaration-order list.
         *
         * @param names pending names
         * @param method builder method name used in failures
         * @param allowEmpty whether an empty name is legal
         * @return a declaration-order immutable-name list
         */
        @NotNull
        private static List<String> distinctValidated(@NotNull final List<String> names,
                @NotNull final String method,
                final boolean allowEmpty) {
            final LinkedHashSet<String> distinct = new LinkedHashSet<>();
            for (final String name : names) {
                requireDottedName(name, method, allowEmpty);
                distinct.add(name);
            }
            return List.copyOf(distinct);
        }

        /**
         * Validates a dotted sequence of signature identifiers.
         *
         * @param name name to validate
         * @param method builder method name used in failures
         * @param allowEmpty whether an empty name is legal
         * @throws IllegalArgumentException if the name is malformed
         */
        private static void requireDottedName(@NotNull final String name,
                @NotNull final String method,
                final boolean allowEmpty) {
            if (name.isEmpty()) {
                if (allowEmpty) {
                    return;
                }
                throw new IllegalArgumentException(method + " requires a non-empty dotted name");
            }
            final String[] segments = name.split("\\.", -1);
            for (final String segment : segments) {
                if (!SignatureLexer.isIdentifier(segment)) {
                    throw new IllegalArgumentException(method + " has malformed name: " + bounded(name, 160));
                }
            }
        }
    }
}

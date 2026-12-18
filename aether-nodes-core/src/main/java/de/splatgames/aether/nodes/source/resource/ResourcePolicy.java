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

package de.splatgames.aether.nodes.source.resource;

import de.splatgames.aether.nodes.source.load.SourceLoader;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Defines immutable sandbox and decoding policy for a file-system resource resolver.
 *
 * <p>An empty policy denies every file-system path, directory listing and environment variable. Allowed roots are
 * absolute normalized paths retained in insertion order with duplicates removed. An existing root is stored as its
 * real path. A root spelled through a symbolic link therefore grants only the target spelling; requests must use that
 * target spelling because granting the link again resolves to the same target.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sandboxPolicy :
 * final ResourcePolicy policy = ResourcePolicy.builder()
 *         .allowRoot(root)
 *         .symlinks(SymlinkPolicy.NEVER_FOLLOW)
 *         .allowListing(true)
 *         .maxListingEntries(64)
 *         .allowEnvironment(Set.of("HOME"))
 *         .build();
 * return ResourceResolvers.fileSystem(policy);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Listing is disabled by default and scans at most 10,000 directory entries when enabled. The configurable inclusive
 * bound is from 1 through 1,000,000 and counts every scanned entry, including entries later omitted by symbolic-link
 * policy. Environment names use exact case-sensitive equality on every platform. {@link SourceLoader#strict()} supplies
 * the default byte bound and decoding policy.
 *
 * <h2>Thread safety</h2>
 * Policy values are immutable and thread-safe. A {@link Builder} is mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceResolvers#fileSystem(ResourcePolicy)
 * @see SymlinkPolicy
 */
public final class ResourcePolicy {

    /**
     * Default maximum number of entries scanned by one listing.
     */
    private static final int DEFAULT_MAX_LISTING_ENTRIES = 10_000;

    /**
     * Largest accepted listing bound.
     */
    private static final int MAX_LISTING_ENTRIES = 1_000_000;

    /**
     * Shared policy that grants no resource capability.
     */
    @NotNull
    private static final ResourcePolicy DENY_ALL = new ResourcePolicy(
            List.of(), SymlinkPolicy.FOLLOW_WITHIN_ROOTS, false, DEFAULT_MAX_LISTING_ENTRIES,
            Set.of(), SourceLoader.strict());

    /**
     * Absolute normalized roots in first-grant order.
     */
    @NotNull
    private final List<Path> roots;

    /**
     * Symbolic-link rule applied below every root.
     */
    @NotNull
    private final SymlinkPolicy symlinks;

    /**
     * Whether directory listing is granted.
     */
    private final boolean listing;

    /**
     * Inclusive bound on entries scanned by one listing.
     */
    private final int maxListingEntries;

    /**
     * Exact case-sensitive environment names granted to the resolver.
     */
    @NotNull
    private final Set<String> environment;

    /**
     * Byte-loading and decoding policy.
     */
    @NotNull
    private final SourceLoader loader;

    /**
     * Stores independent snapshots of already validated builder settings.
     *
     * @param roots the absolute normalized roots
     * @param symlinks the symbolic-link policy
     * @param listing whether directory listing is allowed
     * @param maxListingEntries the inclusive scanned-entry bound
     * @param environment the allowed environment names
     * @param loader the source loader
     */
    private ResourcePolicy(@NotNull final List<Path> roots, @NotNull final SymlinkPolicy symlinks,
                           final boolean listing, final int maxListingEntries,
                           @NotNull final Set<String> environment, @NotNull final SourceLoader loader) {
        this.roots = List.copyOf(roots);
        this.symlinks = symlinks;
        this.listing = listing;
        this.maxListingEntries = maxListingEntries;
        this.environment = Set.copyOf(environment);
        this.loader = loader;
    }

    /**
     * Returns the shared policy granting no roots, listing or environment names.
     *
     * <p>The defaults are {@link SymlinkPolicy#FOLLOW_WITHIN_ROOTS}, a 10,000-entry listing bound and
     * {@link SourceLoader#strict()}. The value is structurally equal to {@code builder().build()}.
     *
     * @return the shared deny-by-default policy
     */
    @NotNull
    @Contract(pure = true)
    public static ResourcePolicy denyAll() {
        return DENY_ALL;
    }

    /**
     * Creates a mutable builder carrying the deny-by-default settings.
     *
     * @return a new independent builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    @CheckReturnValue
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns allowed roots in first-grant order.
     *
     * @return an unmodifiable snapshot of absolute normalized paths
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Path> roots() {
        return this.roots;
    }

    /**
     * Returns the symbolic-link rule used below allowed roots.
     *
     * @return the symbolic-link policy
     */
    @NotNull
    @Contract(pure = true)
    public SymlinkPolicy symlinks() {
        return this.symlinks;
    }

    /**
     * Reports whether directory listing is granted.
     *
     * @return {@code true} when the resolver may list accepted directories
     */
    @Contract(pure = true)
    public boolean allowsListing() {
        return this.listing;
    }

    /**
     * Returns the inclusive bound on entries scanned by one listing.
     *
     * <p>The bound counts scanned entries rather than accepted entries, keeping work bounded even when policy omits
     * symbolic links.
     *
     * @return the bound in {@code [1, 1000000]}
     */
    @Contract(pure = true)
    public @Range(from = 1, to = 1_000_000) int maxListingEntries() {
        return this.maxListingEntries;
    }

    /**
     * Reports whether an exact case-sensitive environment name is granted.
     *
     * @param name the environment variable name to test
     * @return {@code true} when the name belongs to the allow-list
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public boolean allowsEnvironment(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.environment.contains(name);
    }

    /**
     * Returns the source byte-loading and decoding policy.
     *
     * @return the immutable source loader
     */
    @NotNull
    @Contract(pure = true)
    public SourceLoader loader() {
        return this.loader;
    }

    /**
     * Compares every sandbox and loading setting structurally.
     *
     * @param other the value to compare
     * @return {@code true} when every setting is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof final ResourcePolicy that
                && this.listing == that.listing
                && this.maxListingEntries == that.maxListingEntries
                && this.roots.equals(that.roots)
                && this.symlinks == that.symlinks
                && this.environment.equals(that.environment)
                && this.loader.equals(that.loader);
    }

    /**
     * Returns the structural hash of every setting.
     *
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int result = this.roots.hashCode();
        result = 31 * result + this.symlinks.hashCode();
        result = 31 * result + Boolean.hashCode(this.listing);
        result = 31 * result + this.maxListingEntries;
        result = 31 * result + this.environment.hashCode();
        result = 31 * result + this.loader.hashCode();
        return result;
    }

    /**
     * Returns a bounded deterministic summary of every setting.
     *
     * <p>Environment names are sorted in {@link String#compareTo(String)} order independently of insertion and set
     * iteration order.
     *
     * @return the complete policy summary
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final List<String> names = new ArrayList<>(this.environment);
        names.sort(String::compareTo);
        return "ResourcePolicy[roots=" + this.roots
                + ", symlinks=" + this.symlinks
                + ", listing=" + this.listing
                + ", maxListingEntries=" + this.maxListingEntries
                + ", environment=" + names
                + ", loader=" + this.loader + "]";
    }

    /**
     * Builds immutable resource policies by accumulating roots and environment grants.
     *
     * <p>Methods mutate the builder and return the same instance for chaining. Repeated {@link #build()} calls return
     * independent policies and do not consume the builder. Later builder changes never affect prior policies.
     *
     * <h2>Thread safety</h2>
     * Builders are mutable and confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see ResourcePolicy#builder()
     */
    public static final class Builder {

        /**
         * Absolute normalized roots retained in first-grant order.
         */
        @NotNull
        private final LinkedHashSet<Path> roots = new LinkedHashSet<>();

        /**
         * Exact case-sensitive environment names accumulated from all grants.
         */
        @NotNull
        private final Set<String> environment = new HashSet<>();

        /**
         * Symbolic-link rule for the next built policy.
         */
        @NotNull
        private SymlinkPolicy symlinks = SymlinkPolicy.FOLLOW_WITHIN_ROOTS;

        /**
         * Whether the next built policy permits directory listings.
         */
        private boolean listing;

        /**
         * Inclusive listing bound for the next built policy.
         */
        private int maxListingEntries = DEFAULT_MAX_LISTING_ENTRIES;

        /**
         * Source loader for the next built policy.
         */
        @NotNull
        private SourceLoader loader = SourceLoader.strict();

        /**
         * Creates a builder carrying deny-by-default settings.
         */
        private Builder() {
        }

        /**
         * Adds one allowed absolute root.
         *
         * <p>An existing root is stored as its real path. If real-path lookup fails or the path does not exist, its
         * normalized spelling is stored. Calls accumulate and duplicate normalized roots are ignored.
         *
         * @param root the absolute path to grant
         * @return the same builder
         * @throws NullPointerException if {@code root} is {@code null}
         * @throws IllegalArgumentException if {@code root} is relative or does not use the default file provider
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        @CheckReturnValue
        public Builder allowRoot(@NotNull final Path root) {
            Objects.requireNonNull(root, "root");
            if (!root.isAbsolute()) {
                throw new IllegalArgumentException("root must be absolute: " + root);
            }
            final String scheme = root.getFileSystem().provider().getScheme();
            if (!"file".equals(scheme)) {
                throw new IllegalArgumentException("root does not belong to the default file system: " + scheme);
            }
            Path stored;
            try {
                stored = root.toRealPath();
            } catch (final IOException ignored) {
                stored = root.normalize();
            }
            this.roots.add(stored);
            return this;
        }

        /**
         * Selects symbolic-link handling below every root.
         *
         * @param policy the symbolic-link policy
         * @return the same builder
         * @throws NullPointerException if {@code policy} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        @CheckReturnValue
        public Builder symlinks(@NotNull final SymlinkPolicy policy) {
            this.symlinks = Objects.requireNonNull(policy, "policy");
            return this;
        }

        /**
         * Enables or disables directory listing.
         *
         * @param allow whether directory listing is allowed
         * @return the same builder
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        @CheckReturnValue
        public Builder allowListing(final boolean allow) {
            this.listing = allow;
            return this;
        }

        /**
         * Sets the inclusive number of entries one listing may scan.
         *
         * @param max the bound in {@code [1, 1000000]}
         * @return the same builder
         * @throws IllegalArgumentException if {@code max} is outside {@code [1, 1000000]}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        @CheckReturnValue
        public Builder maxListingEntries(@Range(from = 1, to = 1_000_000) final int max) {
            if (max < 1 || max > MAX_LISTING_ENTRIES) {
                throw new IllegalArgumentException("maxListingEntries must be in [1, 1000000]: " + max);
            }
            this.maxListingEntries = max;
            return this;
        }

        /**
         * Adds exact case-sensitive environment names to the allow-list.
         *
         * <p>Calls union their names. The supplied set is inspected immediately and is never retained.
         *
         * @param names the names to grant
         * @return the same builder
         * @throws NullPointerException if {@code names} or one of its elements is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        @CheckReturnValue
        public Builder allowEnvironment(@NotNull final Set<String> names) {
            Objects.requireNonNull(names, "names");
            final Set<String> copied = Set.copyOf(names);
            this.environment.addAll(copied);
            return this;
        }

        /**
         * Selects byte-loading and decoding policy.
         *
         * @param loader the immutable source loader
         * @return the same builder
         * @throws NullPointerException if {@code loader} is {@code null}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        @CheckReturnValue
        public Builder loader(@NotNull final SourceLoader loader) {
            this.loader = Objects.requireNonNull(loader, "loader");
            return this;
        }

        /**
         * Creates an independent immutable policy from the current settings.
         *
         * @return a new resource policy
         */
        @NotNull
        @Contract(value = "-> new", pure = true)
        @CheckReturnValue
        public ResourcePolicy build() {
            return new ResourcePolicy(new ArrayList<>(this.roots), this.symlinks, this.listing,
                    this.maxListingEntries, new HashSet<>(this.environment), this.loader);
        }
    }
}

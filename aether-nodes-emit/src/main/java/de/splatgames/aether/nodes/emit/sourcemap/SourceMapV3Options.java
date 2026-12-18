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
 * Configures Source Map v3 span resolution and optional JSON fields.
 *
 * <h2>Defaults</h2>
 * The shared default resolves editable display locations, writes registered source-unit names verbatim through
 * {@link PathFormatter#unitName()}, omits {@code sourcesContent} and {@code sourceRoot}, and includes mapping names.
 * Source entries are JSON-escaped but are not URL-encoded; a formatter that needs URL semantics supplies them.
 *
 * <h2>Value semantics and thread safety</h2>
 * Every {@code with} method returns a new immutable instance. The path formatter compares by identity because a
 * functional formatter has no general value identity. Instances are thread-safe when their formatter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMapV3Writer
 */
public final class SourceMapV3Options {

    /**
     * Shared immutable default option set.
     */
    @NotNull
    private static final SourceMapV3Options DEFAULTS = new SourceMapV3Options(
            SpanResolution.DISPLAY, PathFormatter.unitName(), false, null, true);

    /**
     * Span provenance selection.
     */
    @NotNull
    private final SpanResolution resolution;

    /**
     * Formatter for source entries.
     */
    @NotNull
    private final PathFormatter paths;

    /**
     * Whether source contents are embedded.
     */
    private final boolean sourcesContent;

    /**
     * Optional source root copied into the JSON.
     */
    @Nullable
    private final String sourceRoot;

    /**
     * Whether symbol names are emitted.
     */
    private final boolean names;

    /**
     * Creates one immutable option value.
     *
     * @param resolution the source location selection
     * @param paths the source-entry formatter
     * @param sourcesContent whether source contents are embedded
     * @param sourceRoot the optional source root
     * @param names whether symbol names are emitted
     */
    private SourceMapV3Options(@NotNull final SpanResolution resolution, @NotNull final PathFormatter paths,
                               final boolean sourcesContent, @Nullable final String sourceRoot, final boolean names) {
        this.resolution = resolution;
        this.paths = paths;
        this.sourcesContent = sourcesContent;
        this.sourceRoot = sourceRoot;
        this.names = names;
    }

    /**
     * Returns the shared default option set.
     *
     * @return display resolution, unit names, no embedded content or root, and names enabled
     */
    @NotNull
    @Contract(pure = true)
    public static SourceMapV3Options defaults() {
        return DEFAULTS;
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
    public SourceMapV3Options withResolution(@NotNull final SpanResolution resolution) {
        return new SourceMapV3Options(
                Objects.requireNonNull(resolution, "resolution"),
                this.paths,
                this.sourcesContent,
                this.sourceRoot,
                this.names);
    }

    /**
     * Returns options with a different source-entry formatter.
     *
     * @param formatter the non-I/O formatter used once per source entry
     * @return a new immutable option value
     * @throws NullPointerException if {@code formatter} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceMapV3Options withPaths(@NotNull final PathFormatter formatter) {
        return new SourceMapV3Options(
                this.resolution,
                Objects.requireNonNull(formatter, "formatter"),
                this.sourcesContent,
                this.sourceRoot,
                this.names);
    }

    /**
     * Returns options that include or omit the aligned {@code sourcesContent} array.
     *
     * @param include whether to embed complete source-unit text
     * @return a new immutable option value
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceMapV3Options withSourcesContent(final boolean include) {
        return new SourceMapV3Options(this.resolution, this.paths, include, this.sourceRoot, this.names);
    }

    /**
     * Returns options with an optional source root copied verbatim into the JSON.
     *
     * @param root the source root, or {@code null} to omit the field
     * @return a new immutable option value
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceMapV3Options withSourceRoot(@Nullable final String root) {
        return new SourceMapV3Options(this.resolution, this.paths, this.sourcesContent, root, this.names);
    }

    /**
     * Returns options that include or suppress symbol-name fields in mapping segments.
     *
     * @param include whether names are encoded and listed
     * @return a new immutable option value
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_ -> new", pure = true)
    public SourceMapV3Options withNames(final boolean include) {
        return new SourceMapV3Options(this.resolution, this.paths, this.sourcesContent, this.sourceRoot, include);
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
     * Returns the source-entry formatter.
     *
     * @return the formatter retained by identity
     */
    @NotNull
    @Contract(pure = true)
    public PathFormatter paths() {
        return this.paths;
    }

    /**
     * Reports whether complete source text is embedded.
     *
     * @return {@code true} when {@code sourcesContent} is written
     */
    @Contract(pure = true)
    public boolean sourcesContent() {
        return this.sourcesContent;
    }

    /**
     * Returns the optional source root.
     *
     * @return the exact configured root, or {@code null} when the JSON field is omitted
     */
    @Nullable
    @Contract(pure = true)
    public String sourceRoot() {
        return this.sourceRoot;
    }

    /**
     * Reports whether symbol names are exported.
     *
     * @return {@code true} when named segments receive a fifth field
     */
    @Contract(pure = true)
    public boolean names() {
        return this.names;
    }

    /**
     * Compares scalar values and the formatter by identity.
     *
     * @param other the object to compare
     * @return {@code true} when every scalar is equal and both instances retain the same formatter
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final SourceMapV3Options options
                && this.sourcesContent == options.sourcesContent
                && this.names == options.names
                && this.resolution == options.resolution
                && this.paths == options.paths
                && Objects.equals(this.sourceRoot, options.sourceRoot));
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
        int result = this.resolution.name().hashCode();
        result = 31 * result + Boolean.hashCode(this.sourcesContent);
        result = 31 * result + Objects.hashCode(this.sourceRoot);
        return 31 * result + Boolean.hashCode(this.names);
    }

    /**
     * Returns a bounded summary that does not invoke a custom formatter.
     *
     * @return all scalar options and whether the formatter is the supplied unit-name formatter
     */
    @NotNull
    @Override
    @Contract(pure = true)
    @SuppressWarnings("ReferenceEquality")
    public String toString() {
        final String pathKind = this.paths == PathFormatter.unitName() ? "unitName" : "custom";
        final String rootKind = this.sourceRoot == null ? "null" : "set";
        return "SourceMapV3Options[resolution=" + this.resolution
                + ", paths=" + pathKind
                + ", sourcesContent=" + this.sourcesContent
                + ", sourceRoot=" + rootKind
                + ", names=" + this.names + "]";
    }
}

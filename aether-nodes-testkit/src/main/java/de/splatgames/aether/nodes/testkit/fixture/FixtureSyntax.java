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

package de.splatgames.aether.nodes.testkit.fixture;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Selects the markers used to parse annotated fixture text.
 *
 * <p>Values are immutable. Copy methods validate the complete marker set, preventing ambiguous file headers and cursor
 * markers. The default syntax uses {@code //- } headers, {@code $0} cursors, no annotation prefix and {@code /main}
 * for content before the first header.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Fixture#parse(String, FixtureSyntax)
 */
public final class FixtureSyntax {

    /**
     * Default marker introducing a virtual-file header at column zero.
     */
    public static final String DEFAULT_FILE_HEADER = "//- ";

    /**
     * Default source marker removed while recording a cursor position.
     */
    public static final String DEFAULT_CURSOR = "$0";

    /**
     * Default path assigned to source text before any virtual-file header.
     */
    public static final String DEFAULT_FILE = "/main";

    /**
     * Shared immutable default syntax.
     */
    private static final FixtureSyntax DEFAULTS = new FixtureSyntax(
            DEFAULT_FILE_HEADER,
            "",
            DEFAULT_CURSOR,
            DEFAULT_FILE);

    /**
     * Marker introducing a virtual-file header.
     */
    private final String fileHeader;

    /**
     * Optional prefix required before annotation markers.
     */
    private final String annotationPrefix;

    /**
     * Marker removed from source text to record cursor positions.
     */
    private final String cursor;

    /**
     * Path used for content before the first header.
     */
    private final String defaultFile;

    /**
     * Validates and stores one complete syntax.
     *
     * @param fileHeader marker introducing a virtual-file header
     * @param annotationPrefix optional annotation-line prefix
     * @param cursor source cursor marker
     * @param defaultFile path for content before the first header
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if a marker is empty, contains a line break, is ambiguous, or the default path
     *                                  contains whitespace
     */
    private FixtureSyntax(@NotNull final String fileHeader,
            @NotNull final String annotationPrefix,
            @NotNull final String cursor,
            @NotNull final String defaultFile) {
        this.fileHeader = requireMarker(fileHeader, "fileHeader", false);
        this.annotationPrefix = requireMarker(annotationPrefix, "annotationPrefix", true);
        this.cursor = requireMarker(cursor, "cursor", false);
        this.defaultFile = requireDefaultFile(defaultFile);
        if (this.fileHeader.equals(this.cursor)) {
            throw new IllegalArgumentException("fileHeader and cursor must differ: " + this.fileHeader);
        }
        if (this.cursor.startsWith("^") || this.cursor.startsWith("~")) {
            throw new IllegalArgumentException("cursor must not start with '^' or '~': " + this.cursor);
        }
    }

    /**
     * Returns the shared default marker set.
     *
     * @return immutable default syntax
     */
    @NotNull
    @Contract(pure = true)
    public static FixtureSyntax defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the column-zero marker introducing a virtual-file header.
     *
     * @return non-empty marker without line breaks
     */
    @NotNull
    @Contract(pure = true)
    public String fileHeader() {
        return this.fileHeader;
    }

    /**
     * Returns the optional prefix required before annotation markers.
     *
     * @return prefix without line breaks, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public String annotationPrefix() {
        return this.annotationPrefix;
    }

    /**
     * Returns the marker removed from source text to record cursor positions.
     *
     * @return non-empty unambiguous cursor marker
     */
    @NotNull
    @Contract(pure = true)
    public String cursor() {
        return this.cursor;
    }

    /**
     * Returns the path assigned to content before the first header.
     *
     * @return non-empty path without whitespace
     */
    @NotNull
    @Contract(pure = true)
    public String defaultFile() {
        return this.defaultFile;
    }

    /**
     * Returns a copy using a different file-header marker.
     *
     * @param marker non-empty marker without line breaks and distinct from the cursor marker
     * @return a new validated syntax
     * @throws NullPointerException if {@code marker} is {@code null}
     * @throws IllegalArgumentException if {@code marker} is empty, contains a line break or equals the cursor marker
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public FixtureSyntax withFileHeader(@NotNull final String marker) {
        Objects.requireNonNull(marker, "marker");
        return new FixtureSyntax(marker, this.annotationPrefix, this.cursor, this.defaultFile);
    }

    /**
     * Returns a copy requiring a different prefix before annotation markers.
     *
     * @param prefix prefix without line breaks, possibly empty
     * @return a new validated syntax
     * @throws NullPointerException if {@code prefix} is {@code null}
     * @throws IllegalArgumentException if {@code prefix} contains a line break
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public FixtureSyntax withAnnotationPrefix(@NotNull final String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        return new FixtureSyntax(this.fileHeader, prefix, this.cursor, this.defaultFile);
    }

    /**
     * Returns a copy using a different source cursor marker.
     *
     * @param marker non-empty marker without line breaks, distinct from the file header and not starting with
     *               {@code '^'} or {@code '~'}
     * @return a new validated syntax
     * @throws NullPointerException if {@code marker} is {@code null}
     * @throws IllegalArgumentException if {@code marker} violates the marker constraints
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public FixtureSyntax withCursor(@NotNull final String marker) {
        Objects.requireNonNull(marker, "marker");
        return new FixtureSyntax(this.fileHeader, this.annotationPrefix, marker, this.defaultFile);
    }

    /**
     * Returns a copy assigning unheaded content to another path.
     *
     * @param path non-empty path without whitespace or line breaks
     * @return a new validated syntax
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is empty or contains whitespace
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public FixtureSyntax withDefaultFile(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return new FixtureSyntax(this.fileHeader, this.annotationPrefix, this.cursor, path);
    }

    /**
     * Compares all four syntax values.
     *
     * @param other candidate value
     * @return {@code true} when every marker and the default path are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final FixtureSyntax syntax)) {
            return false;
        }
        return this.fileHeader.equals(syntax.fileHeader)
                && this.annotationPrefix.equals(syntax.annotationPrefix)
                && this.cursor.equals(syntax.cursor)
                && this.defaultFile.equals(syntax.defaultFile);
    }

    /**
     * Hashes all four syntax values.
     *
     * @return value hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return Objects.hash(this.fileHeader, this.annotationPrefix, this.cursor, this.defaultFile);
    }

    /**
     * Renders all marker values without fixture contents.
     *
     * @return bounded marker-set rendering
     */
    @Override
    @NotNull
    @Contract(pure = true)
    public String toString() {
        return "FixtureSyntax[fileHeader=" + this.fileHeader
                + ", annotationPrefix=" + this.annotationPrefix
                + ", cursor=" + this.cursor
                + ", defaultFile=" + this.defaultFile + ']';
    }

    /**
     * Validates a marker shared by parsing operations.
     *
     * @param value marker value
     * @param name parameter name for failures
     * @param emptyAllowed whether an empty marker is accepted
     * @return the validated marker
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the marker is empty when prohibited or contains a line break
     */
    @NotNull
    private static String requireMarker(@NotNull final String value,
            @NotNull final String name,
            final boolean emptyAllowed) {
        Objects.requireNonNull(value, name);
        if (!emptyAllowed && value.isEmpty()) {
            throw new IllegalArgumentException(name + " must not be empty: " + value);
        }
        if (value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException(name + " must not contain a line break: " + value);
        }
        return value;
    }

    /**
     * Validates the path assigned to unheaded source text.
     *
     * @param path proposed default path
     * @return the validated path
     * @throws NullPointerException if {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is empty or contains whitespace
     */
    @NotNull
    private static String requireDefaultFile(@NotNull final String path) {
        Objects.requireNonNull(path, "defaultFile");
        if (path.isEmpty()) {
            throw new IllegalArgumentException("defaultFile must not be empty: " + path);
        }
        for (int index = 0; index < path.length(); index++) {
            if (Character.isWhitespace(path.charAt(index))) {
                throw new IllegalArgumentException("defaultFile must not contain whitespace: " + path);
            }
        }
        return path;
    }
}

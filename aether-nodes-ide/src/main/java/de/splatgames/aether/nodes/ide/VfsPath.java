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

package de.splatgames.aether.nodes.ide;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies one canonical path in an analysis host's virtual file system.
 *
 * <p>A path is the verbatim canonical spelling of a {@link ResourceId}. The value is not case folded, percent decoded
 * or otherwise normalized. Language-server adapters are responsible for canonicalizing external identifiers before
 * they create a path. Line terminators are rejected so paths remain safe in one-line diagnostics.
 *
 * <h2>Parts</h2>
 * The file name is the suffix after the final slash, or the suffix after the scheme colon for opaque resources. The
 * extension is the suffix after the final non-leading dot in that file name.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=vfsPathParts :
 * final VfsPath path = VfsPath.of("mem:///dir/a.tar.gz");
 * return List.of(path.fileName(), path.extension());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Ordering and thread safety</h2>
 * Natural order compares the canonical spellings by UTF-16 code unit. Instances are immutable and thread-safe.
 *
 * @param value the non-empty canonical {@code scheme:rest} spelling
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResourceId
 */
public record VfsPath(@NotNull String value) implements Comparable<VfsPath> {

    /**
     * Validates the canonical path spelling.
     *
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is empty, contains a line terminator or is not a resource id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VfsPath {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty()) {
            throw new IllegalArgumentException("a VFS path must not be empty");
        }
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '\n' || character == '\r') {
                throw new IllegalArgumentException("a VFS path must not contain a line break at index " + index);
            }
        }
        try {
            ResourceId.parse(value);
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("invalid VFS path " + value + ": " + exception.getMessage(), exception);
        }
    }

    /**
     * Creates a path from a canonical resource spelling.
     *
     * @param value the non-empty canonical {@code scheme:rest} spelling
     * @return a new validated path
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is not a valid path spelling
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static VfsPath of(@NotNull final String value) {
        return new VfsPath(value);
    }

    /**
     * Creates a path from a canonical resource identity.
     *
     * @param resource the resource identity to copy
     * @return a new path containing {@link ResourceId#canonical()}
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static VfsPath of(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        return new VfsPath(resource.canonical());
    }

    /**
     * Parses the path spelling as a resource identity.
     *
     * @return a new resource identity with the same canonical spelling
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public ResourceId resource() {
        return ResourceId.parse(this.value);
    }

    /**
     * Returns the final path segment or opaque resource name.
     *
     * @return the possibly empty suffix after the final slash, or after the scheme colon when no slash exists
     */
    @NotNull
    @Contract(pure = true)
    public String fileName() {
        final int slash = this.value.lastIndexOf('/');
        if (slash >= 0) {
            return this.value.substring(slash + 1);
        }
        return this.value.substring(this.value.indexOf(':') + 1);
    }

    /**
     * Returns the final file-name extension without its dot.
     *
     * @return the suffix after the final non-leading dot, or an empty string when no extension exists
     */
    @NotNull
    @Contract(pure = true)
    public String extension() {
        final String name = this.fileName();
        final int dot = name.lastIndexOf('.');
        return dot > 0 && dot + 1 < name.length() ? name.substring(dot + 1) : "";
    }

    /**
     * Orders paths by their verbatim canonical spelling.
     *
     * @param other the path to compare with
     * @return the result of comparing both spellings by UTF-16 code unit
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final VfsPath other) {
        Objects.requireNonNull(other, "other");
        return this.value.compareTo(other.value);
    }

    /**
     * Returns the canonical path spelling.
     *
     * @return {@link #value()} without decoration
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return this.value;
    }
}

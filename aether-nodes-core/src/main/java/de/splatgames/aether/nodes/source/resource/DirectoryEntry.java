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

import de.splatgames.aether.nodes.source.ResourceId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Describes one immediate entry in a resolved directory listing.
 *
 * <p>{@link #name()} is the entry's own name inside the listed directory and never contains a slash. The canonical
 * {@link #resource()} may name a different path when the entry is a symbolic link resolved to its target.
 * {@link #directory()} follows the resolver's configured {@link SymlinkPolicy}.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param name the non-empty entry name inside the listed directory
 * @param resource the canonical resource identity accepted by the resolver
 * @param directory whether the resolved entry is a directory
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ListingResult.Listed
 */
public record DirectoryEntry(@NotNull String name, @NotNull ResourceId resource, boolean directory) {

    /**
     * Validates the entry name and canonical identity.
     *
     * @throws NullPointerException if {@code name} or {@code resource} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty or contains {@code '/'}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DirectoryEntry {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(resource, "resource");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        if (name.indexOf('/') >= 0) {
            throw new IllegalArgumentException("name must not contain '/': " + name);
        }
    }
}

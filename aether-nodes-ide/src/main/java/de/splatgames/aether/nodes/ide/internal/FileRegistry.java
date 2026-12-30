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

package de.splatgames.aether.nodes.ide.internal;

import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.VfsPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Assigns dense host-lifetime file identifiers and provides lock-free lookups in both directions.
 *
 * <p>Only first assignment takes the private lock. Both maps are populated before the assignment is published to the
 * path map, so a caller that observes an id can immediately resolve it back to its path.
 *
 * <h2>Thread safety</h2>
 * All methods are thread-safe. Identifiers are assigned atomically and never removed or reused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FileRegistry {

    /**
     * Serializes first assignment and the dense index calculation.
     */
    @NotNull
    private final Object assignmentLock = new Object();

    /**
     * Published path-to-id assignments.
     */
    @NotNull
    private final ConcurrentHashMap<VfsPath, FileId> byPath = new ConcurrentHashMap<>();

    /**
     * Reverse assignments installed before their path mapping is published.
     */
    @NotNull
    private final ConcurrentHashMap<FileId, VfsPath> byId = new ConcurrentHashMap<>();

    /**
     * Creates an empty host-lifetime registry.
     */
    public FileRegistry() {
    }

    /**
     * Returns the existing id or atomically assigns the next dense id.
     *
     * @param path the canonical path to register
     * @return the stable host-lifetime id
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    public FileId assign(@NotNull final VfsPath path) {
        Objects.requireNonNull(path, "path");
        final FileId existing = this.byPath.get(path);
        if (existing != null) {
            return existing;
        }
        synchronized (this.assignmentLock) {
            final FileId underLock = this.byPath.get(path);
            if (underLock != null) {
                return underLock;
            }
            final FileId assigned = new FileId(this.byPath.size());
            this.byId.put(assigned, path);
            this.byPath.put(path, assigned);
            return assigned;
        }
    }

    /**
     * Finds an id without assigning one.
     *
     * @param path the canonical path to look up
     * @return the assigned id, or {@code null} when the host has never seen the path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public FileId find(@NotNull final VfsPath path) {
        return this.byPath.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Lists every id assigned so far.
     *
     * @return the ids in no particular order; a later assignment is not added
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    public Set<FileId> files() {
        return Set.copyOf(this.byId.keySet());
    }

    /**
     * Finds the path assigned to an id.
     *
     * @param file the host-local id to look up
     * @return the canonical path, or {@code null} when the id was not assigned by this registry
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Nullable
    public VfsPath path(@NotNull final FileId file) {
        return this.byId.get(Objects.requireNonNull(file, "file"));
    }
}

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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.driver.cache.Digest;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Records deterministic fingerprints of file operations and exact environment answers for one compile job.
 *
 * <p>The first value for a stable operation name wins because a resource snapshot guarantees identical later answers.
 * The recorder is confined to one job thread and snapshots its maps before publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InputRecorder {

    /**
     * File-operation fingerprints by stable operation spelling.
     */
    @NotNull
    private final SortedMap<String, Digest> files = new TreeMap<>();

    /**
     * Environment answers, including explicit absent values.
     */
    @NotNull
    private final SortedMap<String, @Nullable String> environment = new TreeMap<>();

    /**
     * Creates an empty recorder.
     */
    InputRecorder() {
    }

    /**
     * Records the first fingerprint under an operation name.
     *
     * @param name stable non-empty operation name
     * @param digest answer fingerprint
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    void file(@NotNull final String name, @NotNull final Digest digest) {
        requireName(name);
        this.files.putIfAbsent(name, Objects.requireNonNull(digest, "digest"));
    }

    /**
     * Records the first environment answer under a name.
     *
     * @param name non-empty environment variable name
     * @param value configured value, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    void environment(@NotNull final String name, @Nullable final String value) {
        requireName(name);
        if (!this.environment.containsKey(name)) {
            this.environment.put(name, value);
        }
    }

    /**
     * Reports whether this job recorded one file operation.
     *
     * @param name stable non-empty operation name
     * @return whether a fingerprint was recorded under {@code name}
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    boolean hasFile(@NotNull final String name) {
        requireName(name);
        return this.files.containsKey(name);
    }

    /**
     * Returns immutable file-operation fingerprints.
     *
     * @return sorted snapshot
     */
    @NotNull
    @Unmodifiable
    SortedMap<String, Digest> files() {
        return Collections.unmodifiableSortedMap(new TreeMap<>(this.files));
    }

    /**
     * Returns immutable environment answers.
     *
     * @return sorted snapshot retaining absent values
     */
    @NotNull
    @Unmodifiable
    SortedMap<String, @Nullable String> environment() {
        return Collections.unmodifiableSortedMap(new TreeMap<>(this.environment));
    }

    /**
     * Rejects an absent or empty operation name.
     *
     * @param name candidate name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    private static void requireName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("recorded input name must not be empty");
        }
    }
}

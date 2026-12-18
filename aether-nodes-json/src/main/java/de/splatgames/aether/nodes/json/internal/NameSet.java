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

package de.splatgames.aether.nodes.json.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Tracks decoded member names for one open JSON object.
 *
 * <p>Up to eight names use a small linear array. The ninth insertion promotes the contents once to a hash set, avoiding
 * a set allocation for ordinary protocol objects while retaining expected constant-time lookup for larger objects.
 * Instances are mutable and confined to one reader or writer thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class NameSet {

    /**
     * Maximum number of names retained before promotion.
     */
    private static final int LINEAR_CAPACITY = 8;

    /**
     * Small-object storage retained for reuse after {@link #clear()}.
     */
    private final String[] linear = new String[LINEAR_CAPACITY];

    /**
     * Number of names in linear storage before promotion.
     */
    private int size;

    /**
     * Large-object storage, or {@code null} until promotion.
     */
    private Set<String> hashed;

    /**
     * Creates an empty name set.
     */
    public NameSet() {
    }

    /**
     * Adds a decoded name when it has not occurred before.
     *
     * @param name the decoded JSON member name
     * @return {@code true} when the name was added, or {@code false} when it was already present
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean add(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (this.hashed != null) {
            return this.hashed.add(name);
        }
        for (int index = 0; index < this.size; index++) {
            if (this.linear[index].equals(name)) {
                return false;
            }
        }
        if (this.size < LINEAR_CAPACITY) {
            this.linear[this.size++] = name;
            return true;
        }
        this.hashed = new HashSet<>(16);
        this.hashed.addAll(Arrays.asList(this.linear));
        return this.hashed.add(name);
    }

    /**
     * Removes every retained name so the instance can be reused for another object.
     */
    public void clear() {
        Arrays.fill(this.linear, 0, this.size, null);
        this.size = 0;
        this.hashed = null;
    }
}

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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Locates one UTF-16 offset in a host file.
 *
 * <p>The value does not validate the offset against file text. Its {@link FileId} is meaningful only in the host that
 * assigned it, and the offset is interpreted against the file text of the analysis revision that returned it.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param file the host-local file identity
 * @param offset the non-negative UTF-16 offset
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileRange
 */
public record FilePosition(@NotNull FileId file,
                           @Range(from = 0, to = Integer.MAX_VALUE) int offset) {

    /**
     * Validates the file and offset.
     *
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FilePosition {
        Objects.requireNonNull(file, "file");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be non-negative: " + offset);
        }
    }

    /**
     * Compares the file and offset component by component.
     *
     * @param object the value to compare
     * @return {@code true} when both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof FilePosition other
                && this.file.equals(other.file)
                && this.offset == other.offset);
    }

    /**
     * Mixes the file index and offset to distribute nearby positions.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return this.file.index() * 0x9E3779B1 + this.offset;
    }
}

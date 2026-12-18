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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Locates one half-open UTF-16 range in a host file.
 *
 * <p>The value does not validate the range against file text. Its {@link FileId} is meaningful only in the host that
 * assigned it, and its offsets are interpreted against the file text of the analysis revision that returned it.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param file the host-local file identity
 * @param range the half-open UTF-16 range in that file
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FilePosition
 */
public record FileRange(@NotNull FileId file, @NotNull TextRange range) {

    /**
     * Validates that both components are present.
     *
     * @throws NullPointerException if {@code file} or {@code range} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FileRange {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(range, "range");
    }

    /**
     * Compares the file and range component by component.
     *
     * @param object the value to compare
     * @return {@code true} when both components are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof FileRange other
                && this.file.equals(other.file)
                && this.range.equals(other.range));
    }

    /**
     * Mixes the file index and both endpoints to distribute ranges that share nearby offsets.
     *
     * @return a deterministic component hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        return (this.file.index() * 0x9E3779B1 + this.range.start()) * 0x85EBCA6B + this.range.end();
    }

    /**
     * Returns a bounded description using the numeric file index and half-open range.
     *
     * @return a description such as {@code FileRange[file=3, range=[2, 5)]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        return "FileRange[file=" + this.file.index() + ", range=[" + this.range.start() + ", "
                + this.range.end() + ")]";
    }
}

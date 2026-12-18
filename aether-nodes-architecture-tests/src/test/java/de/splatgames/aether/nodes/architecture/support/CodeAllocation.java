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

package de.splatgames.aether.nodes.architecture.support;

import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Assigns one diagnostic-code enum to a module and ascending numeric sub-ranges.
 *
 * <p>Ranges are inclusive, non-empty and pairwise disjoint. Values are defensively copied, immutable and thread-safe.
 *
 * @param binaryName fully qualified binary name of the top-level enum
 * @param module artifact id of the module that declares the enum
 * @param ranges ascending, disjoint numeric sub-ranges allocated to the enum
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CodeAllocations
 */
public record CodeAllocation(@NotNull String binaryName, @NotNull String module,
                             @NotNull @Unmodifiable List<CodeRange> ranges) {

    /**
     * Validates non-null components and a non-empty ascending range sequence.
     *
     * @throws NullPointerException if a component or range element is {@code null}
     * @throws IllegalArgumentException if no range is supplied or ranges overlap or descend
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CodeAllocation {
        Objects.requireNonNull(binaryName, "binaryName");
        Objects.requireNonNull(module, "module");
        ranges = List.copyOf(Objects.requireNonNull(ranges, "ranges"));
        if (ranges.isEmpty()) {
            throw new IllegalArgumentException("no ranges for " + binaryName);
        }
        for (int index = 1; index < ranges.size(); index++) {
            if (ranges.get(index).first() <= ranges.get(index - 1).last()) {
                throw new IllegalArgumentException("ranges of " + binaryName + " must be ascending and disjoint");
            }
        }
    }

    /**
     * Returns the binary tail after the final package separator.
     *
     * @return enum simple name, or the complete binary name when it has no package separator
     */
    @NotNull
    @Contract(pure = true)
    public String simpleName() {
        return this.binaryName.substring(this.binaryName.lastIndexOf('.') + 1);
    }

    /**
     * Returns the package portion before the final binary-name separator.
     *
     * @return package name, or empty text when the binary name has no package separator
     */
    @NotNull
    @Contract(pure = true)
    public String packageName() {
        final int separator = this.binaryName.lastIndexOf('.');
        return separator < 0 ? "" : this.binaryName.substring(0, separator);
    }

    /**
     * Reports whether any allocated range contains a numeric suffix.
     *
     * @param number numeric suffix to test
     * @return {@code true} when one inclusive range contains {@code number}
     */
    @Contract(pure = true)
    public boolean contains(final int number) {
        for (final CodeRange range : this.ranges) {
            if (range.contains(number)) {
                return true;
            }
        }
        return false;
    }
}

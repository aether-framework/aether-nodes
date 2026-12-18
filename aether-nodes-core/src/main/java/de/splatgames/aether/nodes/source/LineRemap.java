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

package de.splatgames.aether.nodes.source;

import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Describes a presentation-only line and file-name remapping directive.
 *
 * <p>{@link #offset()} is the UTF-16 offset of the directive that introduced the remap. The physical line containing
 * the offset precedes {@link #presentedLine()}, so the following physical line receives that one-based presented line.
 * A {@code null} {@link #presentedName()} retains the source unit's display name. Remaps affect only
 * {@link SourceMap#presumedPosition(SourceId, int, ColumnUnit)} and never provenance location queries.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param offset the non-negative UTF-16 offset of the directive
 * @param presentedLine the positive one-based line assigned to the following physical line
 * @param presentedName the presented file name, or {@code null} to retain the unit name
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap#setLineRemaps(SourceId, java.util.List)
 * @see PresumedPosition
 */
public record LineRemap(@Range(from = 0, to = Integer.MAX_VALUE) int offset,
                        @Range(from = 1, to = Integer.MAX_VALUE) int presentedLine,
                        @Nullable String presentedName) {

    /**
     * Validates the physical offset and one-based presented line.
     *
     * @throws IllegalArgumentException if {@code offset} is negative or {@code presentedLine} is less than one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LineRemap {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (presentedLine < 1) {
            throw new IllegalArgumentException("presentedLine must be positive: " + presentedLine);
        }
    }
}

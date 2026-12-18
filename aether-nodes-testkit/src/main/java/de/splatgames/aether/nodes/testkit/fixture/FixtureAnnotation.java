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

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.Set;

/**
 * Describes one parsed fixture annotation and its target in stripped file text.
 *
 * <p>A severity annotation uses one of seven lower-case severity tags and may carry a code. A feature annotation uses
 * any valid non-severity tag and never carries a code. A {@code ~?} annotation has a {@code null} range. Offsets use
 * UTF-16 code units and the range is half-open.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param path path of the file that owns the annotation
 * @param range target in stripped file text, or {@code null} for an unlocated annotation
 * @param fixtureLine one-based physical line in the original fixture
 * @param tag annotation identifier without brackets or a trailing colon
 * @param code bracket content of a severity annotation, or {@code null}
 * @param payload remaining annotation text with trailing whitespace removed
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FixtureFile#annotations()
 */
public record FixtureAnnotation(@NotNull String path,
        @Nullable TextRange range,
        @Range(from = 1, to = Integer.MAX_VALUE) int fixtureLine,
        @NotNull String tag,
        @Nullable String code,
        @NotNull String payload) {

    /**
     * Exact lower-case tags recognized as severity annotations.
     */
    private static final Set<String> SEVERITIES = Set.of(
            "error",
            "warning",
            "bug",
            "info",
            "hint",
            "note",
            "help");

    /**
     * Validates required components and the one-based fixture line.
     *
     * @throws NullPointerException if {@code path}, {@code tag} or {@code payload} is {@code null}
     * @throws IllegalArgumentException if {@code fixtureLine} is less than one or {@code tag} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FixtureAnnotation {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(tag, "tag");
        Objects.requireNonNull(payload, "payload");
        if (fixtureLine < 1) {
            throw new IllegalArgumentException("fixtureLine must be at least 1: " + fixtureLine);
        }
        if (tag.isBlank()) {
            throw new IllegalArgumentException("tag must not be blank");
        }
    }

    /**
     * Reports whether the tag is an exact lower-case severity name.
     *
     * @return {@code true} for {@code error}, {@code warning}, {@code bug}, {@code info}, {@code hint}, {@code note}
     *         or {@code help}
     */
    @Contract(pure = true)
    public boolean isSeverity() {
        return SEVERITIES.contains(this.tag);
    }
}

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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Matches one normalized expected-location shape against one resolved actual location.
 *
 * <p>The sealed variants separate unrestricted, line, raw-offset and rendered-coordinate rules so callers cannot
 * accidentally apply fixture-only single-caret looseness to parsed caret annotations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
sealed interface LocationRule {

    /**
     * Tests one already resolved location.
     *
     * @param actual resolved location
     * @return {@code true} when the rule accepts it
     * @throws NullPointerException if {@code actual} is {@code null}
     */
    boolean matches(@NotNull final ActualDiagnostic.Location actual);

    /**
     * Accepts every actual location, including absent and invalid locations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record AnyLocation() implements LocationRule {

        /**
         * Accepts the supplied location unconditionally.
         *
         * @param actual resolved location
         * @return always {@code true}
         * @throws NullPointerException if {@code actual} is {@code null}
         */
        @Override
        public boolean matches(@NotNull final ActualDiagnostic.Location actual) {
            Objects.requireNonNull(actual, "actual");
            return true;
        }
    }

    /**
     * Accepts located diagnostics beginning on one line in any allowed source unit.
     *
     * @param units source units owned by the expected file
     * @param line one-based start line
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record OnLine(@NotNull List<SourceId> units, int line) implements LocationRule {

        /**
         * Freezes units and validates the one-based line.
         *
         * @throws NullPointerException if {@code units} or an element is {@code null}
         * @throws IllegalArgumentException if {@code line} is less than one
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OnLine {
            units = List.copyOf(Objects.requireNonNull(units, "units"));
            if (line < 1) {
                throw new IllegalArgumentException("line must be at least 1: " + line);
            }
        }

        /**
         * Matches a located start line in an allowed unit.
         *
         * @param actual resolved location
         * @return whether unit and start line match
         * @throws NullPointerException if {@code actual} is {@code null}
         */
        @Override
        public boolean matches(@NotNull final ActualDiagnostic.Location actual) {
            Objects.requireNonNull(actual, "actual");
            return actual.placement() == ActualDiagnostic.Placement.LOCATED
                    && this.units.contains(actual.display().unit())
                    && actual.startLine() == this.line;
        }
    }

    /**
     * Accepts an exact raw UTF-16 range in any allowed unit, optionally also its empty start.
     *
     * @param units source units owned by the expected file
     * @param start inclusive expected UTF-16 offset
     * @param end exclusive expected UTF-16 offset
     * @param allowsEmptyAtStart whether a one-caret fixture range also accepts {@code [start, start)}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record AtOffsets(@NotNull List<SourceId> units, int start, int end,
                     boolean allowsEmptyAtStart) implements LocationRule {

        /**
         * Freezes units and validates the range.
         *
         * @throws NullPointerException if {@code units} or an element is {@code null}
         * @throws IllegalArgumentException if {@code 0 <= start <= end} does not hold
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AtOffsets {
            units = List.copyOf(Objects.requireNonNull(units, "units"));
            if (start < 0 || end < start) {
                throw new IllegalArgumentException("invalid expected offsets " + start + ".." + end);
            }
        }

        /**
         * Matches an exact located range or the fixture-only empty alternative.
         *
         * @param actual resolved location
         * @return whether unit and offsets match
         * @throws NullPointerException if {@code actual} is {@code null}
         */
        @Override
        public boolean matches(@NotNull final ActualDiagnostic.Location actual) {
            Objects.requireNonNull(actual, "actual");
            if (actual.placement() != ActualDiagnostic.Placement.LOCATED
                    || !this.units.contains(actual.display().unit())
                    || actual.display().start() != this.start) {
                return false;
            }
            return actual.display().end() == this.end
                    || (this.allowsEmptyAtStart && actual.display().end() == this.start);
        }
    }

    /**
     * Accepts one exact rendered code-point range in any allowed source unit.
     *
     * @param units source units owned by the expected file
     * @param line one-based start line
     * @param startColumn one-based start code-point column
     * @param endLine one-based end line
     * @param endColumn one-based exclusive end code-point column
     * @param requiresEmptyAnchor whether the actual display span must be empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record AtLine(@NotNull List<SourceId> units, int line, int startColumn,
                  int endLine, int endColumn, boolean requiresEmptyAnchor) implements LocationRule {

        /**
         * Creates an exact coordinate rule without an actual-anchor emptiness constraint.
         *
         * @param units source units owned by the expected file
         * @param line one-based start line
         * @param startColumn one-based start code-point column
         * @param endLine one-based end line
         * @param endColumn one-based exclusive end code-point column
         */
        AtLine(@NotNull final List<SourceId> units, final int line, final int startColumn,
               final int endLine, final int endColumn) {
            this(units, line, startColumn, endLine, endColumn, false);
        }

        /**
         * Freezes units and validates positive ordered coordinates.
         *
         * @throws NullPointerException if {@code units} or an element is {@code null}
         * @throws IllegalArgumentException if coordinates are non-positive or reversed
         */
        @SuppressWarnings("RequireJavadocComplete")
        public AtLine {
            units = List.copyOf(Objects.requireNonNull(units, "units"));
            if (line < 1 || startColumn < 1 || endLine < line || endColumn < 1
                    || (endLine == line && endColumn < startColumn)) {
                throw new IllegalArgumentException("invalid expected coordinates " + line + ":" + startColumn
                        + "-" + endLine + ":" + endColumn);
            }
        }

        /**
         * Matches all four resolved coordinates in an allowed unit and, when requested, an empty display span.
         *
         * @param actual resolved location
         * @return whether unit and coordinates match
         * @throws NullPointerException if {@code actual} is {@code null}
         */
        @Override
        public boolean matches(@NotNull final ActualDiagnostic.Location actual) {
            Objects.requireNonNull(actual, "actual");
            return actual.placement() == ActualDiagnostic.Placement.LOCATED
                    && this.units.contains(actual.display().unit())
                    && actual.startLine() == this.line
                    && actual.startColumn() == this.startColumn
                    && actual.endLine() == this.endLine
                    && actual.endColumn() == this.endColumn
                    && (!this.requiresEmptyAnchor || actual.display().start() == actual.display().end());
        }
    }
}

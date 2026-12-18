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

package de.splatgames.aether.nodes.preprocess.text.internal;

import de.splatgames.aether.nodes.preprocess.text.TextDirectiveSyntax;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Recognizes line-start directives and advances opaque-region state with bounded searches.
 *
 * <p>Recognition observes the state at the start of a line. Scanning that line then determines the state for the next
 * line and whether non-horizontal, non-terminator text occurred outside opaque regions. Every delimiter search is
 * bounded by the supplied line end, preventing repeated scans of the remaining document.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DirectiveRecognizer {

    /**
     * Stores immutable directive and opaque-region syntax.
     */
    @NotNull
    private final TextDirectiveSyntax syntax;

    /**
     * Creates a recognizer for one immutable syntax.
     *
     * @param syntax the directive syntax
     * @throws NullPointerException if {@code syntax} is {@code null}
     */
    public DirectiveRecognizer(@NotNull final TextDirectiveSyntax syntax) {
        this.syntax = Objects.requireNonNull(syntax, "syntax");
    }

    /**
     * Recognizes a directive name inside one physical line.
     *
     * @param text the complete source text
     * @param lineStart the physical line start
     * @param contentEnd the exclusive end before its terminator
     * @param state the opaque-region state at line start
     * @return name bounds, or {@code null} when the line is ordinary text
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IndexOutOfBoundsException if the line range is invalid
     */
    @Nullable
    public Recognition recognize(@NotNull final String text,
            final int lineStart,
            final int contentEnd,
            @NotNull final OpaqueState state) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(state, "state");
        Objects.checkFromToIndex(lineStart, contentEnd, text.length());
        if (state.isInside()) {
            return null;
        }
        int prefixStart = lineStart;
        if (!this.syntax.isColumnZero()) {
            while (prefixStart < contentEnd && TextNames.isHorizontalSpace(text.charAt(prefixStart))) {
                prefixStart++;
            }
        }
        final String prefix = this.syntax.prefix();
        if (prefixStart > contentEnd - prefix.length()
                || !text.regionMatches(prefixStart, prefix, 0, prefix.length())) {
            return null;
        }
        final int nameStart = prefixStart + prefix.length();
        if (nameStart >= contentEnd || !TextNames.isMacroNameStart(text.charAt(nameStart))) {
            return null;
        }
        int nameEnd = nameStart + 1;
        while (nameEnd < contentEnd && TextNames.isDirectiveNamePart(text.charAt(nameEnd))) {
            nameEnd++;
        }
        return new Recognition(nameStart, nameEnd);
    }

    /**
     * Scans one physical line including its terminator for opaque-region transitions and significant guard text.
     *
     * @param text the complete source text
     * @param lineStart the physical line start
     * @param lineEnd the exclusive end including any terminator
     * @param state the opaque-region state at line start
     * @return the state after the line and whether significant outside text occurred
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IndexOutOfBoundsException if the line range is invalid
     * @throws IllegalArgumentException if {@code state} refers to an unconfigured region
     */
    @NotNull
    public ScanResult scan(@NotNull final String text,
            final int lineStart,
            final int lineEnd,
            @NotNull final OpaqueState state) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(state, "state");
        Objects.checkFromToIndex(lineStart, lineEnd, text.length());
        final List<TextDirectiveSyntax.OpaqueRegion> regions = this.syntax.opaqueRegions();
        if (state.regionIndex() >= regions.size()) {
            throw new IllegalArgumentException("opaque state refers to unconfigured region " + state.regionIndex());
        }
        int currentRegion = state.regionIndex();
        int position = lineStart;
        boolean significant = false;
        while (position < lineEnd) {
            if (currentRegion >= 0) {
                final String close = regions.get(currentRegion).close();
                final int closeAt = text.indexOf(close, position, lineEnd);
                if (closeAt < 0) {
                    return new ScanResult(new OpaqueState(currentRegion), significant);
                }
                position = closeAt + close.length();
                currentRegion = -1;
                continue;
            }

            int selected = -1;
            for (int index = 0; index < regions.size(); index++) {
                final String open = regions.get(index).open();
                if (position <= lineEnd - open.length() && text.regionMatches(position, open, 0, open.length())) {
                    selected = index;
                    break;
                }
            }
            if (selected >= 0) {
                position += regions.get(selected).open().length();
                currentRegion = selected;
                continue;
            }
            final char current = text.charAt(position);
            if (!significant && !TextNames.isHorizontalSpace(current) && current != '\r' && current != '\n') {
                significant = true;
            }
            position++;
        }
        return new ScanResult(new OpaqueState(currentRegion), significant);
    }

    /**
     * Identifies the exact directive-name bounds in one line.
     *
     * @param nameStart the inclusive name start
     * @param nameEnd the exclusive name end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Recognition(int nameStart, int nameEnd) {

        /**
         * Validates ordered non-negative bounds.
         *
         * @throws IllegalArgumentException if bounds are negative, empty, or reversed
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Recognition {
            if (nameStart < 0 || nameEnd <= nameStart) {
                throw new IllegalArgumentException("invalid directive name bounds " + nameStart + ".." + nameEnd);
            }
        }
    }

    /**
     * Carries the opaque region left open at a line boundary.
     *
     * @param regionIndex the declaration index, or {@code -1} outside every region
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpaqueState(int regionIndex) {

        /**
         * Stores the shared outside-region state.
         */
        private static final OpaqueState OUTSIDE = new OpaqueState(-1);

        /**
         * Rejects indices below the outside sentinel.
         *
         * @throws IllegalArgumentException if {@code regionIndex} is below {@code -1}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OpaqueState {
            if (regionIndex < -1) {
                throw new IllegalArgumentException("regionIndex must be -1 or non-negative, got " + regionIndex);
            }
        }

        /**
         * Returns the shared state outside every opaque region.
         *
         * @return the outside state
         */
        @NotNull
        @Contract(pure = true)
        public static OpaqueState outside() {
            return OUTSIDE;
        }

        /**
         * Reports whether a region remains open.
         *
         * @return {@code true} when {@link #regionIndex()} is non-negative
         */
        @Contract(pure = true)
        public boolean isInside() {
            return this.regionIndex >= 0;
        }
    }

    /**
     * Returns line-scan state and include-guard significance.
     *
     * @param state the state after the scanned line
     * @param significantText whether ordinary non-blank text occurred outside opaque regions
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ScanResult(@NotNull OpaqueState state, boolean significantText) {

        /**
         * Rejects a missing state.
         *
         * @throws NullPointerException if {@code state} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ScanResult {
            Objects.requireNonNull(state, "state");
        }
    }
}

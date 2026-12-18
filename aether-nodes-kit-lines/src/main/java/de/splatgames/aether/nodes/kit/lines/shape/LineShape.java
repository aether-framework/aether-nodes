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

package de.splatgames.aether.nodes.kit.lines.shape;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes the recognized structural shape of one logical line.
 *
 * <p>The permitted set is frozen. Callers may use an exhaustive pattern switch without a {@code default} branch. Every
 * range uses UTF-16 coordinates in the exact text classified by {@link LineClassifier}; the records do not retain or
 * validate that text.
 *
 * <h2>Thread safety</h2>
 * Every permitted value is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LineClassifier
 * @see ClassifiedLine
 */
public sealed interface LineShape
        permits LineShape.Blank, LineShape.Comment, LineShape.Section, LineShape.Entry, LineShape.Unrecognized {

    /**
     * Represents a line containing only U+0020 spaces and U+0009 tabs, or no text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Blank() implements LineShape {
    }

    /**
     * Represents a full-line or inline-only comment.
     *
     * <p>{@code marker} is the matched full-line or inline prefix. {@code body} is the range after that marker with
     * leading and trailing spaces and tabs removed.
     *
     * @param marker the non-empty matched comment prefix range
     * @param body the trimmed comment body range, possibly empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Comment(@NotNull TextRange marker, @NotNull TextRange body) implements LineShape {

        /**
         * Validates the required ranges.
         *
         * @throws NullPointerException if {@code marker} or {@code body} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Comment {
            Objects.requireNonNull(marker, "marker");
            Objects.requireNonNull(body, "body");
        }

        /**
         * Compares both ranges component by component.
         *
         * @param other the value to compare
         * @return {@code true} when marker and body ranges are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Comment that
                    && this.marker.equals(that.marker)
                    && this.body.equals(that.body));
        }

        /**
         * Returns a deterministic mixed hash of both ranges.
         *
         * @return the structural shape hash
         */
        @Override
        public int hashCode() {
            int hash = 1;
            hash = mixRange(hash, this.marker);
            return mixRange(hash, this.body);
        }
    }

    /**
     * Represents a recognized section header, including a malformed unterminated header.
     *
     * <p>{@code whole} starts at the opening token and ends after the closing token, or at trimmed content end when the
     * header is not closed. {@code name} is trimmed. {@code qualifier} contains raw text between qualifier quotes with
     * quotes excluded and escapes undecoded. {@code comment}, when present, starts at the trailing comment prefix and
     * ends at trimmed content end.
     *
     * @param whole the complete recognized header range
     * @param name the trimmed section-name range, possibly empty
     * @param qualifier the raw qualifier content without quotes, or {@code null}
     * @param closed whether the configured closing token was found outside the qualifier
     * @param comment the trailing comment range, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Section(@NotNull TextRange whole,
            @NotNull TextRange name,
            @Nullable TextRange qualifier,
            boolean closed,
            @Nullable TextRange comment
    ) implements LineShape {

        /**
         * Validates the required ranges.
         *
         * @throws NullPointerException if {@code whole} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Section {
            Objects.requireNonNull(whole, "whole");
            Objects.requireNonNull(name, "name");
        }

        /**
         * Compares every range and the closed flag component by component.
         *
         * @param other the value to compare
         * @return {@code true} when every component is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Section that
                    && this.whole.equals(that.whole)
                    && this.name.equals(that.name)
                    && Objects.equals(this.qualifier, that.qualifier)
                    && this.closed == that.closed
                    && Objects.equals(this.comment, that.comment));
        }

        /**
         * Returns a deterministic mixed hash of every component.
         *
         * @return the structural shape hash
         */
        @Override
        public int hashCode() {
            int hash = 1;
            hash = mixRange(hash, this.whole);
            hash = mixRange(hash, this.name);
            hash = mixNullableRange(hash, this.qualifier);
            hash = hash * 0x9E3779B1 + (this.closed ? 1 : 2);
            return mixNullableRange(hash, this.comment);
        }
    }

    /**
     * Represents a key with an optional delimiter, value and inline comment.
     *
     * <p>{@code key} is trimmed and may be empty only when the entry syntax allows empty keys. A bare key has both
     * {@code delimiter} and {@code value} absent. Otherwise {@code delimiter} is the exact matched token and
     * {@code value} is the trimmed range after it, including surrounding value quotes when present. {@code comment},
     * when present, starts at its prefix and ends at trimmed content end.
     *
     * @param key the trimmed key range
     * @param delimiter the matched delimiter range, or {@code null} for a bare key
     * @param value the trimmed value range, or {@code null} for a bare key
     * @param comment the trailing inline-comment range, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull TextRange key,
            @Nullable TextRange delimiter,
            @Nullable TextRange value,
            @Nullable TextRange comment
    ) implements LineShape {

        /**
         * Validates the required key and the paired delimiter and value state.
         *
         * @throws NullPointerException if {@code key} is {@code null}
         * @throws IllegalArgumentException if exactly one of {@code delimiter} and {@code value} is absent
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Entry {
            Objects.requireNonNull(key, "key");
            if ((delimiter == null) != (value == null)) {
                throw new IllegalArgumentException("a bare key has neither delimiter nor value");
            }
        }

        /**
         * Compares every range component by component.
         *
         * @param other the value to compare
         * @return {@code true} when every component is equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Entry that
                    && this.key.equals(that.key)
                    && Objects.equals(this.delimiter, that.delimiter)
                    && Objects.equals(this.value, that.value)
                    && Objects.equals(this.comment, that.comment));
        }

        /**
         * Returns a deterministic mixed hash of every component.
         *
         * @return the structural shape hash
         */
        @Override
        public int hashCode() {
            int hash = 1;
            hash = mixRange(hash, this.key);
            hash = mixNullableRange(hash, this.delimiter);
            hash = mixNullableRange(hash, this.value);
            return mixNullableRange(hash, this.comment);
        }
    }

    /**
     * Represents non-blank text that matched no accepted shape or violated an entry policy.
     *
     * @param content the range from the first non-blank character through trimmed content end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Unrecognized(@NotNull TextRange content) implements LineShape {

        /**
         * Validates the required content range.
         *
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unrecognized {
            Objects.requireNonNull(content, "content");
        }

        /**
         * Compares the content range component by component.
         *
         * @param other the value to compare
         * @return {@code true} when both content ranges are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof Unrecognized that
                    && this.content.equals(that.content));
        }

        /**
         * Returns a deterministic mixed hash of the content range.
         *
         * @return the structural shape hash
         */
        @Override
        public int hashCode() {
            return mixRange(1, this.content);
        }
    }

    /**
     * Mixes both integer coordinates of one required range.
     *
     * @param hash the current fold
     * @param range the required range to mix
     * @return the updated fold
     */
    private static int mixRange(final int hash, @NotNull final TextRange range) {
        final int withStart = hash * 0x9E3779B1 + range.start();
        return withStart * 0x9E3779B1 + range.end();
    }

    /**
     * Mixes both integer coordinates or a fixed absence marker.
     *
     * @param hash the current fold
     * @param range the optional range
     * @return the updated fold
     */
    private static int mixNullableRange(final int hash, @Nullable final TextRange range) {
        return range == null ? hash * 0x9E3779B1 + 0x5bd1e995 : mixRange(hash, range);
    }
}

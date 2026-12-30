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

import de.splatgames.aether.nodes.ide.internal.EditTable;
import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Describes text changes in one or several files that belong together: an editor applies all of them or none.
 *
 * <p>No file is created, renamed or deleted. Every range is a half-open zero-based UTF-16 range in the text the file
 * has before the edit, in the analysis revision that produced it. The edits of one file never conflict: no two of
 * them replace the same character, none inserts inside the range of another, and at most one inserts at any offset.
 * An insertion may stand at the start or the end of a replaced range; at the start, the inserted text comes first.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. A builder is mutable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see TextReplacement
 */
public final class WorkspaceEdit {

    /**
     * Replacements by file in the order of first mention; each list is immutable, non-empty and sorted.
     */
    @NotNull
    private final Map<FileId, List<TextReplacement>> edits;

    /**
     * Owns one validated map.
     *
     * @param edits the validated replacements, not shared with a builder
     */
    private WorkspaceEdit(@NotNull final Map<FileId, List<TextReplacement>> edits) {
        this.edits = edits;
    }

    /**
     * Starts an empty edit.
     *
     * @return a new builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Creates an edit of one file.
     *
     * @param file the host-local file
     * @param edits the replacements in any order; an empty list gives an empty edit
     * @return a new edit
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if two replacements conflict or one changes nothing, as {@link Builder#build()}
     *         describes
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static WorkspaceEdit of(@NotNull final FileId file, @NotNull final List<TextReplacement> edits) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(edits, "edits");
        final Builder builder = builder();
        int index = 0;
        for (final TextReplacement edit : edits) {
            Objects.requireNonNull(edit, "edits[" + index + "]");
            builder.replace(file, edit.range(), edit.newText());
            index++;
        }
        return builder.build();
    }

    /**
     * Returns the changed files.
     *
     * @return an unmodifiable list without duplicates, in the order in which the files were first mentioned
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<FileId> files() {
        return List.copyOf(this.edits.keySet());
    }

    /**
     * Returns the replacements of one file.
     *
     * @param file the file to look up
     * @return an unmodifiable list sorted by start and end; empty when the edit does not change the file
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<TextReplacement> edits(@NotNull final FileId file) {
        return this.edits.getOrDefault(Objects.requireNonNull(file, "file"), List.of());
    }

    /**
     * Reports whether the edit changes nothing.
     *
     * @return {@code true} when no file is changed
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.edits.isEmpty();
    }

    /**
     * Compares the replacements of every file.
     *
     * @param object the value to compare
     * @return {@code true} when both edits change the same files in the same way; the order of the files does not count
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object object) {
        return this == object || (object instanceof WorkspaceEdit other && this.edits.equals(other.edits));
    }

    /**
     * Hashes files and replacements independently of the order of the files.
     *
     * @return a deterministic hash
     */
    @Override
    @Contract(pure = true)
    public int hashCode() {
        int hash = 0;
        for (final Map.Entry<FileId, List<TextReplacement>> entry : this.edits.entrySet()) {
            hash += ((entry.getKey().index() + 1) * 0x9E3779B1) ^ (entry.getValue().hashCode() * 0x85EBCA6B);
        }
        return hash;
    }

    /**
     * Returns the number of files and replacements, never their text.
     *
     * @return a description such as {@code WorkspaceEdit[1 files, 3 edits]}
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        int count = 0;
        for (final List<TextReplacement> fileEdits : this.edits.values()) {
            count += fileEdits.size();
        }
        return "WorkspaceEdit[" + this.edits.size() + " files, " + count + " edits]";
    }

    /**
     * Collects the replacements of an edit in any order.
     *
     * <p>The builder stays usable after a build and keeps what it has collected.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public static final class Builder {

        /**
         * Accepted replacements by file in the order of first mention.
         */
        @NotNull
        private final Map<FileId, EditTable> tables = new LinkedHashMap<>();

        /**
         * First violation found, reported by {@link #build()}.
         */
        @Nullable
        private String problem;

        /**
         * Creates an empty builder.
         */
        private Builder() {
        }

        /**
         * Adds one replacement.
         *
         * <p>An empty range inserts, an empty text deletes.
         *
         * @param file the host-local file
         * @param range the range to replace in the current text of the file
         * @param newText the text to put in its place
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Contract(value = "_, _, _ -> this", mutates = "this")
        public Builder replace(@NotNull final FileId file, @NotNull final TextRange range,
                               @NotNull final String newText) {
            Objects.requireNonNull(file, "file");
            final TextReplacement edit = new TextReplacement(range, newText);
            if (this.problem == null) {
                if (range.isEmpty() && newText.isEmpty()) {
                    this.problem = "an empty text at the empty range " + describe(file, range) + " changes nothing";
                } else if (!this.tables.computeIfAbsent(file, ignored -> new EditTable()).add(edit)) {
                    this.problem = "the edit of " + describe(file, range) + " conflicts with another one of that file";
                }
            }
            return this;
        }

        /**
         * Creates the edit.
         *
         * @return a new immutable edit, empty when nothing was added
         * @throws IllegalArgumentException if two replacements of one file share a character, one inserts inside the
         *         range of another, two insert at the same offset, or one has an empty range and an empty text
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public WorkspaceEdit build() {
            if (this.problem != null) {
                throw new IllegalArgumentException(this.problem);
            }
            final Map<FileId, List<TextReplacement>> edits = LinkedHashMap.newLinkedHashMap(this.tables.size());
            this.tables.forEach((file, table) -> edits.put(file, table.edits()));
            return new WorkspaceEdit(edits);
        }

        /**
         * Names a place in an exception message without any text of the file.
         *
         * @param file the host-local file
         * @param range the range in it
         * @return the range and the index of the file
         */
        @NotNull
        private static String describe(@NotNull final FileId file, @NotNull final TextRange range) {
            return "[" + range.start() + ", " + range.end() + ") in file " + file.index();
        }
    }
}

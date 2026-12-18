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

package de.splatgames.aether.nodes.format;

import de.splatgames.aether.nodes.format.internal.DocEquality;
import de.splatgames.aether.nodes.format.internal.DocStrings;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Describes immutable output whose optional line breaks are selected by a {@link DocPrinter}.
 *
 * <h2>Layout language</h2>
 * A {@link Text} contributes its text without rewriting it. A {@link Line} contributes a space or nothing in flat mode,
 * depending on its {@link LineKind}, and contributes a line break in break mode. Hard and literal lines always break.
 * A literal line resumes at column zero; another line resumes at its command's indentation. {@link Concat} prints parts
 * in list order. {@link Indent} adds one indentation level after line breaks, while {@link Align} adds a fixed number
 * of spaces. Neither changes text already on the current line.
 *
 * <p>A {@link Group} chooses flat mode only when its contents fit in the remaining line width. Measurement continues
 * into the remainder of enclosing content until a possible line break is reached. A group breaks when explicitly
 * requested, when its contents contain a hard or literal line or {@link BreakParent}, or when a nested group breaks.
 * Both branches of {@link IfBreak} participate in break propagation. An if-break without an id follows its current
 * mode. One with an id follows the most recently printed group carrying that exact {@link GroupId} instance; an id not
 * printed yet selects the flat branch.
 *
 * <p>{@link Fill} considers alternating content and separator parts. It keeps each next content item on the current
 * line when possible and otherwise prints the separator and content in break mode. Every list length is valid,
 * including an even length ending in a separator. {@link LineSuffix} defers its contents until immediately before the
 * next break or the end of the document. {@link LineSuffixBoundary} forces pending suffixes out through a hard line
 * but does nothing when no suffix is pending. {@link Annotated} emits synchronous, nested listener events around its
 * contents.
 *
 * <h2>Examples</h2>
 * An identified group can select a trailing comma only in its broken form:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=trailingComma :
 * final GroupId arrayGroup = GroupId.create("array");
 * final Doc array = Docs.group(arrayGroup,
 *         Docs.text("["),
 *         Docs.indent(
 *                 Docs.softLine(),
 *                 Docs.join(Docs.concat(Docs.text(","), Docs.line()),
 *                         List.of(Docs.text("one"), Docs.text("two"), Docs.text("three"))),
 *                 Docs.ifBreak(Docs.text(","), Docs.empty(), arrayGroup)),
 *         Docs.softLine(),
 *         Docs.text("]"));
 * return DocPrinter.create(PrintOptions.defaults().withLineWidth(10)).print(array);
 * }
 * <!-- @formatter:on -->
 * A fill packs each word independently:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=fillWords :
 * final Doc words = Docs.fill(List.of(
 *         Docs.text("lorem"), Docs.line(), Docs.text("ipsum"), Docs.line(), Docs.text("dolor"),
 *         Docs.line(), Docs.text("sit"), Docs.line(), Docs.text("amet"), Docs.line(),
 *         Docs.text("consectetur")));
 * return DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(words);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Whitespace</h2>
 * Printer-generated indentation and flat spaces are pending until text needs them. A following line break discards
 * them, preventing printer-generated trailing whitespace; finishing the whole document preserves them. Whitespace
 * inside {@link Text} is never trimmed. Empty text does not make pending whitespace visible.
 *
 * <h2>Value semantics</h2>
 * All permitted records compare structurally. Group ids compare by identity, and annotation objects compare with their
 * own {@link Object#equals(Object)} implementations. Equality and hashing walk iteratively and therefore support deep
 * documents without consuming the call stack. Their cost is linear in the document unfolded as a tree; a shared child
 * counts once per occurrence unless the two compared child references are identical. Large documents are therefore
 * poor map keys. String forms are bounded, one-line descriptions and never traverse child documents.
 *
 * <h2>Compatibility and thread safety</h2>
 * The permitted set and {@link LineKind} values are frozen. Callers may use exhaustive switches without a future
 * subtype or enum constant being added. Every document is immutable and thread-safe provided every annotation object in
 * an {@link Annotated} document is itself immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Docs
 * @see DocPrinter
 */
public sealed interface Doc permits Doc.Text, Doc.Line, Doc.Concat, Doc.Group, Doc.Indent, Doc.Align, Doc.IfBreak,
        Doc.Fill, Doc.LineSuffix, Doc.LineSuffixBoundary, Doc.BreakParent, Doc.Annotated {

    /**
     * Defines the flat and broken rendering of a line opportunity.
     *
     * <p>The constant set is frozen and may be switched over exhaustively.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum LineKind {
        /**
         * Writes one space in flat mode and a line break in break mode.
         */
        SPACE,

        /**
         * Writes nothing in flat mode and a line break in break mode.
         */
        SOFT,

        /**
         * Always writes a line break and forces enclosing groups to break.
         */
        HARD,

        /**
         * Always writes a line break at column zero and forces enclosing groups to break.
         */
        LITERAL
    }

    /**
     * Contributes text that contains no CR or LF code unit.
     *
     * <p>Empty text is legal and prints nothing. Tabs, controls and Unicode line separators other than CR and LF remain
     * legal and are measured by the selected {@link ColumnWidth}.
     *
     * @param text the text to print, possibly empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Text(@NotNull String text) implements Doc {

        /**
         * Validates that the text is non-null and has no physical line terminator.
         *
         * @throws NullPointerException if {@code text} is {@code null}
         * @throws IllegalArgumentException if {@code text} contains CR or LF
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(text, "text");
            for (int index = 0; index < text.length(); index++) {
                final char character = text.charAt(index);
                if (character == '\n' || character == '\r') {
                    throw new IllegalArgumentException("text must not contain a line terminator: index " + index);
                }
            }
        }

        /**
         * Compares this text structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns a bounded escaped summary of the text.
         *
         * @return a one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Represents one optional or mandatory line break.
     *
     * @param kind the flat and broken rendering rule
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Line(@NotNull LineKind kind) implements Doc {

        /**
         * Rejects a missing line kind.
         *
         * @throws NullPointerException if {@code kind} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Line {
            Objects.requireNonNull(kind, "kind");
        }

        /**
         * Compares this line structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns the line kind in a bounded summary.
         *
         * @return a one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Prints a fixed list of parts in encounter order.
     *
     * @param parts the defensively copied parts, possibly empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Concat(@NotNull @Unmodifiable List<Doc> parts) implements Doc {

        /**
         * Defensively copies the list while reporting the exact null element index.
         *
         * @throws NullPointerException if {@code parts} or one of its elements is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Concat {
            Objects.requireNonNull(parts, "parts");
            int index = 0;
            for (final Doc part : parts) {
                Objects.requireNonNull(part, "parts[" + index + "] is null");
                index++;
            }
            parts = List.copyOf(parts);
        }

        /**
         * Compares all parts structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns only the part count rather than traversing children.
         *
         * @return a bounded one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Chooses flat or break mode for one region and optionally records that choice by identity.
     *
     * @param contents the contents governed by the selected mode
     * @param shouldBreak whether the group must choose break mode
     * @param id the optional identity used by related if-break documents
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Group(@NotNull Doc contents, boolean shouldBreak, @Nullable GroupId id) implements Doc {

        /**
         * Rejects missing contents while allowing an absent id.
         *
         * @throws NullPointerException if {@code contents} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Group {
            Objects.requireNonNull(contents, "contents");
        }

        /**
         * Compares contents and scalar settings without recursion, comparing the id by identity.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns the break flag and debug name without traversing contents.
         *
         * @return a bounded one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Adds one indentation level to line breaks in its contents.
     *
     * @param contents the contents to indent after line breaks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Indent(@NotNull Doc contents) implements Doc {

        /**
         * Rejects missing contents.
         *
         * @throws NullPointerException if {@code contents} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Indent {
            Objects.requireNonNull(contents, "contents");
        }

        /**
         * Compares the contents structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns a bounded description without traversing contents.
         *
         * @return {@code "Indent"}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Adds fixed alignment after line breaks in its contents.
     *
     * <p>When tabs are disabled, the alignment contributes {@code spaces} spaces. When tabs are enabled, alignment
     * after the last indent still contributes {@code spaces} spaces, while alignment pending before a later indent
     * becomes one tab regardless of its requested space count.
     *
     * @param spaces the number of spaces in {@code [1, 1000]}
     * @param contents the contents to align after line breaks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Align(@Range(from = 1, to = 1_000) int spaces, @NotNull Doc contents) implements Doc {

        /**
         * Validates the alignment bound and required contents.
         *
         * @throws NullPointerException if {@code contents} is {@code null}
         * @throws IllegalArgumentException if {@code spaces} is outside {@code [1, 1000]}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Align {
            if (spaces < 1 || spaces > 1_000) {
                throw new IllegalArgumentException("spaces must be in [1, 1000]: " + spaces);
            }
            Objects.requireNonNull(contents, "contents");
        }

        /**
         * Compares the alignment and contents structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns the alignment count without traversing contents.
         *
         * @return a bounded one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Selects one of two documents from the current mode or a named group's recorded mode.
     *
     * <p>A missing group id follows the enclosing command's mode. A non-null id that has not been printed selects
     * {@code flatContents}. Both branches still participate in enclosing-group break propagation.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=trailingComma :
     * final GroupId arrayGroup = GroupId.create("array");
     * final Doc array = Docs.group(arrayGroup,
     *         Docs.text("["),
     *         Docs.indent(
     *                 Docs.softLine(),
     *                 Docs.join(Docs.concat(Docs.text(","), Docs.line()),
     *                         List.of(Docs.text("one"), Docs.text("two"), Docs.text("three"))),
     *                 Docs.ifBreak(Docs.text(","), Docs.empty(), arrayGroup)),
     *         Docs.softLine(),
     *         Docs.text("]"));
     * return DocPrinter.create(PrintOptions.defaults().withLineWidth(10)).print(array);
     * }
     * <!-- @formatter:on -->
     *
     * @param breakContents the document selected for break mode
     * @param flatContents the document selected for flat mode
     * @param group the optional identity whose recorded mode controls the choice
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record IfBreak(@NotNull Doc breakContents, @NotNull Doc flatContents, @Nullable GroupId group) implements Doc {

        /**
         * Rejects a missing branch while allowing current-mode selection through a null group.
         *
         * @throws NullPointerException if either branch is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public IfBreak {
            Objects.requireNonNull(breakContents, "breakContents");
            Objects.requireNonNull(flatContents, "flatContents");
        }

        /**
         * Compares both branches structurally and the group id by identity without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns the controlling debug name without traversing either branch.
         *
         * @return a bounded one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Lays out alternating content and separator parts as densely as the configured width permits.
     *
     * <p>Every part count is legal. An empty fill prints nothing, one part prints that content, and an even-length fill
     * ends by printing its final separator according to the preceding content decision.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=fillWords :
     * final Doc words = Docs.fill(List.of(
     *         Docs.text("lorem"), Docs.line(), Docs.text("ipsum"), Docs.line(), Docs.text("dolor"),
     *         Docs.line(), Docs.text("sit"), Docs.line(), Docs.text("amet"), Docs.line(),
     *         Docs.text("consectetur")));
     * return DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(words);
     * }
     * <!-- @formatter:on -->
     *
     * @param parts the defensively copied alternating parts, possibly empty
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Fill(@NotNull @Unmodifiable List<Doc> parts) implements Doc {

        /**
         * Defensively copies the list while reporting the exact null element index.
         *
         * @throws NullPointerException if {@code parts} or one of its elements is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Fill {
            Objects.requireNonNull(parts, "parts");
            int index = 0;
            for (final Doc part : parts) {
                Objects.requireNonNull(part, "parts[" + index + "] is null");
                index++;
            }
            parts = List.copyOf(parts);
        }

        /**
         * Compares all parts structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns only the part count rather than traversing children.
         *
         * @return a bounded one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Defers contents until immediately before the next line break or the end of output.
     *
     * @param contents the contents to print at the line suffix position
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LineSuffix(@NotNull Doc contents) implements Doc {

        /**
         * Rejects missing suffix contents.
         *
         * @throws NullPointerException if {@code contents} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public LineSuffix {
            Objects.requireNonNull(contents, "contents");
        }

        /**
         * Compares the suffix contents structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns a bounded description without traversing contents.
         *
         * @return {@code "LineSuffix"}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Forces pending line suffixes to print before following content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LineSuffixBoundary() implements Doc {

        /**
         * Compares the stateless document by record kind.
         *
         * @param other the object to compare
         * @return {@code true} when {@code other} is a line-suffix boundary
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns the deterministic line-suffix-boundary hash.
         *
         * @return a structural hash
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns the complete stateless document name.
         *
         * @return {@code "LineSuffixBoundary"}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Forces the innermost enclosing group and all of its enclosing groups to break.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BreakParent() implements Doc {

        /**
         * Compares the stateless document by record kind.
         *
         * @param other the object to compare
         * @return {@code true} when {@code other} is a break-parent marker
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns the deterministic break-parent hash.
         *
         * @return a structural hash
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns the complete stateless document name.
         *
         * @return {@code "BreakParent"}
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }

    /**
     * Wraps contents with synchronous listener events carrying an opaque annotation object.
     *
     * <p>The annotation participates in structural equality and hashing through its own value methods. The printer
     * passes the same object instance to both events.
     *
     * @param annotation the opaque listener value
     * @param contents the contents enclosed by the annotation events
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Annotated(@NotNull Object annotation, @NotNull Doc contents) implements Doc {

        /**
         * Rejects a missing annotation or missing contents.
         *
         * @throws NullPointerException if {@code annotation} or {@code contents} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Annotated {
            Objects.requireNonNull(annotation, "annotation");
            Objects.requireNonNull(contents, "contents");
        }

        /**
         * Compares the annotation by value and contents structurally without recursion.
         *
         * @param other the object to compare
         * @return {@code true} when the documents are structurally equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return DocEquality.equal(this, other);
        }

        /**
         * Returns a deterministic structural hash without recursion.
         *
         * @return a hash consistent with {@link #equals(Object)}
         */
        @Override
        @Contract(pure = true)
        public int hashCode() {
            return DocEquality.hash(this);
        }

        /**
         * Returns a bounded annotation summary without traversing contents.
         *
         * @return a one-line description
         */
        @NotNull
        @Override
        @Contract(pure = true)
        public String toString() {
            return DocStrings.describe(this);
        }
    }
}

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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Builds immutable {@link Doc} values without simplifying or flattening the requested structure.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=printCall :
 * final Doc arguments = Docs.join(
 *         Docs.concat(Docs.text(","), Docs.line()),
 *         List.of(Docs.text("alpha"), Docs.text("beta"), Docs.text("gamma")));
 * final Doc call = Docs.concat(Docs.text("print"), Docs.bracketed("(", arguments, ")"));
 * final String narrow = DocPrinter.create(PrintOptions.defaults().withLineWidth(20)).print(call);
 * final String wide = DocPrinter.defaults().print(call);
 * return narrow + "|" + wide;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Structure</h2>
 * Factories preserve the structure visible to an exhaustive switch. A varargs wrapper stores its single element
 * directly, while zero or at least two elements become one {@link Doc.Concat}. Explicit {@link #concat(Doc...)} calls
 * always create a concat, even for zero or one part. Empty texts use one shared value, and stateless line and marker
 * factories return shared instances.
 *
 * <h2>Thread safety</h2>
 * The factory has no mutable state and is thread-safe. Input lists and arrays are defensively copied before a result is
 * returned.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocPrinter
 */
public final class Docs {

    /**
     * Shared empty text.
     */
    @NotNull
    private static final Doc EMPTY = new Doc.Text("");

    /**
     * Shared flat-space line.
     */
    @NotNull
    private static final Doc LINE = new Doc.Line(Doc.LineKind.SPACE);

    /**
     * Shared soft line.
     */
    @NotNull
    private static final Doc SOFT_LINE = new Doc.Line(Doc.LineKind.SOFT);

    /**
     * Shared hard line.
     */
    @NotNull
    private static final Doc HARD_LINE = new Doc.Line(Doc.LineKind.HARD);

    /**
     * Shared literal line.
     */
    @NotNull
    private static final Doc LITERAL_LINE = new Doc.Line(Doc.LineKind.LITERAL);

    /**
     * Shared line-suffix boundary.
     */
    @NotNull
    private static final Doc LINE_SUFFIX_BOUNDARY = new Doc.LineSuffixBoundary();

    /**
     * Shared break-parent marker.
     */
    @NotNull
    private static final Doc BREAK_PARENT = new Doc.BreakParent();

    /**
     * Prevents construction of the stateless factory.
     */
    private Docs() {
    }

    /**
     * Returns the shared empty text document.
     *
     * @return a {@link Doc.Text} containing the empty string
     */
    @NotNull
    @Contract(pure = true)
    public static Doc empty() {
        return EMPTY;
    }

    /**
     * Builds a text document that contains no CR or LF code unit.
     *
     * @param text the text to print, possibly empty
     * @return the shared empty document for an empty string, otherwise a new text document
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code text} contains CR or LF
     */
    @NotNull
    @Contract(pure = true)
    public static Doc text(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        return text.isEmpty() ? EMPTY : new Doc.Text(text);
    }

    /**
     * Builds text with CR, LF, and CRLF represented by literal line documents.
     *
     * <p>CRLF is one terminator. Empty text segments are omitted, while each terminator remains represented, including
     * a trailing terminator. With no terminator the result is exactly {@link #text(String)}.
     *
     * @param multiLine the text whose physical line endings become literal lines
     * @return a text document or a concat of non-empty text segments and literal lines
     * @throws NullPointerException if {@code multiLine} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Doc literalText(@NotNull final String multiLine) {
        Objects.requireNonNull(multiLine, "multiLine");
        int firstTerminator = -1;
        for (int index = 0; index < multiLine.length(); index++) {
            final char character = multiLine.charAt(index);
            if (character == '\r' || character == '\n') {
                firstTerminator = index;
                break;
            }
        }
        if (firstTerminator < 0) {
            return text(multiLine);
        }

        final ArrayList<Doc> parts = new ArrayList<>();
        int segmentStart = 0;
        int index = firstTerminator;
        while (index < multiLine.length()) {
            final char character = multiLine.charAt(index);
            if (character != '\r' && character != '\n') {
                index++;
                continue;
            }
            if (segmentStart < index) {
                parts.add(text(multiLine.substring(segmentStart, index)));
            }
            parts.add(LITERAL_LINE);
            if (character == '\r' && index + 1 < multiLine.length() && multiLine.charAt(index + 1) == '\n') {
                index += 2;
            } else {
                index++;
            }
            segmentStart = index;
        }
        if (segmentStart < multiLine.length()) {
            parts.add(text(multiLine.substring(segmentStart)));
        }
        return new Doc.Concat(parts);
    }

    /**
     * Concatenates an array without flattening nested concats or dropping empty parts.
     *
     * @param parts the ordered parts, possibly empty
     * @return a new concat containing exactly the supplied parts
     * @throws NullPointerException if {@code parts} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc concat(@NotNull final Doc... parts) {
        Objects.requireNonNull(parts, "parts");
        return new Doc.Concat(Arrays.asList(parts));
    }

    /**
     * Concatenates a list without flattening nested concats or dropping empty parts.
     *
     * @param parts the ordered parts, possibly empty
     * @return a new concat containing exactly the supplied parts
     * @throws NullPointerException if {@code parts} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc concat(@NotNull final List<? extends Doc> parts) {
        return new Doc.Concat(copyDocs(parts, "parts"));
    }

    /**
     * Builds an optional group without an identity.
     *
     * @param contents the ordered contents
     * @return a new group that may print flat
     * @throws NullPointerException if {@code contents} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc group(@NotNull final Doc... contents) {
        return new Doc.Group(contents(contents, "contents"), false, null);
    }

    /**
     * Builds an optional group whose selected mode can control related if-break documents.
     *
     * @param id the identity recorded when the group is printed
     * @param contents the ordered contents
     * @return a new identified group that may print flat
     * @throws NullPointerException if {@code id}, {@code contents}, or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Doc group(@NotNull final GroupId id, @NotNull final Doc... contents) {
        Objects.requireNonNull(id, "id");
        return new Doc.Group(contents(contents, "contents"), false, id);
    }

    /**
     * Builds a group that always selects break mode.
     *
     * @param contents the ordered contents
     * @return a new forced group
     * @throws NullPointerException if {@code contents} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc breakingGroup(@NotNull final Doc... contents) {
        return new Doc.Group(contents(contents, "contents"), true, null);
    }

    /**
     * Adds one configured indentation level to line breaks in the supplied contents.
     *
     * @param contents the ordered contents
     * @return a new indentation document
     * @throws NullPointerException if {@code contents} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc indent(@NotNull final Doc... contents) {
        return new Doc.Indent(contents(contents, "contents"));
    }

    /**
     * Adds fixed alignment after line breaks in the supplied contents.
     *
     * <p>With tabs disabled, the result contributes {@code spaces} spaces. With tabs enabled, alignment after the last
     * indent remains spaces, while alignment pending before a later indent becomes one tab regardless of its count.
     *
     * @param spaces the alignment count in {@code [1, 1000]}
     * @param contents the ordered contents
     * @return a new alignment document
     * @throws NullPointerException if {@code contents} or one of its elements is {@code null}
     * @throws IllegalArgumentException if {@code spaces} is outside {@code [1, 1000]}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Doc align(@Range(from = 1, to = 1_000) final int spaces, @NotNull final Doc... contents) {
        return new Doc.Align(spaces, contents(contents, "contents"));
    }

    /**
     * Returns the shared line that is a space when flat and a break when broken.
     *
     * @return the shared space line
     */
    @NotNull
    @Contract(pure = true)
    public static Doc line() {
        return LINE;
    }

    /**
     * Returns the shared line that is empty when flat and a break when broken.
     *
     * @return the shared soft line
     */
    @NotNull
    @Contract(pure = true)
    public static Doc softLine() {
        return SOFT_LINE;
    }

    /**
     * Returns the shared mandatory line that preserves the current indentation.
     *
     * @return the shared hard line
     */
    @NotNull
    @Contract(pure = true)
    public static Doc hardLine() {
        return HARD_LINE;
    }

    /**
     * Returns the shared mandatory line that resumes at column zero.
     *
     * @return the shared literal line
     */
    @NotNull
    @Contract(pure = true)
    public static Doc literalLine() {
        return LITERAL_LINE;
    }

    /**
     * Selects between two branches according to the enclosing command mode.
     *
     * @param breakContents the branch selected in break mode
     * @param flatContents the branch selected in flat mode
     * @return a new current-mode if-break document
     * @throws NullPointerException if either branch is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Doc ifBreak(@NotNull final Doc breakContents, @NotNull final Doc flatContents) {
        return new Doc.IfBreak(breakContents, flatContents, null);
    }

    /**
     * Selects between two branches according to the most recently printed matching group.
     *
     * <p>The flat branch is selected when {@code group} has not been printed yet.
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
     * @param breakContents the branch selected when the group broke
     * @param flatContents the branch selected when the group stayed flat
     * @param group the controlling group identity
     * @return a new group-controlled if-break document
     * @throws NullPointerException if either branch or {@code group} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Doc ifBreak(@NotNull final Doc breakContents, @NotNull final Doc flatContents,
                              @NotNull final GroupId group) {
        Objects.requireNonNull(group, "group");
        return new Doc.IfBreak(breakContents, flatContents, group);
    }

    /**
     * Builds a fill from alternating content and separator parts.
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
     * @param parts the alternating parts, with every length accepted
     * @return a new fill containing a defensive copy
     * @throws NullPointerException if {@code parts} or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc fill(@NotNull final List<? extends Doc> parts) {
        return new Doc.Fill(copyDocs(parts, "parts"));
    }

    /**
     * Defers contents until the next line break or end of output.
     *
     * @param contents the suffix contents
     * @return a new deferred suffix
     * @throws NullPointerException if {@code contents} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static Doc lineSuffix(@NotNull final Doc contents) {
        return new Doc.LineSuffix(contents);
    }

    /**
     * Returns the shared boundary that flushes pending suffixes through a hard line.
     *
     * @return the shared suffix boundary
     */
    @NotNull
    @Contract(pure = true)
    public static Doc lineSuffixBoundary() {
        return LINE_SUFFIX_BOUNDARY;
    }

    /**
     * Returns the shared marker that forces enclosing groups to break.
     *
     * @return the shared break-parent marker
     */
    @NotNull
    @Contract(pure = true)
    public static Doc breakParent() {
        return BREAK_PARENT;
    }

    /**
     * Wraps contents with listener events carrying an opaque annotation.
     *
     * @param annotation the object passed by identity to both events
     * @param contents the annotated contents
     * @return a new annotated document
     * @throws NullPointerException if {@code annotation} or {@code contents} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Doc annotated(@NotNull final Object annotation, @NotNull final Doc contents) {
        return new Doc.Annotated(annotation, contents);
    }

    /**
     * Joins documents with the same separator instance between each adjacent pair.
     *
     * <p>The result is always a concat. An empty list produces an empty concat and one document produces a one-part
     * concat.
     *
     * @param separator the document inserted between adjacent entries
     * @param docs the ordered documents to join
     * @return a new concat containing the joined sequence
     * @throws NullPointerException if {@code separator}, {@code docs}, or one of its elements is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static Doc join(@NotNull final Doc separator, @NotNull final List<? extends Doc> docs) {
        Objects.requireNonNull(separator, "separator");
        final List<Doc> copy = copyDocs(docs, "docs");
        final ArrayList<Doc> parts = new ArrayList<>(copy.isEmpty() ? 0 : copy.size() * 2 - 1);
        for (int index = 0; index < copy.size(); index++) {
            if (index > 0) {
                parts.add(separator);
            }
            parts.add(copy.get(index));
        }
        return new Doc.Concat(parts);
    }

    /**
     * Builds a group whose contents break and indent between opening and closing text.
     *
     * <p>The exact shape is an opening text, an indent containing a soft line followed by {@code contents}, a second
     * soft line, and the closing text.
     *
     * @param open the opening text without CR or LF
     * @param contents the body document
     * @param close the closing text without CR or LF
     * @return a new bracketed group
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code open} or {@code close} contains CR or LF
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static Doc bracketed(@NotNull final String open, @NotNull final Doc contents,
                                @NotNull final String close) {
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(contents, "contents");
        Objects.requireNonNull(close, "close");
        return new Doc.Group(new Doc.Concat(List.of(
                text(open),
                new Doc.Indent(new Doc.Concat(List.of(SOFT_LINE, contents))),
                SOFT_LINE,
                text(close))), false, null);
    }

    /**
     * Converts varargs to direct contents for one element and a concat for every other length.
     *
     * @param values the supplied content array
     * @param name the parameter name used in null failures
     * @return the sole document or a new concat
     * @throws NullPointerException if the array or one of its elements is {@code null}
     */
    @NotNull
    private static Doc contents(@NotNull final Doc[] values, @NotNull final String name) {
        Objects.requireNonNull(values, name);
        for (int index = 0; index < values.length; index++) {
            Objects.requireNonNull(values[index], name + "[" + index + "] is null");
        }
        if (values.length == 1) {
            return values[0];
        }
        return new Doc.Concat(Arrays.asList(values));
    }

    /**
     * Copies a covariant document list while preserving exact null-element messages.
     *
     * @param values the source list
     * @param name the parameter name used in null failures
     * @return an immutable list with the same ordered document references
     * @throws NullPointerException if the list or one of its elements is {@code null}
     */
    @NotNull
    private static List<Doc> copyDocs(@NotNull final List<? extends Doc> values, @NotNull final String name) {
        Objects.requireNonNull(values, name);
        final ArrayList<Doc> copy = new ArrayList<>(values.size());
        int index = 0;
        for (final Doc value : values) {
            copy.add(Objects.requireNonNull(value, name + "[" + index + "] is null"));
            index++;
        }
        return List.copyOf(copy);
    }
}

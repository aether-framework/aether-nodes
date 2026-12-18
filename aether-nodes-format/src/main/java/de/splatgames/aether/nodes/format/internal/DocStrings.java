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

package de.splatgames.aether.nodes.format.internal;

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.format.GroupId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Produces bounded, non-recursive document descriptions for logs and debuggers.
 *
 * <p>Child documents are represented only by a count or by the containing record's name. User text is truncated by
 * UTF-16 units without splitting a surrogate pair and escaped so every result stays on one line.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class DocStrings {

    /**
     * Maximum number of source UTF-16 units included from a user string.
     */
    private static final int TEXT_LIMIT = 32;

    /**
     * Upper-case digits used for four-unit control escapes.
     */
    @NotNull
    private static final String HEX = "0123456789ABCDEF";

    /**
     * Prevents construction of the stateless formatter.
     */
    private DocStrings() {
    }

    /**
     * Describes one document without visiting its children.
     *
     * @param doc the document to describe
     * @return a bounded one-line description
     * @throws NullPointerException if {@code doc} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String describe(@NotNull final Doc doc) {
        Objects.requireNonNull(doc, "doc");
        return switch (doc) {
            case final Doc.Text text -> "Text[\"" + summarize(text.text()) + "\"]";
            case final Doc.Line line -> "Line[" + line.kind() + "]";
            case final Doc.Concat concat -> "Concat[" + partCount(concat.parts().size()) + "]";
            case final Doc.Group group -> "Group[shouldBreak=" + group.shouldBreak()
                    + ", id=" + debugName(group.id()) + "]";
            case final Doc.Indent _ -> "Indent";
            case final Doc.Align align -> "Align[" + align.spaces() + "]";
            case final Doc.IfBreak ifBreak -> "IfBreak[group=" + debugName(ifBreak.group()) + "]";
            case final Doc.Fill fill -> "Fill[" + partCount(fill.parts().size()) + "]";
            case final Doc.LineSuffix _ -> "LineSuffix";
            case final Doc.LineSuffixBoundary _ -> "LineSuffixBoundary";
            case final Doc.BreakParent _ -> "BreakParent";
            case final Doc.Annotated annotated ->
                    "Annotated[" + summarize(annotationText(annotated.annotation())) + "]";
        };
    }

    /**
     * Produces the singular or plural child count phrase.
     *
     * @param count the non-negative part count
     * @return the count followed by {@code part} or {@code parts}
     */
    @NotNull
    private static String partCount(final int count) {
        return count + (count == 1 ? " part" : " parts");
    }

    /**
     * Produces a bounded debug name for an optional identity.
     *
     * @param id the optional group identity
     * @return {@code "null"} or its escaped debug name
     */
    @NotNull
    private static String debugName(@Nullable final GroupId id) {
        return id == null ? "null" : summarize(id.debugName());
    }

    /**
     * Obtains a defensive textual form even from an object with a broken null-returning {@code toString()}.
     *
     * @param annotation the non-null annotation object
     * @return its textual form or {@code "null"}
     */
    @NotNull
    private static String annotationText(@NotNull final Object annotation) {
        final String text = annotation.toString();
        return text == null ? "null" : text;
    }

    /**
     * Truncates and escapes a user string without splitting a surrogate pair.
     *
     * @param text the text to summarize
     * @return at most 32 source units followed by an ellipsis marker when truncated
     */
    @NotNull
    private static String summarize(@NotNull final String text) {
        int end = Math.min(text.length(), TEXT_LIMIT);
        if (end < text.length() && end > 0 && Character.isHighSurrogate(text.charAt(end - 1))
                && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        final StringBuilder result = new StringBuilder(end + 16);
        for (int index = 0; index < end; index++) {
            final char character = text.charAt(index);
            switch (character) {
                case '\\' -> result.append("\\\\");
                case '"' -> result.append("\\\"");
                case '\t' -> result.append("\\t");
                default -> {
                    if (character < 0x20 || character == 0x7F) {
                        appendControlEscape(result, character);
                    } else {
                        result.append(character);
                    }
                }
            }
        }
        if (end < text.length()) {
            result.append("...");
        }
        return result.toString();
    }

    /**
     * Appends a four-digit control escape without locale-sensitive formatting.
     *
     * @param result the destination builder
     * @param character the UTF-16 unit to escape
     */
    private static void appendControlEscape(@NotNull final StringBuilder result, final char character) {
        result.append("\\u{")
                .append(HEX.charAt((character >>> 12) & 0xF))
                .append(HEX.charAt((character >>> 8) & 0xF))
                .append(HEX.charAt((character >>> 4) & 0xF))
                .append(HEX.charAt(character & 0xF))
                .append('}');
    }
}

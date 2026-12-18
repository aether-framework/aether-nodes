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

package de.splatgames.aether.nodes.examples.snippets.kit.lines;

import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides compiled snippets for logical-line comment syntax.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CommentSyntaxSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private CommentSyntaxSnippets() {
    }

    /**
     * Declares full-line and inline prefixes and recognizes two prefix lengths and an indented comment.
     *
     * @return the two lengths and recognition result in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<Object> commentSyntaxPrefixes() {
        // @formatter:off
        // @start region="commentSyntaxPrefixes"
        final CommentSyntax comments = CommentSyntax.builder()
                .lineComment("#")
                .lineComment("//")
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final int hashLength = comments.lineCommentPrefixLength("# value", 0, 7);
        final int slashLength = comments.lineCommentPrefixLength("// value", 0, 8);
        final boolean indented = comments.isCommentLine("  # value", 0, 9);
        // hashLength  -> 1
        // slashLength -> 2
        // indented    -> true
        // @end
        // @formatter:on
        return List.of(hashLength, slashLength, indented);
    }

    /**
     * Finds an after-whitespace inline comment without treating an adjacent marker as a comment.
     *
     * @return the accepted marker offset and the end offset for the rejected marker
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<Integer> commentSyntaxInline() {
        // @formatter:off
        // @start region="commentSyntaxInline"
        final CommentSyntax comments = CommentSyntax.builder()
                .inlineComment("#", CommentSyntax.InlineRule.AFTER_WHITESPACE)
                .build();
        final int afterSpace = comments.inlineCommentStart("k = v #c", 0, 8);
        final int afterEquals = comments.inlineCommentStart("k=#c", 0, 4);
        // afterSpace  -> 6
        // afterEquals -> 4
        // @end
        // @formatter:on
        return List.of(afterSpace, afterEquals);
    }
}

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

import de.splatgames.aether.nodes.kit.lines.BackslashContinuation;
import de.splatgames.aether.nodes.kit.lines.IndentationContinuation;
import de.splatgames.aether.nodes.kit.lines.shape.CommentSyntax;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;

/**
 * Provides compiled snippets for built-in logical-line continuation strategies.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ContinuationSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private ContinuationSnippets() {
    }

    /**
     * Configures space-joined backslash continuation with skipped comments and stripped indentation.
     *
     * @return the joiner, stripping flag and skipped prefixes in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<Object> continuationSystemdStyle() {
        // @formatter:off
        // @start region="continuationSystemdStyle"
        final BackslashContinuation continuation = BackslashContinuation.builder()
                .joiner(" ")
                .skipCommentLines(CommentSyntax.lineComments("#", ";"))
                .stripLeadingWhitespace(true)
                .build();
        final String joiner = continuation.joiner();
        final boolean strips = continuation.stripsLeadingWhitespace();
        final List<String> comments = continuation.skippedComments().lineCommentPrefixes();
        // joiner   -> " "
        // strips   -> true
        // comments -> ["#", ";"]
        // @end
        // @formatter:on
        return List.of(joiner, strips, comments);
    }

    /**
     * Configures tentative blank lines and skipped full-line comments for indentation continuation.
     *
     * @return the joiner, stripping flag and blank-line policy in the order shown
     */
    @Contract(value = "-> new", pure = true)
    @NotNull
    public static @Unmodifiable List<Object> continuationConfigparserStyle() {
        // @formatter:off
        // @start region="continuationConfigparserStyle"
        final IndentationContinuation continuation = IndentationContinuation.builder()
                .blankLines(IndentationContinuation.BlankLines.CONTINUE_IF_FOLLOWED)
                .commentLines(CommentSyntax.lineComments("#", ";"), IndentationContinuation.CommentLines.SKIP)
                .build();
        final String joiner = continuation.joiner();
        final boolean strips = continuation.stripsPieces();
        final IndentationContinuation.BlankLines blanks = continuation.blankLines();
        // joiner  -> "\n"
        // strips  -> true
        // blanks  -> CONTINUE_IF_FOLLOWED
        // @end
        // @formatter:on
        return List.of(joiner, strips, blanks);
    }
}

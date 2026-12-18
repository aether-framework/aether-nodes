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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.ArgKind;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyler;
import org.jetbrains.annotations.NotNull;

/**
 * Renders diagnostic messages as conservative SARIF Markdown.
 *
 * <p>The helper is package-private because it implements one wire format's escaping policy. Literal Markdown
 * punctuation is escaped, while code-like arguments use a fence longer than every backtick run in their value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SarifMarkdown {

    /**
     * Prevents construction of the helper namespace.
     */
    private SarifMarkdown() {
    }

    /**
     * Renders one message with literal escaping and code spans.
     *
     * @param message structured message
     * @return escaped Markdown
     */
    @NotNull
    static String render(@NotNull final Message message) {
        final StringBuilder result = new StringBuilder();
        message.appendTo(new MarkdownStyler(result));
        return result.toString();
    }

    /**
     * Escapes punctuation with Markdown meaning.
     *
     * @param text literal or non-code argument text
     * @param result destination
     */
    private static void appendEscaped(@NotNull final CharSequence text,
            @NotNull final StringBuilder result) {
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\\' || character == '`' || character == '*' || character == '_'
                    || character == '[' || character == ']' || character == '<' || character == '>'
                    || character == '#') {
                result.append('\\');
            }
            result.append(character);
        }
    }

    /**
     * Appends one code span with a collision-free fence.
     *
     * @param value code-like value
     * @param result destination
     */
    private static void appendCodeSpan(@NotNull final String value,
            @NotNull final StringBuilder result) {
        int longestRun = 0;
        int currentRun = 0;
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) == '`') {
                currentRun++;
                longestRun = Math.max(longestRun, currentRun);
            } else {
                currentRun = 0;
            }
        }
        final int fenceLength = longestRun + 1;
        result.append("`".repeat(fenceLength));
        final boolean padded = !value.isEmpty()
                && (value.charAt(0) == '`' || value.charAt(value.length() - 1) == '`');
        if (padded) {
            result.append(' ');
        }
        result.append(value);
        if (padded) {
            result.append(' ');
        }
        result.append("`".repeat(fenceLength));
    }

    /**
     * Receives the canonical structured-message stream.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MarkdownStyler implements MessageStyler {

        /**
         * Render destination.
         */
        @NotNull
        private final StringBuilder result;

        /**
         * Creates a styler over one destination.
         *
         * @param result render destination
         */
        private MarkdownStyler(@NotNull final StringBuilder result) {
            this.result = result;
        }

        /**
         * Escapes one literal template segment.
         *
         * @param text literal segment
         */
        @Override
        public void literal(@NotNull final CharSequence text) {
            appendEscaped(text, this.result);
        }

        /**
         * Emits one escaped or code-spanned argument.
         *
         * @param argument structured argument
         */
        @Override
        public void argument(@NotNull final Arg argument) {
            if (isCodeLike(argument.kind())) {
                appendCodeSpan(argument.value(), this.result);
            } else {
                appendEscaped(argument.value(), this.result);
            }
        }

        /**
         * Reports whether an argument kind is represented as inline code.
         *
         * @param kind argument kind
         * @return whether a code span is required
         */
        private static boolean isCodeLike(@NotNull final ArgKind kind) {
            return switch (kind) {
                case CODE, SYMBOL, TYPE, KEYWORD, PATH -> true;
                case TEXT, NUMBER -> false;
            };
        }
    }
}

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

package de.splatgames.aether.nodes.process.toolchain.diagnostic;

import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.Objects;

/**
 * Finds one balanced JSON container embedded in otherwise free-form tool output.
 *
 * <p>The scanner is iterative, observes string literals and escapes, and rejects mismatched container closers. It does
 * not validate JSON tokens; the JSON reader performs that work after the balanced range is isolated.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EmbeddedJson {

    /**
     * Prevents construction of the static utility.
     */
    private EmbeddedJson() {
    }

    /**
     * Finds balanced ends for containers that begin at the first non-blank character of a physical line.
     *
     * <p>The scan walks the text once and records only outermost containers. Nested line starts remain part of their
     * enclosing candidate, so a rejected outer candidate cannot cause the JSON reader to rescan each nested suffix. A
     * raw line break inside a string invalidates the active container because JSON strings cannot contain one.
     *
     * @param text complete text containing candidate values
     * @return exclusive ends indexed by opening character, or zero where no candidate balances
     * @throws NullPointerException if {@code text} is {@code null}
     */
    static int @NotNull [] balancedEnds(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final int[] ends = new int[text.length()];
        int[] starts = new int[16];
        char[] kinds = new char[16];
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        boolean lineHasContent = false;
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character == '\n' || character == '\r') {
                if (inString) {
                    depth = 0;
                    inString = false;
                    escaped = false;
                }
                lineHasContent = false;
                continue;
            }
            if (depth == 0) {
                if (!lineHasContent) {
                    if (character == ' ' || character == '\t') {
                        continue;
                    }
                    lineHasContent = true;
                    if (character == '{' || character == '[') {
                        starts[0] = index;
                        kinds[0] = character;
                        depth = 1;
                    }
                }
                continue;
            }
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (character == '\\') {
                    escaped = true;
                } else if (character == '"') {
                    inString = false;
                }
                continue;
            }
            if (character == '"') {
                inString = true;
            } else if (character == '{' || character == '[') {
                if (depth == starts.length) {
                    starts = Arrays.copyOf(starts, starts.length * 2);
                    kinds = Arrays.copyOf(kinds, kinds.length * 2);
                }
                starts[depth] = index;
                kinds[depth] = character;
                depth++;
            } else if (character == '}' || character == ']') {
                final char expected = character == '}' ? '{' : '[';
                if (kinds[depth - 1] != expected) {
                    depth = 0;
                } else {
                    depth--;
                    if (depth == 0) {
                        ends[starts[0]] = index + 1;
                    }
                }
            }
        }
        return ends;
    }

    /**
     * Finds the exclusive end of one object or array beginning at {@code start}.
     *
     * @param text complete text containing the value
     * @param start index of an opening brace or bracket
     * @return the exclusive balanced end, or {@code -1} for an invalid start, mismatch, or truncated container
     * @throws NullPointerException if {@code text} is {@code null}
     */
    static int balancedEnd(@NotNull final String text, final int start) {
        Objects.requireNonNull(text, "text");
        if (start < 0 || start >= text.length()) {
            return -1;
        }
        final char first = text.charAt(start);
        if (first != '{' && first != '[') {
            return -1;
        }
        char[] stack = new char[16];
        int depth = 1;
        stack[0] = first;
        boolean inString = false;
        boolean escaped = false;
        for (int index = start + 1; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (character == '\\') {
                    escaped = true;
                } else if (character == '"') {
                    inString = false;
                }
                continue;
            }
            if (character == '"') {
                inString = true;
            } else if (character == '{' || character == '[') {
                if (depth == stack.length) {
                    stack = Arrays.copyOf(stack, Math.min(text.length(), stack.length * 2));
                }
                stack[depth++] = character;
            } else if (character == '}' || character == ']') {
                final char expected = character == '}' ? '{' : '[';
                if (depth == 0 || stack[depth - 1] != expected) {
                    return -1;
                }
                depth--;
                if (depth == 0) {
                    return index + 1;
                }
            }
        }
        return -1;
    }
}

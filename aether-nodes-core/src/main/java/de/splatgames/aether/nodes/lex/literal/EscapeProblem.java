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

package de.splatgames.aether.nodes.lex.literal;

/**
 * Classifies malformed escape sequences reported during decoding.
 *
 * <p>The constant set is closed forever so sinks may use exhaustive switches. The associated half-open range always
 * starts at the configured escape character and lies within the range passed to the decoder.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EscapeProblemSink
 * @see Escapes#decode(String, int, int, EscapeSyntax, EscapeProblemSink)
 */
public enum EscapeProblem {

    /**
     * Indicates a character or code point for which no simple mapping or enabled form exists.
     */
    UNKNOWN_ESCAPE,

    /**
     * Indicates a sequence ending before its required structure is complete or containing no braced digit.
     */
    INCOMPLETE_ESCAPE,

    /**
     * Indicates a non-hexadecimal required digit or more than six digits in a braced Unicode form.
     */
    INVALID_HEX,

    /**
     * Indicates a braced Unicode value greater than {@link Character#MAX_CODE_POINT}.
     */
    CODE_POINT_OUT_OF_RANGE,

    /**
     * Indicates a Unicode escape that represents an unpaired surrogate code point.
     */
    LONE_SURROGATE,

    /**
     * Indicates that the escape character is the final UTF-16 code unit of the decoded range.
     */
    DANGLING_ESCAPE
}

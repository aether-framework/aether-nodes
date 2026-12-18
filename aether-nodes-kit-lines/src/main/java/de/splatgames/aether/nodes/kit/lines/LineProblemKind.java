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

package de.splatgames.aether.nodes.kit.lines;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies a problem discovered by continuation strategies, the logical-line reader or the line classifier.
 *
 * <p>The enumeration is open for additions in later releases. Source-compatible switches therefore need a
 * {@code default} branch unless they deliberately want a new kind to cause a compilation failure.
 *
 * <h2>Thread safety</h2>
 * Constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KitLinesCodes
 */
public enum LineProblemKind {

    /**
     * A committed continuation marker reaches the end of input.
     */
    DANGLING_CONTINUATION,

    /**
     * Horizontal whitespace follows a continuation marker.
     */
    WHITESPACE_AFTER_MARKER,

    /**
     * The assembled text would exceed the configured UTF-16 length.
     */
    LOGICAL_LINE_TOO_LONG,

    /**
     * Joining another physical piece would exceed the configured piece count.
     */
    TOO_MANY_PIECES,

    /**
     * A section header has no closing delimiter and reports {@code AN1005}.
     */
    UNTERMINATED_SECTION,

    /**
     * Non-comment text follows a section name and reports {@code AN1006}.
     */
    TEXT_AFTER_SECTION,

    /**
     * A closed section header has no name and reports {@code AN1007}.
     */
    EMPTY_SECTION_NAME,

    /**
     * A delimiter has no key before it and reports {@code AN1008}.
     */
    EMPTY_KEY,

    /**
     * A key has no delimiter under a rejecting entry syntax and reports {@code AN1009}.
     */
    BARE_KEY,

    /**
     * A continued bare key is rejected and reports {@code AN1010}.
     */
    CONTINUED_BARE_KEY,

    /**
     * A leading value quote has no closing quote and reports {@code AN1011}.
     */
    UNTERMINATED_QUOTE,

    /**
     * Non-blank text matches no configured shape and reports {@code AN1013}.
     */
    UNRECOGNIZED_LINE;

    /**
     * Returns the framework diagnostic declaration for the problem.
     *
     * @return the code with the corresponding name and diagnostic contract
     */
    @Contract(pure = true)
    @NotNull
    public KitLinesCodes code() {
        return switch (this) {
            case DANGLING_CONTINUATION -> KitLinesCodes.DANGLING_CONTINUATION;
            case WHITESPACE_AFTER_MARKER -> KitLinesCodes.WHITESPACE_AFTER_MARKER;
            case LOGICAL_LINE_TOO_LONG -> KitLinesCodes.LOGICAL_LINE_TOO_LONG;
            case TOO_MANY_PIECES -> KitLinesCodes.TOO_MANY_PIECES;
            case UNTERMINATED_SECTION -> KitLinesCodes.UNTERMINATED_SECTION;
            case TEXT_AFTER_SECTION -> KitLinesCodes.TEXT_AFTER_SECTION;
            case EMPTY_SECTION_NAME -> KitLinesCodes.EMPTY_SECTION_NAME;
            case EMPTY_KEY -> KitLinesCodes.EMPTY_KEY;
            case BARE_KEY -> KitLinesCodes.BARE_KEY;
            case CONTINUED_BARE_KEY -> KitLinesCodes.CONTINUED_BARE_KEY;
            case UNTERMINATED_QUOTE -> KitLinesCodes.UNTERMINATED_QUOTE;
            case UNRECOGNIZED_LINE -> KitLinesCodes.UNRECOGNIZED_LINE;
        };
    }
}

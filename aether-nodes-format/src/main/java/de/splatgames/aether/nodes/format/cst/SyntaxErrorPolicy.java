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

package de.splatgames.aether.nodes.format.cst;

/**
 * Selects how a formatter handles syntax subtrees whose kinds report errors.
 *
 * <p>An error is detected exclusively through
 * {@link de.splatgames.aether.nodes.syntax.SyntaxNode#containsError()}. A parser can report a missing required token
 * without placing an error node or token in the tree; neither policy detects such a diagnostic. A caller that must
 * reject every parser error checks its parse result before invoking {@link Formatter}.
 *
 * <p>Additional policies may be added in later releases. Source-compatible switches over the enum therefore require a
 * {@code default} branch.
 *
 * <h2>Thread safety</h2>
 * Enum constants are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatOptions
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum SyntaxErrorPolicy {

    /**
     * Formats valid regions and emits each non-root error-containing region from its original source text.
     *
     * <p>The region and every descendant bypass the node callback. One {@code AN0903} information problem reports the
     * number of retained regions. The root always reaches the callback so one broken item does not block the file. A
     * direct error token under the root is not a node region; the root callback must emit the token normally. A
     * configured verifier reports an omitted token as {@code AN0905}.
     */
    VERBATIM,

    /**
     * Leaves the complete input unchanged when the root contains any error kind.
     *
     * <p>The result contains only warning {@code AN0906}, has no attached edits, and does not invoke the node
     * formatter, comment rule or verification parser.
     */
    SKIP_FILE
}

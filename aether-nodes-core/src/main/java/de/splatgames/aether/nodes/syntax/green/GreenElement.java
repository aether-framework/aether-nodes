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

package de.splatgames.aether.nodes.syntax.green;

import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Represents an immutable, position-independent token or node in a lossless concrete syntax tree.
 *
 * <h2>Text and errors</h2>
 * A token's text is its leading trivia, token text and trailing trivia in that order. A node's text is the
 * concatenation of all child texts in document order. {@link #textLength()} counts UTF-16 code units and is
 * computed when an element is constructed. {@link #containsError()} includes the element's own error kind and all
 * descendants.
 *
 * <h2>Identity and structure</h2>
 * Ordinary {@link Object#equals(Object)} and {@link Object#hashCode()} retain identity semantics. Interned elements may
 * therefore be compared by identity when sharing itself matters; {@link #isEquivalentTo(GreenElement)} compares tree
 * structure and exact text independently of interning. The permitted set is permanently frozen to {@link GreenNode}
 * and {@link GreenToken}; adding another subtype would break exhaustive switches by API users.
 *
 * <h2>Thread safety</h2>
 * Implementations are immutable and thread-safe. A fully constructed element may be published and traversed from any
 * number of threads without synchronization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see GreenCache
 * @see GreenBuilder
 */
public sealed interface GreenElement permits GreenNode, GreenToken {

    /**
     * Returns the registered category identity carried by the element.
     *
     * @return the token or node kind
     */
    @NotNull
    @Contract(pure = true)
    SyntaxKind kind();

    /**
     * Returns the exact full-text length, including token trivia, in UTF-16 code units.
     *
     * @return the non-negative text length computed at construction
     */
    @Contract(pure = true)
    @Range(from = 0, to = Integer.MAX_VALUE)
    int textLength();

    /**
     * Reports whether the own kind or any descendant kind is an error kind.
     *
     * @return {@code true} when the subtree contains an error category
     */
    @Contract(pure = true)
    boolean containsError();

    /**
     * Materializes exact full text without caching it.
     *
     * <p>The operation is iterative and linear in the returned UTF-16 length. A value close to
     * {@link Integer#MAX_VALUE} can exhaust the heap while allocating the result.
     *
     * @return the concatenated lossless text
     */
    @NotNull
    @Contract(pure = true)
    String text();

    /**
     * Appends exact full text without removing or replacing existing destination contents.
     *
     * <p>The operation is iterative and linear in the appended UTF-16 length.
     *
     * @param out the mutable destination
     * @throws NullPointerException if {@code out} is {@code null}
     */
    @Contract(mutates = "param1")
    void writeText(@NotNull final StringBuilder out);

    /**
     * Compares exact structure, kind identities, token text and trivia independently of interning.
     *
     * <p>The comparison is reflexive, symmetric and transitive. It is constant-time for identical references and may
     * walk both complete subtrees otherwise. The walk is iterative and bounded by the number of compared elements.
     *
     * @param other the element to compare structurally
     * @return {@code true} when both values represent the same complete green structure
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Contract(pure = true)
    boolean isEquivalentTo(@NotNull final GreenElement other);
}

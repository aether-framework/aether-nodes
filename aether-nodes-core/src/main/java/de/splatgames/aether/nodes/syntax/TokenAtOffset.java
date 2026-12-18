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

package de.splatgames.aether.nodes.syntax;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes significant tokens touching an absolute syntax-tree offset.
 *
 * <p>Strictly inside one token's complete range, both components hold the same token. At a boundary, {@code left}
 * ends at the offset and {@code right} starts at it; either component can be absent at a subtree edge. A token-less
 * subtree is represented by two {@code null} components.
 *
 * <h2>Compatibility</h2>
 * The component list is frozen. Adding another component would break callers of the canonical constructor.
 *
 * <h2>Thread safety</h2>
 * The record is immutable and thread-safe.
 *
 * @param left the token immediately before the offset, the containing token, or {@code null}
 * @param right the token immediately after the offset, the containing token, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SyntaxNode#tokenAtOffset(int)
 */
public record TokenAtOffset(@Nullable SyntaxToken left, @Nullable SyntaxToken right) {

    /**
     * Reports whether the position is a boundary rather than strictly inside one token.
     *
     * <p>Two {@code null} components report {@code false}, because a token-less subtree has no token boundary to
     * distinguish.
     *
     * @return {@code true} exactly when the two components are unequal
     */
    @Contract(pure = true)
    public boolean isBetween() {
        return !Objects.equals(this.left, this.right);
    }

    /**
     * Chooses the token on the right when available, otherwise the one on the left.
     *
     * @return the right token, the left fallback, or {@code null} when neither exists
     */
    @Nullable
    @Contract(pure = true)
    public SyntaxToken preferRight() {
        return this.right != null ? this.right : this.left;
    }
}

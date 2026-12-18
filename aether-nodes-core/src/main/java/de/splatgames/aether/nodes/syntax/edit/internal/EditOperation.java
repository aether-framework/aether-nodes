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

package de.splatgames.aether.nodes.syntax.edit.internal;

import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * Stores one validated operation in original-tree coordinates.
 *
 * <p>The plan owns the path array and never mutates it. Record equality is intentionally unused because array record
 * components compare by identity rather than by contents.
 *
 * @param index the operation's call-order index
 * @param kind the operation category
 * @param parentPath the original path of the affected or insertion parent
 * @param childIndex the replaced child index or insertion gap; {@code -1} for a root replacement
 * @param parent the original red parent, or {@code null} for a root replacement
 * @param elements the immutable replacement or insertion elements
 * @param targetRange the original full range replaced by the operation
 * @param insertOffset the original insertion offset, or {@code -1} for replacement and deletion
 * @param summary the bounded original anchor summary
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ArrayRecordComponent")
record EditOperation(int index, @NotNull Kind kind, @NotNull int[] parentPath, int childIndex,
                     @Nullable SyntaxNode parent, @NotNull List<GreenElement> elements,
                     @NotNull TextRange targetRange, int insertOffset, @NotNull String summary) {

    /**
     * Distinguishes rebuilding and insertion semantics.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * Replaces one original element with zero or more elements.
         */
        REPLACE,

        /**
         * Removes one original element.
         */
        DELETE,

        /**
         * Inserts elements at one original child gap.
         */
        INSERT
    }

    /**
     * Defensively owns reference components while retaining the plan-owned path array.
     *
     * @throws NullPointerException if a reference component other than {@code parent} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    EditOperation {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(parentPath, "parentPath");
        elements = List.copyOf(Objects.requireNonNull(elements, "elements"));
        Objects.requireNonNull(targetRange, "targetRange");
        Objects.requireNonNull(summary, "summary");
    }
}

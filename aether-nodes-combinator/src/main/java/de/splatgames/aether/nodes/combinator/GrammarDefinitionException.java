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

package de.splatgames.aether.nodes.combinator;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.io.Serial;
import java.util.List;
import java.util.Objects;

/**
 * Reports every grammar graph problem found while creating a {@link Grammar}.
 *
 * <h2>Contract</h2>
 * Problems appear in deterministic graph-discovery order. Reference and registry problems are reported before FIRST-set
 * analysis; left-recursion problems then precede deterministic-choice conflicts. {@link #getMessage()} contains the
 * only problem directly, or a bounded summary of at most the first eight problems when several exist.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable, serializable and thread-safe. The returned problem list is an unmodifiable defensive copy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Grammar#of(de.splatgames.aether.nodes.kind.Vocabulary, OptionalSyntax)
 */
@ApiStatus.Experimental
public final class GrammarDefinitionException extends IllegalArgumentException {

    /**
     * Serialization shape for the immutable exception state.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Complete deterministic problem list.
     */
    @NotNull
    private final List<String> problems;

    /**
     * Creates a definition failure from a non-empty problem list.
     *
     * @param problems the problems in report order
     * @throws NullPointerException if {@code problems} or an element is {@code null}
     * @throws IllegalArgumentException if {@code problems} is empty
     */
    GrammarDefinitionException(@NotNull final List<String> problems) {
        super(message(problems));
        this.problems = List.copyOf(problems);
    }

    /**
     * Returns every grammar problem in deterministic report order.
     *
     * @return an unmodifiable defensive copy retained by the exception
     */
    @NotNull
    public @Unmodifiable List<String> problems() {
        return this.problems;
    }

    /**
     * Builds the bounded exception message while validating the complete problem collection.
     *
     * @param problems the problems in report order
     * @return the one-problem message or bounded multi-problem summary
     * @throws NullPointerException if {@code problems} or an element is {@code null}
     * @throws IllegalArgumentException if {@code problems} is empty
     */
    @NotNull
    private static String message(@NotNull final List<String> problems) {
        Objects.requireNonNull(problems, "problems");
        if (problems.isEmpty()) {
            throw new IllegalArgumentException("grammar problems must not be empty");
        }
        for (int index = 0; index < problems.size(); index++) {
            Objects.requireNonNull(problems.get(index), "problems[" + index + "]");
        }
        if (problems.size() == 1) {
            return problems.getFirst();
        }
        final StringBuilder result = new StringBuilder().append(problems.size()).append(" grammar problems: ");
        final int shown = Math.min(8, problems.size());
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                result.append("; ");
            }
            result.append(problems.get(index));
        }
        if (shown < problems.size()) {
            result.append("; and ").append(problems.size() - shown).append(" more");
        }
        return result.toString();
    }
}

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

package de.splatgames.aether.nodes.ir.cfg;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Describes one deterministic structural or SSA problem found in a CFG.
 *
 * <p>The optional block and instruction locate the problem within the IR model. Detail text is a non-blank,
 * single-line phrase that does not start with an upper-case English letter or end with a period; it may lead with an
 * IR identifier. {@link #render()} combines all present fields into the stable text used by diagnostics. Instances
 * are immutable and safe to share between threads.
 *
 * @param kind the machine-readable problem category
 * @param block the affected block, or {@code null} for a whole-graph problem
 * @param instruction the affected instruction, or {@code null} when no instruction owns the problem
 * @param detail the non-blank single-line explanation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CfgVerifier
 */
public record CfgProblem(@NotNull Kind kind,
        @Nullable BlockId block,
        @Nullable InstId instruction,
        @NotNull String detail) {

    /**
     * Validates the required kind and detail.
     *
     * @throws NullPointerException if {@code kind} or {@code detail} is {@code null}
     * @throws IllegalArgumentException if {@code detail} is blank, spans lines, starts with an upper-case English
     *                                  letter or ends with a period
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CfgProblem {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(detail, "detail");
        if (detail.isBlank()) {
            throw new IllegalArgumentException("detail must not be blank");
        }
        if (detail.indexOf('\n') >= 0 || detail.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("detail must fit on one line");
        }
        if (detail.endsWith(".")) {
            throw new IllegalArgumentException("detail must not end with a period");
        }
        final char firstCharacter = detail.charAt(0);
        if (firstCharacter >= 'A' && firstCharacter <= 'Z') {
            throw new IllegalArgumentException("detail must not start with an upper-case English letter");
        }
    }

    /**
     * Renders the category, optional locations and detail on one line.
     *
     * @return text in the form {@code KIND in bbN at instN: detail}, omitting absent locations
     */
    @NotNull
    @Contract(pure = true)
    public String render() {
        final StringBuilder result = new StringBuilder(this.kind.name());
        if (this.block != null) {
            result.append(" in ").append(this.block);
        }
        if (this.instruction != null) {
            result.append(" at ").append(this.instruction);
        }
        return result.append(": ").append(this.detail).toString();
    }

    /**
     * Classifies CFG verification failures.
     *
     * <p>Additional constants may be added in later releases. Source-compatible switches therefore include a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * A live block has no terminating instruction.
         */
        MISSING_TERMINATOR,

        /**
         * A live target block receives a call with the wrong number of arguments.
         */
        ARGUMENT_COUNT,

        /**
         * At least one edge enters the distinguished entry block.
         */
        ENTRY_HAS_PREDECESSORS,

        /**
         * A use names a value index that was never allocated.
         */
        UNDEFINED_VALUE,

        /**
         * A reachable use is not dominated by its live definition.
         */
        USE_NOT_DOMINATED,

        /**
         * A block call targets an allocated block that was removed.
         */
        DEAD_BLOCK_REFERENCE,

        /**
         * A use still names a value with a pending alias.
         */
        UNCOMPACTED_ALIAS,

        /**
         * A use names a value whose definition was removed.
         */
        REMOVED_VALUE_USED
    }
}

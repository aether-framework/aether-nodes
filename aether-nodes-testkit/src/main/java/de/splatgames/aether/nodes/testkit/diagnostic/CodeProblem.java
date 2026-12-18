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

package de.splatgames.aether.nodes.testkit.diagnostic;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Carries one code-space validation problem with its stable rule number and deterministic ordering.
 *
 * @param rule the verifier rule from one through fifteen
 * @param id the code id or lock-file line identifier associated with the problem
 * @param text the actionable problem description
 * @author Erik Pförtner
 * @since 0.1.0
 */
record CodeProblem(@Range(from = 1, to = 15) int rule, @NotNull String id, @NotNull String text)
        implements Comparable<CodeProblem> {

    /**
     * Validates the bounded rule number and required problem text.
     *
     * @throws NullPointerException if {@code id} or {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code rule} is outside {@code 1..15}
     */
    @SuppressWarnings("RequireJavadocComplete")
    CodeProblem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(text, "text");
        if (rule < 1 || rule > 15) {
            throw new IllegalArgumentException("invalid code-verifier rule: " + rule);
        }
    }

    /**
     * Renders the problem in the assertion format shared by every verifier entry point.
     *
     * @return text in the form {@code V<rule> <id>: <problem>}
     */
    @NotNull
    @Contract(pure = true)
    String render() {
        return "V" + this.rule + " " + this.id + ": " + this.text;
    }

    /**
     * Orders problems by numeric rule, then id, then text.
     *
     * <p>Two V14 malformed-line identifiers in the form {@code line N} use their numeric line numbers before their
     * textual identifiers, so the tenth malformed line follows the ninth rather than the first.
     *
     * @param other the problem to compare with
     * @return a negative value, zero or a positive value according to the total order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    @Contract(pure = true)
    public int compareTo(@NotNull final CodeProblem other) {
        Objects.requireNonNull(other, "other");
        final int ruleComparison = Integer.compare(this.rule, other.rule);
        if (ruleComparison != 0) {
            return ruleComparison;
        }
        final int idComparison = compareIds(this, other);
        if (idComparison != 0) {
            return idComparison;
        }
        return this.text.compareTo(other.text);
    }

    /**
     * Orders ordinary ids lexically and malformed V14 line identifiers by their numeric line number.
     *
     * @param left first problem
     * @param right second problem
     * @return comparison result for the problems' identifiers
     */
    private static int compareIds(@NotNull final CodeProblem left, @NotNull final CodeProblem right) {
        if (left.rule == 14 && right.rule == 14) {
            final int leftLine = malformedLineNumber(left.id);
            final int rightLine = malformedLineNumber(right.id);
            if (leftLine >= 0 && rightLine >= 0) {
                final int lineComparison = Integer.compare(leftLine, rightLine);
                if (lineComparison != 0) {
                    return lineComparison;
                }
            }
        }
        return left.id.compareTo(right.id);
    }

    /**
     * Extracts a generated malformed-line number without treating an arbitrary problem identifier as one.
     *
     * @param id problem identifier
     * @return the non-negative line number, or {@code -1} when the identifier is not {@code line N}
     */
    private static int malformedLineNumber(@NotNull final String id) {
        if (!id.startsWith("line ") || id.length() == "line ".length()) {
            return -1;
        }
        long number = 0;
        for (int index = "line ".length(); index < id.length(); index++) {
            final char unit = id.charAt(index);
            if (unit < '0' || unit > '9') {
                return -1;
            }
            number = number * 10 + unit - '0';
            if (number > Integer.MAX_VALUE) {
                return -1;
            }
        }
        return (int) number;
    }
}

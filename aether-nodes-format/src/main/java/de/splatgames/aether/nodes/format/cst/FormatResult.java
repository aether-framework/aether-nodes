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

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.syntax.SyntaxProblem;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Reports complete formatter output, source edits and verification problems.
 *
 * <p>Output text is always available, including when syntax-error policy skips the file. Edits use source coordinates
 * in the input text, are sorted by start offset and never overlap. A detached input tree has no source unit for edit
 * spans,
 * so {@link #edits()} throws even when the output is unchanged.
 *
 * <p>Problems have deterministic order: comment-emission problems in comment order, token changes, instability, and
 * retained error regions. A skipped file instead contains exactly {@code AN0906}. {@link #succeeded()} rejects skips
 * and any problem whose default severity is {@link Severity#BUG}; informational {@code AN0903} does not fail a result.
 *
 * <h2>Identity and thread safety</h2>
 * Instances deliberately retain identity equality. They and their copied lists are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Formatter
 */
public final class FormatResult {

    /**
     * Complete printed or preserved text.
     */
    @NotNull
    private final String text;

    /**
     * Whether complete output differs from complete input.
     */
    private final boolean changed;

    /**
     * Frozen source edits, or {@code null} when the input tree was detached.
     */
    @Nullable
    private final List<TextEdit> edits;

    /**
     * Frozen verification and policy problems in contract order.
     */
    @NotNull
    private final List<SyntaxProblem> problems;

    /**
     * Whether syntax-error policy skipped the complete file.
     */
    private final boolean skipped;

    /**
     * Captures one completed formatter call.
     *
     * @param text complete output text
     * @param changed whether output differs from input
     * @param edits source edits, or {@code null} for a detached input tree
     * @param problems ordered formatter problems
     * @param skipped whether the whole file was skipped
     * @throws NullPointerException if {@code text}, {@code problems}, an edit or a problem is {@code null}
     */
    FormatResult(@NotNull final String text, final boolean changed, @Nullable final List<TextEdit> edits,
                 @NotNull final List<SyntaxProblem> problems, final boolean skipped) {
        this.text = Objects.requireNonNull(text, "text");
        this.changed = changed;
        this.edits = edits == null ? null : List.copyOf(edits);
        this.problems = List.copyOf(Objects.requireNonNull(problems, "problems"));
        this.skipped = skipped;
    }

    /**
     * Returns the complete formatted or preserved text.
     *
     * @return the immutable output string
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns source edits that transform the input text into {@link #text()}.
     *
     * <p>The list is empty when an attached input is unchanged or skipped. Each span uses the input tree's source unit.
     *
     * @return an unmodifiable start-sorted, non-overlapping edit list
     * @throws IllegalStateException if the input syntax tree was detached
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextEdit> edits() {
        if (this.edits == null) {
            throw new IllegalStateException("formatting edits need a source unit; the input tree is detached");
        }
        return this.edits;
    }

    /**
     * Returns formatter verification and syntax-policy problems in deterministic order.
     *
     * @return an unmodifiable problem list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SyntaxProblem> problems() {
        return this.problems;
    }

    /**
     * Reports whether complete output text differs from complete input text.
     *
     * @return {@code true} when at least one UTF-16 unit differs
     */
    @Contract(pure = true)
    public boolean changed() {
        return this.changed;
    }

    /**
     * Reports whether formatting ran and produced no bug-severity verification problem.
     *
     * @return {@code false} for a skipped file or any default-{@link Severity#BUG} problem
     */
    @Contract(pure = true)
    public boolean succeeded() {
        if (this.skipped) {
            return false;
        }
        for (final SyntaxProblem problem : this.problems) {
            if (problem.code().defaultSeverity() == Severity.BUG) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a bounded summary without output contents.
     *
     * @return change state, success state, problem count and output length
     */
    @NotNull
    @Override
    public String toString() {
        return "FormatResult[changed=" + this.changed
                + ", succeeded=" + this.succeeded()
                + ", problems=" + this.problems.size()
                + ", length=" + this.text.length() + "]";
    }
}

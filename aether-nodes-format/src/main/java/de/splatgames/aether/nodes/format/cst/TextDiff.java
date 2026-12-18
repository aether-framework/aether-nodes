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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.format.internal.MyersLines;
import de.splatgames.aether.nodes.source.SourceId;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Calculates deterministic line-aligned edits between two strings.
 *
 * <p>Lines retain LF, CRLF or lone-CR terminators; CRLF is never split between edits. Every changed run between equal
 * lines becomes one {@link TextEdit}, including an empty-span insertion or an empty-replacement deletion. Returned
 * spans use offsets in {@code oldText} and the caller's source unit. Applying edits from last to first reproduces
 * {@code newText} exactly.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=textDiffMinimalEdits :
 * final SourceId unit = SourceId.of(0);
 * final List<TextEdit> edits = TextDiff.minimalEdits(
 *         unit, "a\nb\nc\n", "a\nB\nc\nd\n");
 * return edits.stream()
 *         .map(edit -> edit.span().start() + ".." + edit.span().end()
 *                 + " -> \"" + edit.replacement().replace("\n", "\\n") + "\"")
 *         .collect(Collectors.joining("\n"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Bounds and cancellation</h2>
 * Splitting is linear in both inputs. Myers's search stops after {@value #MAX_EDIT_OPERATIONS} inserted plus deleted
 * lines and then replaces the whole unmatched middle with one edit. The bounded search uses quadratic memory in that
 * limit and polls cancellation before work and every 1,024 proportional steps.
 *
 * <h2>Thread safety</h2>
 * Operations are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Formatter
 */
public final class TextDiff {

    /**
     * Maximum Myers edit distance, in inserted plus deleted lines, before the single-edit fallback.
     */
    public static final int MAX_EDIT_OPERATIONS = 1_000;

    /**
     * Prevents construction of the stateless operation container.
     */
    private TextDiff() {
        throw new AssertionError("no instances");
    }

    /**
     * Calculates line-aligned edits without a cancellable token.
     *
     * @param unit source unit attached to every returned span
     * @param oldText original text whose coordinates the edits use
     * @param newText replacement text
     * @return an unmodifiable start-sorted list of non-overlapping, non-no-op edits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<TextEdit> minimalEdits(@NotNull final SourceId unit,
                                                            @NotNull final String oldText,
                                                            @NotNull final String newText) {
        return minimalEdits(unit, oldText, newText, Cancellation.NONE);
    }

    /**
     * Calculates line-aligned edits while polling cancellation at a bounded cadence.
     *
     * <p>Identical inputs produce an empty list. A shortest line edit script is used through
     * {@value #MAX_EDIT_OPERATIONS} operations, inclusively. Inputs requiring more operations produce one replacement
     * for the complete unmatched middle. Equal prefixes and suffixes are never included in that fallback.
     *
     * @param unit source unit attached to every returned span
     * @param oldText original text whose coordinates the edits use
     * @param newText replacement text
     * @param cancellation token checked before and during proportional work
     * @return an unmodifiable start-sorted list of non-overlapping, non-no-op edits
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    public static @Unmodifiable List<TextEdit> minimalEdits(@NotNull final SourceId unit,
                                                            @NotNull final String oldText,
                                                            @NotNull final String newText,
                                                            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(oldText, "oldText");
        Objects.requireNonNull(newText, "newText");
        Objects.requireNonNull(cancellation, "cancellation");
        return MyersLines.minimalEdits(unit, oldText, newText, MAX_EDIT_OPERATIONS, cancellation);
    }
}

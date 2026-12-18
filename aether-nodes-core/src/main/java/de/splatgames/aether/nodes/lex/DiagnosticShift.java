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

package de.splatgames.aether.nodes.lex;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Re-anchors every occurrence of one source unit in an immutable diagnostic.
 *
 * <p>The walk covers labels, note labels, suggestion edits and trace-frame spans. Unchanged values are retained by
 * identity, and a diagnostic that does not name the source unit is returned unchanged. All lists in the diagnostic
 * model are flat, so the walk is iterative and bounded by the number of stored span carriers.
 *
 * <p>The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ReferenceEquality")
final class DiagnosticShift {

    /**
     * Prevents construction of the stateless utility.
     */
    private DiagnosticShift() {
        throw new AssertionError("no instances");
    }

    /**
     * Replaces one source-unit id and moves its reachable diagnostic spans by a constant offset.
     *
     * @param diagnostic the immutable diagnostic to inspect
     * @param from the source-unit id whose spans move
     * @param to the replacement source-unit id
     * @param delta the signed UTF-16 offset displacement
     * @return the original diagnostic when no span changes, otherwise a re-anchored copy
     * @throws NullPointerException if {@code diagnostic}, {@code from} or {@code to} is {@code null}
     * @throws IllegalArgumentException if moving a span leaves the non-negative {@code int} offset range or if
     *         re-targeted suggestion edits overlap
     */
    @NotNull
    @Contract(pure = true)
    @SuppressWarnings("CheckReturnValue")
    static Diagnostic shifted(@NotNull final Diagnostic diagnostic, @NotNull final SourceId from,
                              @NotNull final SourceId to, final int delta) {
        Objects.requireNonNull(diagnostic, "diagnostic");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        if (delta == 0 && from.equals(to)) {
            return diagnostic;
        }

        boolean changed = false;
        final List<Label> labels = new ArrayList<>(diagnostic.labels().size());
        for (final Label label : diagnostic.labels()) {
            final Label shifted = shiftedLabel(label, from, to, delta);
            labels.add(shifted);
            changed |= shifted != label;
        }

        final List<Note> notes = new ArrayList<>(diagnostic.notes().size());
        for (final Note note : diagnostic.notes()) {
            final Note shifted = shiftedNote(note, from, to, delta);
            notes.add(shifted);
            changed |= shifted != note;
        }

        final List<Suggestion> suggestions = new ArrayList<>(diagnostic.suggestions().size());
        for (final Suggestion suggestion : diagnostic.suggestions()) {
            final Suggestion shifted = shiftedSuggestion(suggestion, from, to, delta);
            suggestions.add(shifted);
            changed |= shifted != suggestion;
        }

        final List<TraceFrame> trace = new ArrayList<>(diagnostic.trace().size());
        for (final TraceFrame frame : diagnostic.trace()) {
            final TraceFrame shifted = shiftedFrame(frame, from, to, delta);
            trace.add(shifted);
            changed |= shifted != frame;
        }

        if (!changed) {
            return diagnostic;
        }

        final Diagnostic.Builder builder = Diagnostic.builder(diagnostic.severity(), diagnostic.message())
                .code(diagnostic.code());
        for (final Label label : labels) {
            builder.label(label);
        }
        for (final Note note : notes) {
            builder.child(note);
        }
        for (final Suggestion suggestion : suggestions) {
            builder.suggest(suggestion);
        }
        for (final TraceFrame frame : trace) {
            builder.trace(frame);
        }
        diagnostic.tags().forEach(builder::tag);
        builder.payload(diagnostic.payload());
        final Diagnostic result = builder.build();
        return diagnostic.creationSite() == null ? result : result.withCreationSite(diagnostic.creationSite());
    }

    /**
     * Moves one matching span after checking its endpoints in widened arithmetic.
     *
     * @param span the immutable span to inspect
     * @param from the source-unit id whose spans move
     * @param to the replacement source-unit id
     * @param delta the signed UTF-16 offset displacement
     * @return the original span when its unit differs, otherwise a shifted span
     * @throws IllegalArgumentException if moving the span leaves the non-negative {@code int} offset range
     */
    @NotNull
    @Contract(pure = true)
    private static Span shiftedSpan(@NotNull final Span span, @NotNull final SourceId from,
                                    @NotNull final SourceId to, final int delta) {
        if (!span.unit().equals(from)) {
            return span;
        }
        final long shiftedStart = (long) span.start() + delta;
        final long shiftedEnd = (long) span.end() + delta;
        if (shiftedStart < 0 || shiftedEnd > Integer.MAX_VALUE) {
            throw new IllegalArgumentException(
                    "shifting diagnostic span " + span + " by " + delta + " leaves the offset range");
        }
        if (delta == 0 && span.unit().equals(to)) {
            return span;
        }
        return Span.of(to, (int) shiftedStart, (int) shiftedEnd);
    }

    /**
     * Rebuilds a label only when its span moves.
     *
     * @param label the immutable label to inspect
     * @param from the source-unit id whose spans move
     * @param to the replacement source-unit id
     * @param delta the signed UTF-16 offset displacement
     * @return the original label or a copy carrying the shifted span
     * @throws IllegalArgumentException if moving the span leaves the non-negative {@code int} offset range
     */
    @NotNull
    @Contract(pure = true)
    private static Label shiftedLabel(@NotNull final Label label, @NotNull final SourceId from,
                                      @NotNull final SourceId to, final int delta) {
        final Span span = shiftedSpan(label.span(), from, to, delta);
        return span == label.span() ? label : new Label(span, label.message(), label.style());
    }

    /**
     * Rebuilds a note only when at least one of its flat labels moves.
     *
     * @param note the immutable child note to inspect
     * @param from the source-unit id whose spans move
     * @param to the replacement source-unit id
     * @param delta the signed UTF-16 offset displacement
     * @return the original note or a copy carrying shifted labels
     * @throws IllegalArgumentException if moving a span leaves the non-negative {@code int} offset range
     */
    @NotNull
    @Contract(pure = true)
    private static Note shiftedNote(@NotNull final Note note, @NotNull final SourceId from,
                                    @NotNull final SourceId to, final int delta) {
        boolean changed = false;
        final List<Label> labels = new ArrayList<>(note.labels().size());
        for (final Label label : note.labels()) {
            final Label shifted = shiftedLabel(label, from, to, delta);
            labels.add(shifted);
            changed |= shifted != label;
        }
        return changed ? Note.of(note.kind(), note.message(), labels) : note;
    }

    /**
     * Rebuilds a suggestion only when at least one edit span moves.
     *
     * <p>The public suggestion factory restores unit/start/end ordering and rejects edits that overlap after their
     * source units are retargeted.
     *
     * @param suggestion the immutable fix alternative to inspect
     * @param from the source-unit id whose spans move
     * @param to the replacement source-unit id
     * @param delta the signed UTF-16 offset displacement
     * @return the original suggestion or a copy carrying shifted edits
     * @throws IllegalArgumentException if moving a span leaves the non-negative {@code int} offset range or if
     *         re-targeted edits overlap
     */
    @NotNull
    @Contract(pure = true)
    private static Suggestion shiftedSuggestion(@NotNull final Suggestion suggestion, @NotNull final SourceId from,
                                                @NotNull final SourceId to, final int delta) {
        boolean changed = false;
        final List<TextEdit> edits = new ArrayList<>(suggestion.edits().size());
        for (final TextEdit edit : suggestion.edits()) {
            final Span span = shiftedSpan(edit.span(), from, to, delta);
            if (span == edit.span()) {
                edits.add(edit);
            } else {
                edits.add(new TextEdit(span, edit.replacement()));
                changed = true;
            }
        }
        if (!changed) {
            return suggestion;
        }
        return Suggestion.of(suggestion.message(), suggestion.applicability(), edits).withStyle(suggestion.style());
    }

    /**
     * Rebuilds a trace frame only when its optional span moves.
     *
     * @param frame the immutable trace frame to inspect
     * @param from the source-unit id whose spans move
     * @param to the replacement source-unit id
     * @param delta the signed UTF-16 offset displacement
     * @return the original frame or a copy carrying the shifted span
     * @throws IllegalArgumentException if moving the span leaves the non-negative {@code int} offset range
     */
    @NotNull
    @Contract(pure = true)
    private static TraceFrame shiftedFrame(@NotNull final TraceFrame frame, @NotNull final SourceId from,
                                           @NotNull final SourceId to, final int delta) {
        final Span original = frame.span();
        if (original == null) {
            return frame;
        }
        final Span span = shiftedSpan(original, from, to, delta);
        return span == original ? frame : new TraceFrame(frame.description(), span);
    }
}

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

package de.splatgames.aether.nodes.diagnostic.render;

import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Resolves derived source spans and suggestions back to editable source units.
 *
 * <p>Resolution follows source-unit provenance at render time. It never mutates a diagnostic or materializes deferred
 * expansion text. The display walk may use covering ranges and synthesized anchors to preserve a useful location;
 * suggestion mapping is deliberately stricter and follows only exact copied argument spellings, so applying one edit
 * cannot change a macro body shared by multiple uses.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=resolveProvenance :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("macro.mc", "F(value)"));
 * final SourceUnit expanded = sources.beginExpansion(root.span(), "F", ExpansionKind.FUNCTION_MACRO)
 *         .appendCopied(root.span(2, 7), SegmentRole.ARGUMENT)
 *         .finish();
 * final ResolvedSpan resolved = Provenance.resolve(expanded.span(), sources);
 * return resolved.display() + " " + resolved.frames().getFirst().kind();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Bounds and malformed input</h2>
 * Every walk is iterative and stops after 256 provenance steps. Unknown, removed and pending units produce an absent
 * display or unmappable suggestion rather than an exception. Expanded-unit offsets outside the segment table are
 * clamped only for display lookup; the original span remains unchanged. A relocated display span is in bounds.
 *
 * <h2>Thread safety and performance</h2>
 * Every method is stateless and thread-safe. Resolution performs one unit lookup and at most two logarithmic segment
 * lookups per step. Suggestion mapping adds an {@code O(n log n)} overlap check over mapped edits. No cancellation
 * overload is offered because the package has no control-module dependency; the fixed step bound and input-linear edit
 * loop bound all work explicitly.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ResolvedSpan
 * @see Suggestion
 */
public final class Provenance {

    /**
     * Maximum shared number of phase-one and include-chain provenance steps.
     */
    private static final int MAX_STEPS = 256;

    /**
     * Prevents construction of the stateless provenance facade.
     */
    private Provenance() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves one span to editable display source and records its bounded origin chain.
     *
     * <p>Expanded and synthetic origins are followed first. Once an editable root or included unit is reached, its
     * include chain is recorded separately while the first editable span remains the display location. Frames are
     * retained in traversal order: each relocation is innermost first, and an included frame precedes any frames
     * needed to relocate its directive.
     *
     * <p>Argument relocation is based on the start segment's {@link SegmentRole#ARGUMENT} role. A covering range is
     * used only when the end segment is also an argument. Preprocessed-output and text-transform expansions add no
     * frame and
     * fall back to a zero-width mapped start instead of their whole-host call site.
     *
     * @param span the source span to resolve; offsets need not fit a live unit
     * @param sources the source-map lineage that owns the span identity
     * @return a new immutable resolution result
     * @throws NullPointerException if {@code span} or {@code sources} is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ResolvedSpan resolve(@NotNull final Span span, @NotNull final SourceMap sources) {
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(sources, "sources");
        final Walk walk = new Walk(sources);
        final Span display = walk.phaseOne(span);
        if (display != null) {
            Span cursor = display;
            while (true) {
                final SourceUnit unit = sources.findUnit(cursor.unit());
                if (unit == null || !(unit.origin() instanceof final SourceOrigin.Included included)) {
                    break;
                }
                if (walk.stepsAtLimit()) {
                    walk.markTruncated();
                    break;
                }
                walk.addFrame(new OriginFrame(
                        OriginKind.INCLUDED, included.directive(), null, unit.name(), false));
                walk.incrementStep();
                final Span next = walk.phaseOne(included.directive());
                if (next == null) {
                    break;
                }
                cursor = next;
            }
        }
        return new ResolvedSpan(span, display, walk.frames(), walk.truncated());
    }

    /**
     * Maps every edit of one suggestion to exact copied argument spelling in editable source.
     *
     * <p>The whole suggestion is absent as soon as one edit encounters unknown source, synthetic provenance,
     * definition text, a segment crossing, an out-of-range expanded span or the 256-step bound. Mapped edits are sorted
     * and checked together before construction; overlap after relocation therefore makes the whole suggestion absent.
     * Message, applicability and renderer style are preserved.
     *
     * @param suggestion the validated suggestion to map as one atomic alternative
     * @param sources the source-map lineage that owns every edit span
     * @return a mapped suggestion, or {@code null} when every edit cannot be applied together
     * @throws NullPointerException if {@code suggestion} or {@code sources} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static Suggestion mapToEditable(@NotNull final Suggestion suggestion,
                                           @NotNull final SourceMap sources) {
        Objects.requireNonNull(suggestion, "suggestion");
        Objects.requireNonNull(sources, "sources");
        final List<TextEdit> mapped = new ArrayList<>(suggestion.edits().size());
        for (final TextEdit edit : suggestion.edits()) {
            final Span target = mapEdit(edit.span(), sources);
            if (target == null) {
                return null;
            }
            mapped.add(new TextEdit(target, edit.replacement()));
        }
        if (!isApplicable(mapped)) {
            return null;
        }
        return Suggestion.of(suggestion.message(), suggestion.applicability(), mapped)
                .withStyle(suggestion.style());
    }

    /**
     * Reports whether an id currently names a root or included source unit.
     *
     * @param unit the lineage-local source id
     * @param sources the source map whose live table is queried
     * @return {@code true} only for a live editable unit; unknown, removed and pending ids return {@code false}
     * @throws NullPointerException if {@code unit} or {@code sources} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isEditable(@NotNull final SourceId unit, @NotNull final SourceMap sources) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(sources, "sources");
        final SourceUnit found = sources.findUnit(unit);
        return found != null && found.isEditable();
    }

    /**
     * Follows only exact argument spellings until an editable unit is reached.
     *
     * @param original the edit span to map
     * @param sources the owning source map
     * @return an editable span or {@code null} when strict mapping fails
     */
    @Nullable
    private static Span mapEdit(@NotNull final Span original, @NotNull final SourceMap sources) {
        Span cursor = original;
        int steps = 0;
        while (true) {
            final SourceUnit unit = sources.findUnit(cursor.unit());
            if (unit == null) {
                return null;
            }
            switch (unit.origin()) {
                case SourceOrigin.Root _, SourceOrigin.Included _ -> {
                    return cursor;
                }
                case SourceOrigin.Synthetic _ -> {
                    return null;
                }
                case final SourceOrigin.Expanded expanded -> {
                    final SegmentMap segments = expanded.segments();
                    if (segments.size() == 0 || cursor.start() > segments.length()
                            || cursor.end() > segments.length()) {
                        return null;
                    }
                    final int index = segments.indexAt(cursor.start());
                    if (segments.role(index) != SegmentRole.ARGUMENT) {
                        return null;
                    }
                    final Span spelling = segments.spellingOf(cursor.start(), cursor.end());
                    if (spelling == null) {
                        return null;
                    }
                    cursor = spelling;
                }
            }
            steps++;
            if (steps == MAX_STEPS) {
                return null;
            }
        }
    }

    /**
     * Checks the construction invariants that relocation can invalidate.
     *
     * <p>The same conflict rule occurs in {@code de.splatgames.aether.nodes.ide.internal.EditTable} and
     * {@code de.splatgames.aether.nodes.testkit.diagnostic.EditTable}, which collect the edits of many fixes. A change
     * of the rule belongs in all three.
     *
     * @param edits the non-null mapped edits
     * @return {@code true} when sorting leaves no no-op, overlap or same-position insertion conflict
     */
    @Contract(pure = true)
    private static boolean isApplicable(@NotNull final List<TextEdit> edits) {
        if (edits.isEmpty()) {
            return false;
        }
        final List<TextEdit> sorted = new ArrayList<>(edits);
        sorted.sort(Comparator.comparingInt((final TextEdit edit) -> edit.span().unit().index())
                .thenComparingInt(edit -> edit.span().start())
                .thenComparingInt(edit -> edit.span().end()));
        TextEdit previous = null;
        for (final TextEdit current : sorted) {
            if (current.span().isEmpty() && current.replacement().isEmpty()) {
                return false;
            }
            if (previous != null && previous.span().unit().equals(current.span().unit())
                    && (previous.span().end() > current.span().start()
                    || (previous.span().isEmpty() && current.span().isEmpty()
                    && previous.span().start() == current.span().start()))) {
                return false;
            }
            previous = current;
        }
        return true;
    }

    /**
     * Holds mutable state shared by both phases of one bounded resolution walk.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Walk {

        /**
         * Source lineage queried by every step.
         */
        @NotNull
        private final SourceMap sources;

        /**
         * Lazily allocated frame sequence.
         */
        @Nullable
        private List<OriginFrame> frames;

        /**
         * Number of origin and include transitions consumed.
         */
        private int steps;

        /**
         * Whether the depth guard stopped a transition that was still needed.
         */
        private boolean truncated;

        /**
         * Starts one empty walk over a source-map lineage.
         *
         * @param sources the source map queried by every step
         */
        private Walk(@NotNull final SourceMap sources) {
            this.sources = sources;
        }

        /**
         * Relocates through expanded and synthetic units until editable source is reached.
         *
         * @param original the phase-local starting span
         * @return an editable span, or {@code null} when the walk cannot reach one
         */
        @Nullable
        private Span phaseOne(@NotNull final Span original) {
            Span cursor = original;
            while (true) {
                final SourceUnit unit = this.sources.findUnit(cursor.unit());
                if (unit == null) {
                    return null;
                }
                switch (unit.origin()) {
                    case SourceOrigin.Root _, SourceOrigin.Included _ -> {
                        return cursor;
                    }
                    case final SourceOrigin.Synthetic synthetic -> {
                        if (this.stepsAtLimit()) {
                            this.markTruncated();
                            return null;
                        }
                        this.addFrame(new OriginFrame(
                                OriginKind.SYNTHETIC, synthetic.cause(), null, synthetic.description(), false));
                        this.incrementStep();
                        if (synthetic.cause() == null) {
                            return null;
                        }
                        cursor = synthetic.cause();
                    }
                    case final SourceOrigin.Expanded expanded -> {
                        if (this.stepsAtLimit()) {
                            this.markTruncated();
                            return null;
                        }
                        final ExpansionStep step = expansionStep(cursor, expanded);
                        if (!step.frameless()) {
                            this.addFrame(new OriginFrame(OriginKind.EXPANDED, expanded.callSite(),
                                    expanded.definitionSite(), expanded.name(), step.argument()));
                        }
                        this.incrementStep();
                        cursor = step.next();
                    }
                }
            }
        }

        /**
         * Appends one frame while keeping allocation absent for frame-free lineages.
         *
         * @param frame the non-null frame to append
         */
        private void addFrame(@NotNull final OriginFrame frame) {
            if (this.frames == null) {
                this.frames = new ArrayList<>();
            }
            this.frames.add(frame);
        }

        /**
         * Increments the shared transition counter after one successful origin step.
         */
        private void incrementStep() {
            this.steps++;
        }

        /**
         * Reports whether no further transition may be attempted.
         *
         * @return {@code true} when 256 steps have been consumed
         */
        @Contract(pure = true)
        private boolean stepsAtLimit() {
            return this.steps >= MAX_STEPS;
        }

        /**
         * Records that the depth guard, rather than a terminal origin, stopped the walk.
         */
        private void markTruncated() {
            this.truncated = true;
        }

        /**
         * Returns an immutable frame snapshot without allocating for a frame-free lineage.
         *
         * @return the complete frame list
         */
        @NotNull
        private List<OriginFrame> frames() {
            return this.frames == null ? List.of() : List.copyOf(this.frames);
        }

        /**
         * Reports whether the depth guard stopped this walk.
         *
         * @return the truncation flag
         */
        @Contract(pure = true)
        private boolean truncated() {
            return this.truncated;
        }
    }

    /**
     * Holds one already classified transition from an expanded unit.
     *
     * @param next the next span to follow
     * @param argument whether relocation used argument spelling or an anchor
     * @param frameless whether the expansion deliberately contributes no frame
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExpansionStep(@NotNull Span next, boolean argument, boolean frameless) {

        /**
         * Validates the required next span.
         *
         * @throws NullPointerException if {@code next} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ExpansionStep {
            Objects.requireNonNull(next, "next");
        }
    }

    /**
     * Selects the next display transition for one expanded-unit span.
     *
     * @param current the possibly out-of-bounds span in the expanded unit
     * @param expanded the immutable expanded origin
     * @return the classified next transition
     */
    @NotNull
    private static ExpansionStep expansionStep(@NotNull final Span current,
                                               @NotNull final SourceOrigin.Expanded expanded) {
        final SegmentMap segments = expanded.segments();
        final int length = segments.length();
        final int start = Math.min(current.start(), length);
        final int end = Math.min(Math.max(current.end(), start), length);
        final boolean frameless = expanded.kind() == ExpansionKind.PREPROCESSED_OUTPUT
                || expanded.kind() == ExpansionKind.TEXT_TRANSFORM;
        if (segments.size() == 0) {
            final Span fallback = frameless
                    ? Span.empty(expanded.callSite().unit(), expanded.callSite().start())
                    : expanded.callSite();
            return new ExpansionStep(fallback, false, frameless);
        }

        final int first = segments.indexAt(start);
        final int last = segments.indexAt(Math.max(start, end - 1));
        Span next = null;
        boolean argument = false;
        if (segments.role(first) == SegmentRole.ARGUMENT) {
            if (segments.role(last) == SegmentRole.ARGUMENT) {
                next = segments.coveringOrigin(start, end);
            }
            if (next == null && (segments.role(last) == SegmentRole.ARGUMENT || frameless)) {
                next = oneToOneStepOfStart(segments, expanded.callSite(), start);
            }
            argument = next != null;
        } else if (segments.role(first) == SegmentRole.SYNTHESIZED) {
            final Span origin = segments.origin(first);
            if (origin != null && origin.length() != segments.segmentLength(first)) {
                next = Span.empty(origin.unit(), origin.start());
                argument = true;
            }
        }
        if (next == null) {
            next = frameless
                    ? oneToOneStepOfStart(segments, expanded.callSite(), start)
                    : expanded.callSite();
        }
        return new ExpansionStep(next, argument, frameless);
    }

    /**
     * Maps one expanded offset through its segment start or falls back to the call-site start.
     *
     * @param segments the non-null segment table
     * @param callSite the expansion call site
     * @param start the clamped expanded-unit offset
     * @return a zero-width span at the mapped start
     */
    @NotNull
    private static Span oneToOneStepOfStart(@NotNull final SegmentMap segments,
                                            @NotNull final Span callSite, final int start) {
        if (segments.size() == 0) {
            return Span.empty(callSite.unit(), callSite.start());
        }
        final int index = segments.indexAt(start);
        final Span origin = segments.origin(index);
        if (origin != null && origin.length() == segments.segmentLength(index)) {
            return Span.empty(origin.unit(), origin.start() + start - segments.start(index));
        }
        if (origin != null) {
            return Span.empty(origin.unit(), origin.start());
        }
        return Span.empty(callSite.unit(), callSite.start());
    }
}

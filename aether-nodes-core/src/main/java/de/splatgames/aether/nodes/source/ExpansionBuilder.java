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

package de.splatgames.aether.nodes.source;

import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Records the text and segment provenance of one expanded source unit.
 *
 * <p>Copied segments retain definition or argument roles, synthesized segments retain an optional anchor, and spelled
 * segments point one-to-one into a scratch or synthetic unit. Adjacent compatible appends merge, while copies from an
 * expanded origin are split at every origin-segment boundary so a resulting segment never crosses one.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=recordExpansion :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("macro.cfg", "name"));
 * final SourceUnit expanded = sources.beginExpansion(root.span(), "WRAP", ExpansionKind.OBJECT_MACRO)
 *         .appendSynthesized("[")
 *         .appendCopied(root.span(), SegmentRole.DEFINITION)
 *         .appendSynthesized("]")
 *         .finish();
 * return expanded.text().asString();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Configuration and lifecycle</h2>
 * Definition site defaults to absent, hygiene to {@link HygieneMode#NONE}, layout to {@link ExpansionLayout#TEXT},
 * detail to {@link ProvenanceDetail#FULL}, and the unit name to {@code <name expansion>}. Configuration remains mutable
 * until the first non-empty append. A builder is single-use: after a successful {@link #finish()}, every operation
 * fails. A failed finish leaves it open and retryable.
 *
 * <h2>Thread safety and cost</h2>
 * Instances are confined to one thread. Appends are linear in appended text plus origin-segment boundaries. Finishing
 * is linear in the merged segment count and synthesized pool size. Every append checks the configured unit-length
 * bound before changing state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceMap#beginExpansion(Span, String, ExpansionKind)
 * @see SegmentMap
 */
public final class ExpansionBuilder {

    /**
     * Marks a segment produced by a copied append.
     */
    private static final byte COPIED = 0;

    /**
     * Marks a segment produced by a synthesized append.
     */
    private static final byte SYNTHESIZED = 1;

    /**
     * Marks a segment produced by a spelled append.
     */
    private static final byte SPELLED = 2;

    /**
     * Source map receiving the completed unit.
     */
    @NotNull
    private final SourceMap map;

    /**
     * Invocation or transform site anchoring the expansion.
     */
    @NotNull
    private final Span callSite;

    /**
     * Display name of the expansion operation.
     */
    @NotNull
    private final String name;

    /**
     * Operation classification retained in the origin.
     */
    @NotNull
    private final ExpansionKind kind;

    /**
     * Merged mutable segment rows in output order.
     */
    @NotNull
    private final List<SegmentData> segments = new ArrayList<>();

    /**
     * Materialized output accumulated only for text layout.
     */
    @NotNull
    private final StringBuilder text = new StringBuilder();

    /**
     * Optional source definition location.
     */
    @Nullable
    private Span definitionSite;

    /**
     * Recorded hygiene transparency.
     */
    @NotNull
    private HygieneMode hygiene = HygieneMode.NONE;

    /**
     * Selected text representation.
     */
    @NotNull
    private ExpansionLayout layout = ExpansionLayout.TEXT;

    /**
     * Selected provenance detail level.
     */
    @NotNull
    private ProvenanceDetail detail = ProvenanceDetail.FULL;

    /**
     * Display name assigned to the completed source unit.
     */
    @NotNull
    private String unitName;

    /**
     * UTF-16 length accumulated across merged segments.
     */
    private int length;

    /**
     * Becomes true only after successful registration.
     */
    private boolean finished;

    /**
     * Creates a fresh builder after the map validates the call site and depth.
     *
     * @param map the receiving lineage
     * @param callSite the validated invocation span
     * @param name the expansion display name
     * @param kind the expansion classification
     */
    ExpansionBuilder(@NotNull final SourceMap map, @NotNull final Span callSite,
                     @NotNull final String name, @NotNull final ExpansionKind kind) {
        this.map = map;
        this.callSite = callSite;
        this.name = name;
        this.kind = kind;
        this.unitName = "<" + name + " expansion>";
    }

    /**
     * Sets the optional definition-body site.
     *
     * @param definitionSite the definition span, or {@code null} when none exists
     * @return this builder
     * @throws IllegalArgumentException if the span is unknown, removed or out of bounds
     * @throws IllegalStateException if content was appended or the expansion is finished
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder definition(@Nullable final Span definitionSite) {
        this.requireConfigurable();
        if (definitionSite != null) {
            this.map.validateExpansionSpan(definitionSite);
        }
        this.definitionSite = definitionSite;
        return this;
    }

    /**
     * Sets the recorded hygiene mode.
     *
     * @param mode the hygiene transparency to retain
     * @return this builder
     * @throws NullPointerException if {@code mode} is {@code null}
     * @throws IllegalStateException if content was appended or the expansion is finished
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder hygiene(@NotNull final HygieneMode mode) {
        Objects.requireNonNull(mode, "mode");
        this.requireConfigurable();
        this.hygiene = mode;
        return this;
    }

    /**
     * Selects materialized or lazy text representation.
     *
     * @param layout the output layout
     * @return this builder
     * @throws NullPointerException if {@code layout} is {@code null}
     * @throws IllegalStateException if content was appended or the expansion is finished
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder layout(@NotNull final ExpansionLayout layout) {
        Objects.requireNonNull(layout, "layout");
        this.requireConfigurable();
        this.layout = layout;
        return this;
    }

    /**
     * Sets the retained provenance detail level.
     *
     * @param detail the detail level to record
     * @return this builder
     * @throws NullPointerException if {@code detail} is {@code null}
     * @throws IllegalStateException if content was appended or the expansion is finished
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder detail(@NotNull final ProvenanceDetail detail) {
        Objects.requireNonNull(detail, "detail");
        this.requireConfigurable();
        this.detail = detail;
        return this;
    }

    /**
     * Sets the completed source unit's display name.
     *
     * @param unitName the non-null source-text display name
     * @return this builder
     * @throws NullPointerException if {@code unitName} is {@code null}
     * @throws IllegalStateException if content was appended or the expansion is finished
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder unitName(@NotNull final String unitName) {
        Objects.requireNonNull(unitName, "unitName");
        this.requireConfigurable();
        this.unitName = unitName;
        return this;
    }

    /**
     * Appends copied definition or argument text.
     *
     * @param origin the one-to-one source spelling
     * @param role {@link SegmentRole#DEFINITION} or {@link SegmentRole#ARGUMENT}
     * @return this builder
     * @throws NullPointerException if {@code origin} or {@code role} is {@code null}
     * @throws IllegalArgumentException if the role is synthesized or the span is unknown, removed or out of bounds
     * @throws IllegalStateException if the expansion is finished
     * @throws SourceLimitException if the resulting output would exceed the unit-length limit
     */
    @NotNull
    @Contract(value = "_, _ -> this", mutates = "this")
    public ExpansionBuilder appendCopied(@NotNull final Span origin, @NotNull final SegmentRole role) {
        return this.appendCopiedInternal(origin, role, null);
    }

    /**
     * Appends copied definition or argument text with a sparse hygiene-resolution override.
     *
     * <p>The override is attached to every piece created when the origin crosses expansion-segment boundaries and
     * prevents merging on both sides.
     *
     * @param origin the one-to-one source spelling
     * @param role {@link SegmentRole#DEFINITION} or {@link SegmentRole#ARGUMENT}
     * @param resolvedAt the location whose syntax context controls resolution
     * @return this builder
     * @throws NullPointerException if any parameter is {@code null}
     * @throws IllegalArgumentException if the role is synthesized or either span is invalid
     * @throws IllegalStateException if the expansion is finished
     * @throws SourceLimitException if the resulting output would exceed the unit-length limit
     */
    @NotNull
    @Contract(value = "_, _, _ -> this", mutates = "this")
    public ExpansionBuilder appendCopied(@NotNull final Span origin, @NotNull final SegmentRole role,
                                         @NotNull final Span resolvedAt) {
        Objects.requireNonNull(resolvedAt, "resolvedAt");
        return this.appendCopiedInternal(origin, role, resolvedAt);
    }

    /**
     * Appends unanchored synthesized text.
     *
     * @param synthesized the text produced by the expansion
     * @return this builder
     * @throws NullPointerException if {@code synthesized} is {@code null}
     * @throws IllegalStateException if the expansion is finished
     * @throws SourceLimitException if the resulting output would exceed the unit-length limit
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder appendSynthesized(@NotNull final String synthesized) {
        return this.appendSynthesized(synthesized, null);
    }

    /**
     * Appends synthesized text with an optional provenance anchor.
     *
     * <p>An anchor whose length equals the synthesized text must contain exactly the same characters, because the
     * compact segment table represents such a row as a one-to-one spelling. Use {@link #appendSpelled(Span)} for an
     * intentional one-to-one synthetic spelling, or use a different-length anchor such as an empty position. Adjacent
     * synthesized appends with the same anchor remain separate when merging them would make their accumulated output
     * length equal to the anchor length.
     *
     * @param synthesized the text produced by the expansion
     * @param anchor the optional source anchor
     * @return this builder
     * @throws NullPointerException if {@code synthesized} is {@code null}
     * @throws IllegalArgumentException if the anchor is invalid or an equal-length anchor spells different text
     * @throws IllegalStateException if the expansion is finished
     * @throws SourceLimitException if the resulting output would exceed the unit-length limit
     */
    @NotNull
    @Contract(value = "_, _ -> this", mutates = "this")
    public ExpansionBuilder appendSynthesized(@NotNull final String synthesized, @Nullable final Span anchor) {
        Objects.requireNonNull(synthesized, "synthesized");
        this.requireOpen();
        if (anchor != null) {
            this.map.validateExpansionSpan(anchor);
        }
        if (synthesized.isEmpty()) {
            return this;
        }
        this.checkLength(synthesized.length());
        if (anchor != null && anchor.length() == synthesized.length()) {
            final StringBuilder anchored = new StringBuilder(anchor.length());
            this.map.appendOriginText(anchor, anchored);
            if (!anchored.toString().equals(synthesized)) {
                throw new IllegalArgumentException(
                        "synthesized text length " + synthesized.length() + " equals anchor length "
                                + anchor.length() + " but the characters differ; use appendSpelled(Span) or an anchor"
                                + " of a different length");
            }
        }

        final SegmentData previous = this.lastSegment();
        if (previous != null && previous.producer == SYNTHESIZED && previous.resolvedAt == null
                && Objects.equals(previous.origin(), anchor)
                && previous.length + synthesized.length() != previous.originLength) {
            previous.length += synthesized.length();
            previous.synthesizedText.append(synthesized);
        } else {
            this.segments.add(SegmentData.synthesized(synthesized, anchor));
        }
        if (this.layout == ExpansionLayout.TEXT) {
            this.text.append(synthesized);
        }
        this.length += synthesized.length();
        return this;
    }

    /**
     * Appends a one-to-one spelling from a scratch or synthetic unit.
     *
     * @param spelling the exact synthetic spelling to copy
     * @return this builder
     * @throws NullPointerException if {@code spelling} is {@code null}
     * @throws IllegalArgumentException if the span is invalid or its unit is neither pending scratch nor synthetic
     * @throws IllegalStateException if the expansion is finished
     * @throws SourceLimitException if the resulting output would exceed the unit-length limit
     */
    @NotNull
    @Contract(value = "_ -> this", mutates = "this")
    public ExpansionBuilder appendSpelled(@NotNull final Span spelling) {
        Objects.requireNonNull(spelling, "spelling");
        this.requireOpen();
        this.map.validateExpansionSpan(spelling);
        if (!this.map.isSpellingUnit(spelling.unit())) {
            throw new IllegalArgumentException(
                    "spelled segments require a scratch or synthetic source unit: " + spelling);
        }
        if (spelling.isEmpty()) {
            return this;
        }
        this.checkLength(spelling.length());
        final StringBuilder spelledText = new StringBuilder(spelling.length());
        if (this.layout == ExpansionLayout.TEXT) {
            this.map.appendOriginText(spelling, spelledText);
        }

        final SegmentData previous = this.lastSegment();
        if (previous != null && previous.producer == SPELLED && previous.resolvedAt == null
                && previous.originUnit == spelling.unit().index()
                && previous.originStart + previous.originLength == spelling.start()) {
            previous.length += spelling.length();
            previous.originLength += spelling.length();
        } else {
            this.segments.add(SegmentData.spelled(spelling));
        }
        if (this.layout == ExpansionLayout.TEXT) {
            this.text.append(spelledText);
        }
        this.length += spelling.length();
        return this;
    }

    /**
     * Returns the output length accumulated so far.
     *
     * @return the UTF-16 length after all successful appends
     * @throws IllegalStateException if the expansion is finished
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int length() {
        this.requireOpen();
        return this.length;
    }

    /**
     * Returns the number of provenance rows after merging and origin-boundary splitting.
     *
     * @return the current merged segment count
     * @throws IllegalStateException if the expansion is finished
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int segmentCount() {
        this.requireOpen();
        return this.segments.size();
    }

    /**
     * Builds the immutable segment table and registers the expanded source unit.
     *
     * <p>Text layout registers the accumulated text immediately. Virtual layout registers only its length and segment
     * table, then computes text on the first {@link SourceUnit#text()} call. Equal expansions are interned according to
     * the source map's ordinary version rules. A failed limit check or registration leaves the builder unfinished.
     *
     * @return the interned or newly allocated expanded unit
     * @throws IllegalStateException if the expansion is finished or called from the map's sweep predicate
     * @throws SourceLimitException if registration exceeds a source limit
     */
    @NotNull
    public SourceUnit finish() {
        this.requireOpen();
        final int size = this.segments.size();
        final int[] lengths = new int[size];
        final byte[] roles = new byte[size];
        final int[] originUnits = new int[size];
        final int[] originStarts = new int[size];
        final int[] originLengths = new int[size];
        int overrideCount = 0;
        for (int index = 0; index < size; index++) {
            if (this.segments.get(index).resolvedAt != null) {
                overrideCount++;
            }
        }
        final int[] overrideSegments = new int[overrideCount];
        final Span[] overrides = new Span[overrideCount];
        final StringBuilder pool = this.layout == ExpansionLayout.VIRTUAL ? new StringBuilder() : null;
        int override = 0;
        for (int index = 0; index < size; index++) {
            final SegmentData segment = this.segments.get(index);
            lengths[index] = segment.length;
            roles[index] = roleCode(segment.role);
            originUnits[index] = segment.originUnit;
            originStarts[index] = segment.originStart;
            originLengths[index] = segment.originLength;
            if (segment.resolvedAt != null) {
                overrideSegments[override] = index;
                overrides[override] = segment.resolvedAt;
                override++;
            }
            final boolean oneToOne = segment.originUnit >= 0 && segment.originLength == segment.length;
            if (pool != null && segment.role == SegmentRole.SYNTHESIZED && !oneToOne) {
                pool.append(segment.synthesizedText);
            }
        }
        final SegmentMap segmentMap = SegmentMap.of(
                lengths, roles, originUnits, originStarts, originLengths, overrideSegments, overrides,
                pool == null ? null : pool.toString());
        final SourceOrigin.Expanded origin = new SourceOrigin.Expanded(
                this.callSite, this.definitionSite, this.name, this.kind,
                this.hygiene, this.layout, this.detail, segmentMap);
        final SourceUnit result;
        if (this.layout == ExpansionLayout.TEXT) {
            result = this.map.addExpanded(origin, SourceText.of(this.unitName, this.text.toString()));
        } else {
            result = this.map.addExpandedDeferred(origin, this.unitName);
        }
        this.finished = true;
        return result;
    }

    /**
     * Returns a bounded summary without source text.
     *
     * @return the expansion kind, merged count, length and layout
     * @throws IllegalStateException if the expansion is finished
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        this.requireOpen();
        return "ExpansionBuilder[" + this.name + ", segments=" + this.segments.size()
                + ", length=" + this.length + ", " + this.layout + "]";
    }

    /**
     * Encodes the closed segment-role declaration order without invoking {@link Enum#ordinal()}.
     *
     * @param role the non-null segment role
     * @return the compact code expected by {@link SegmentMap}
     */
    private static byte roleCode(@NotNull final SegmentRole role) {
        return switch (role) {
            case DEFINITION -> 0;
            case ARGUMENT -> 1;
            case SYNTHESIZED -> 2;
        };
    }

    /**
     * Implements copied appends with optional resolved-at data.
     *
     * @param origin the copied source span
     * @param role the required copied role
     * @param resolvedAt the optional resolution override
     * @return this builder
     * @throws NullPointerException if {@code origin} or {@code role} is {@code null}
     * @throws IllegalArgumentException if the role is synthesized or either span is invalid
     */
    @NotNull
    private ExpansionBuilder appendCopiedInternal(@NotNull final Span origin, @NotNull final SegmentRole role,
                                                   @Nullable final Span resolvedAt) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(role, "role");
        this.requireOpen();
        if (role == SegmentRole.SYNTHESIZED) {
            throw new IllegalArgumentException("copied segments must be DEFINITION or ARGUMENT");
        }
        this.map.validateExpansionSpan(origin);
        if (resolvedAt != null) {
            this.map.validateExpansionSpan(resolvedAt);
        }
        if (origin.isEmpty()) {
            return this;
        }
        this.checkLength(origin.length());
        final StringBuilder copiedText = new StringBuilder(origin.length());
        if (this.layout == ExpansionLayout.TEXT) {
            this.map.appendOriginText(origin, copiedText);
        }

        final SourceUnit originUnit = this.map.findUnit(origin.unit());
        if (originUnit != null && originUnit.origin() instanceof SourceOrigin.Expanded) {
            final SegmentMap originSegments = Objects.requireNonNull(originUnit.segments(), "segments");
            int cursor = origin.start();
            while (cursor < origin.end()) {
                final int originSegment = originSegments.indexAt(cursor);
                final int boundary = originSegments.start(originSegment)
                        + originSegments.segmentLength(originSegment);
                final int pieceEnd = Math.min(origin.end(), boundary);
                this.appendCopiedPiece(
                        Span.of(origin.unit(), cursor, pieceEnd), role, resolvedAt, originSegment);
                cursor = pieceEnd;
            }
        } else {
            this.appendCopiedPiece(origin, role, resolvedAt, -1);
        }
        if (this.layout == ExpansionLayout.TEXT) {
            this.text.append(copiedText);
        }
        this.length += origin.length();
        return this;
    }

    /**
     * Appends or merges one copied piece already confined to an origin segment.
     *
     * @param origin the non-empty copied piece
     * @param role the copied role
     * @param resolvedAt the optional resolution override
     * @param confinement the origin segment index, or {@code -1} for a non-expanded origin
     */
    private void appendCopiedPiece(@NotNull final Span origin, @NotNull final SegmentRole role,
                                   @Nullable final Span resolvedAt, final int confinement) {
        final SegmentData previous = this.lastSegment();
        if (previous != null && previous.producer == COPIED && previous.role == role
                && previous.originUnit == origin.unit().index()
                && previous.originStart + previous.originLength == origin.start()
                && previous.resolvedAt == null && resolvedAt == null
                && previous.confinement == confinement) {
            previous.length += origin.length();
            previous.originLength += origin.length();
            return;
        }
        this.segments.add(SegmentData.copied(origin, role, resolvedAt, confinement));
    }

    /**
     * Returns the final segment row without allocating a view.
     *
     * @return the last row, or {@code null} while no content exists
     */
    @Nullable
    private SegmentData lastSegment() {
        return this.segments.isEmpty() ? null : this.segments.getLast();
    }

    /**
     * Checks the resulting length with overflow-safe arithmetic before mutation.
     *
     * @param appendedLength the non-negative append size
     * @throws SourceLimitException if the proposed unit length exceeds the configured maximum
     */
    private void checkLength(final int appendedLength) {
        final long proposed = (long) this.length + appendedLength;
        if (proposed > this.map.limits().maxUnitLength()) {
            throw new SourceLimitException(
                    SourceLimit.UNIT_LENGTH, this.map.limits().maxUnitLength(), proposed, this.callSite);
        }
    }

    /**
     * Rejects configuration after content or completion.
     *
     * @throws IllegalStateException if content exists or the expansion is finished
     */
    private void requireConfigurable() {
        this.requireOpen();
        if (!this.segments.isEmpty()) {
            throw new IllegalStateException("expansion content has already been appended");
        }
    }

    /**
     * Rejects every operation after successful completion.
     *
     * @throws IllegalStateException if the expansion is finished
     */
    private void requireOpen() {
        if (this.finished) {
            throw new IllegalStateException("expansion is finished");
        }
    }

    /**
     * Holds one mutable row while adjacent appends can still merge into it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SegmentData {

        /**
         * Output length, extended by compatible merges.
         */
        private int length;

        /**
         * Stable segment role.
         */
        @NotNull
        private final SegmentRole role;

        /**
         * Origin unit index, or {@code -1} without an origin.
         */
        private final int originUnit;

        /**
         * Origin start, or zero without an origin.
         */
        private final int originStart;

        /**
         * Origin length, extended only by copied and spelled merges.
         */
        private int originLength;

        /**
         * Optional sparse hygiene-resolution override.
         */
        @Nullable
        private final Span resolvedAt;

        /**
         * Producer category controlling merge and pooling rules.
         */
        private final byte producer;

        /**
         * Origin segment index enforcing copied-segment confinement.
         */
        private final int confinement;

        /**
         * Complete synthesized characters retained across merging.
         */
        @NotNull
        private final StringBuilder synthesizedText;

        /**
         * Creates one mutable row from validated scalar data.
         *
         * @param length the positive output length
         * @param role the segment role
         * @param originUnit the origin index or {@code -1}
         * @param originStart the origin start
         * @param originLength the origin length
         * @param resolvedAt the optional resolution override
         * @param producer the producer category
         * @param confinement the copied origin-segment index
         * @param synthesizedText retained synthesized characters
         */
        private SegmentData(final int length, @NotNull final SegmentRole role, final int originUnit,
                            final int originStart, final int originLength, @Nullable final Span resolvedAt,
                            final byte producer, final int confinement,
                            @NotNull final StringBuilder synthesizedText) {
            this.length = length;
            this.role = role;
            this.originUnit = originUnit;
            this.originStart = originStart;
            this.originLength = originLength;
            this.resolvedAt = resolvedAt;
            this.producer = producer;
            this.confinement = confinement;
            this.synthesizedText = synthesizedText;
        }

        /**
         * Creates one copied row.
         *
         * @param origin the non-empty copied span
         * @param role the copied role
         * @param resolvedAt the optional override
         * @param confinement the origin-segment index
         * @return a mutable copied row
         */
        @NotNull
        private static SegmentData copied(@NotNull final Span origin, @NotNull final SegmentRole role,
                                          @Nullable final Span resolvedAt, final int confinement) {
            return new SegmentData(origin.length(), role, origin.unit().index(), origin.start(), origin.length(),
                    resolvedAt, COPIED, confinement, new StringBuilder());
        }

        /**
         * Creates one synthesized row.
         *
         * @param text the non-empty synthesized text
         * @param anchor the optional anchor
         * @return a mutable synthesized row
         */
        @NotNull
        private static SegmentData synthesized(@NotNull final String text, @Nullable final Span anchor) {
            final int unit = anchor == null ? -1 : anchor.unit().index();
            final int start = anchor == null ? 0 : anchor.start();
            final int originLength = anchor == null ? 0 : anchor.length();
            return new SegmentData(text.length(), SegmentRole.SYNTHESIZED, unit, start, originLength,
                    null, SYNTHESIZED, -1, new StringBuilder(text));
        }

        /**
         * Creates one one-to-one synthetic spelling row.
         *
         * @param spelling the non-empty scratch or synthetic span
         * @return a mutable spelled row
         */
        @NotNull
        private static SegmentData spelled(@NotNull final Span spelling) {
            return new SegmentData(spelling.length(), SegmentRole.SYNTHESIZED,
                    spelling.unit().index(), spelling.start(), spelling.length(),
                    null, SPELLED, -1, new StringBuilder());
        }

        /**
         * Reconstructs the optional origin span for anchor equality checks.
         *
         * @return the row origin, or {@code null}
         */
        @Nullable
        private Span origin() {
            return this.originUnit < 0 ? null
                    : Span.of(this.originUnit, this.originStart, this.originStart + this.originLength);
        }
    }
}

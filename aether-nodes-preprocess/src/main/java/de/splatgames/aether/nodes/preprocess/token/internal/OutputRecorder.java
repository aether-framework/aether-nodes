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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.preprocess.PreprocessReport;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.source.ExpansionBuilder;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceLimitException;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.function.IntPredicate;
import java.util.function.IntSupplier;

/**
 * Records final non-EOF rows, reduced-detail groups, and sparse input-lexer diagnostic ownership.
 *
 * <p>Only one reduced-detail group can be open because groups correspond to top-level invocations. Closing a flattened
 * group rewrites its pending row locations into one virtual expansion unit; closing a no-detail group anchors all rows
 * to the complete call site in the root or an included input unit. Final assembly metadata is derived after every group
 * has closed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class OutputRecorder {

    /**
     * Marks a row that can preserve the original gap before it during assembly.
     */
    static final int ASSEMBLY_CONTIGUOUS = 1;
    /**
     * Marks a row whose location is a no-detail group anchor rather than its spelling.
     */
    static final int ASSEMBLY_ANCHORED = 1 << 1;

    /**
     * Configured output provenance detail.
     */
    @NotNull private final ProvenanceDetail detail;
    /**
     * Active source-map lineage.
     */
    @NotNull private final SourceMap sources;
    /**
     * Root source unit.
     */
    @NotNull private final SourceUnit root;
    /**
     * Effective run cancellation.
     */
    @NotNull private final Cancellation cancellation;
    /**
     * Session source-sequence allocator.
     */
    @NotNull private final IntSupplier sequenceIds;
    /**
     * Tests whether a unit is an input unit of this run.
     */
    @NotNull private final IntPredicate inputUnits;
    /**
     * Final non-EOF rows.
     */
    @NotNull private final Rows rows = new Rows();
    /**
     * Attached lexer diagnostics in output order.
     */
    @NotNull private final List<Diagnostic> diagnostics = new ArrayList<>();
    /**
     * Owners parallel to {@link #diagnostics}.
     */
    @NotNull private int[] diagnosticOwners = new int[16];
    /**
     * Number of populated diagnostic-owner entries.
     */
    private int diagnosticSize;
    /**
     * Completed group-row processing operations.
     */
    private long groupOperations;
    /**
     * Next group-row cancellation threshold.
     */
    private long nextGroupPoll = 1_024L;
    /**
     * First output row belonging to the open group, or {@code -1}.
     */
    private int groupStart = -1;
    /**
     * Initial group call site, or {@code null}.
     */
    @Nullable private Span groupAnchor;
    /**
     * Furthest consumed call-site-unit offset belonging to the group.
     */
    private int groupEnd;
    /**
     * Furthest invocation-argument offset used only to classify flattened rows.
     */
    private int groupArgumentEnd;
    /**
     * First invoked macro name, or {@code null}.
     */
    @Nullable private String groupName;
    /**
     * First invocation kind, or {@code null}.
     */
    @Nullable private ExpansionKind groupKind;
    /**
     * Usable first-macro definition span, or {@code null}.
     */
    @Nullable private Span groupDefinition;
    /**
     * Session scratch unit that supplies synthesized spellings, or {@code -1} before allocation.
     */
    private int scratchSpellingUnit = -1;

    /**
     * Creates one session-confined recorder.
     *
     * @param detail configured provenance detail
     * @param sources active source-map lineage
     * @param root root source unit
     * @param cancellation effective cancellation
     * @param sequenceIds session sequence allocator
     * @param inputUnits predicate recognizing root and included input units
     * @throws NullPointerException if an argument is {@code null}
     */
    public OutputRecorder(@NotNull final ProvenanceDetail detail,
            @NotNull final SourceMap sources,
            @NotNull final SourceUnit root,
            @NotNull final Cancellation cancellation,
            @NotNull final IntSupplier sequenceIds,
            @NotNull final IntPredicate inputUnits) {
        this.detail = Objects.requireNonNull(detail, "detail");
        this.sources = Objects.requireNonNull(sources, "sources");
        this.root = Objects.requireNonNull(root, "root");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.sequenceIds = Objects.requireNonNull(sequenceIds, "sequenceIds");
        this.inputUnits = Objects.requireNonNull(inputUnits, "inputUnits");
    }

    /**
     * Appends one row from another store.
     *
     * @param source source row store
     * @param index source row index
     * @return appended final-output index
     * @throws NullPointerException if {@code source} is {@code null}
     */
    public int append(@NotNull final Rows source, final int index) {
        return this.rows.appendFrom(Objects.requireNonNull(source, "source"), index);
    }

    /**
     * Records the session-local source unit used for synthesized spellings.
     *
     * @param unit session scratch source-unit id
     * @throws IllegalArgumentException if {@code unit} is negative or differs from a recorded unit
     */
    public void setScratchSpellingUnit(final int unit) {
        if (unit < 0 || this.scratchSpellingUnit >= 0 && this.scratchSpellingUnit != unit) {
            throw new IllegalArgumentException("inconsistent scratch spelling unit: " + unit);
        }
        this.scratchSpellingUnit = unit;
    }

    /**
     * Attaches pending diagnostics to one output row.
     *
     * @param owner final-output row index
     * @param pending diagnostics in input processing order
     * @throws NullPointerException if {@code pending} or one of its elements is {@code null}
     */
    public void attach(final int owner, @NotNull final List<Diagnostic> pending) {
        Objects.requireNonNull(pending, "pending");
        for (final Diagnostic diagnostic : pending) {
            this.ensureDiagnosticCapacity(this.diagnosticSize + 1);
            this.diagnostics.add(Objects.requireNonNull(diagnostic, "diagnostic"));
            this.diagnosticOwners[this.diagnosticSize++] = owner;
        }
    }

    /**
     * Opens one top-level reduced-detail group.
     *
     * @param callSite initial invocation call site in an input unit
     * @param name first invoked macro name
     * @param kind first invocation kind
     * @param definition usable first-macro definition span, or {@code null}
     * @param argumentEnd exclusive end of the furthest consumed argument row in the call-site unit
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalStateException if a group is already open
     * @throws IllegalArgumentException if the call site is not in an input unit or {@code argumentEnd} lies before the
     *         call-site end or after the call-site unit
     */
    public void openGroup(@NotNull final Span callSite,
            @NotNull final String name,
            @NotNull final ExpansionKind kind,
            @Nullable final Span definition,
            final int argumentEnd) {
        Objects.requireNonNull(callSite, "callSite");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        if (this.groupAnchor != null) {
            throw new IllegalStateException("a reduced-detail token group is already open");
        }
        final SourceUnit callUnit = this.sources.findUnit(callSite.unit());
        if (!this.inputUnits.test(callSite.unit().index())
                || callUnit == null || callSite.end() > callUnit.length()) {
            throw new IllegalArgumentException("group call site is not in an input unit: " + callSite);
        }
        if (argumentEnd < callSite.end() || argumentEnd > callUnit.length()) {
            throw new IllegalArgumentException(
                    "group argument end " + argumentEnd + " is outside the call-site unit: " + callSite);
        }
        this.groupStart = this.rows.size();
        this.groupAnchor = callSite;
        this.groupEnd = callSite.end();
        this.groupArgumentEnd = argumentEnd;
        this.groupName = name;
        this.groupKind = kind;
        this.groupDefinition = definition;
    }

    /**
     * Extends an open group through one consumed row in its call-site unit.
     *
     * <p>Rows from another included unit never enlarge the source span of the invocation that entered it.
     *
     * @param unit row input unit
     * @param end exclusive row end
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    public void extendGroup(@NotNull final SourceUnit unit, final int end) {
        Objects.requireNonNull(unit, "unit");
        if (this.groupAnchor != null && this.groupAnchor.unit().equals(unit.id())) {
            this.groupEnd = Math.max(this.groupEnd, end);
        }
    }

    /**
     * Reports whether a reduced-detail group is open.
     *
     * @return whether a group awaits closing
     */
    public boolean hasOpenGroup() {
        return this.groupAnchor != null;
    }

    /**
     * Returns the complete input-unit anchor of the open reduced-detail group.
     *
     * <p>Nested expansion rows do not have an independently public source location at reduced detail. Callers use this
     * evolving call-site span for nested invocations and diagnostics until {@link #closeGroup()} applies it to output
     * rows.
     *
     * @return current complete group anchor, or {@code null} when no group is open
     */
    @Nullable
    public Span groupAnchor() {
        if (this.groupAnchor == null) {
            return null;
        }
        return Span.of(
                this.groupAnchor.unit(), this.groupAnchor.start(), Math.max(this.groupAnchor.end(), this.groupEnd));
    }

    /**
     * Closes the current reduced-detail group, if any.
     *
     * <p>If a flattened unit cannot be registered, its rows are first converted to safe call-site anchors so the caller
     * can still finalize structurally valid output before reporting the source limit.
     *
     * @throws SourceLimitException if a flattened expansion unit exceeds source-map limits
     * @throws IllegalStateException if a full-detail recorder owns an open group
     */
    public void closeGroup() throws SourceLimitException {
        if (this.groupAnchor == null) {
            return;
        }
        if (this.rows.size() <= this.groupStart) {
            this.groupStart = -1;
            this.groupAnchor = null;
            this.groupEnd = 0;
            this.groupArgumentEnd = 0;
            this.groupName = null;
            this.groupKind = null;
            this.groupDefinition = null;
            return;
        }
        final Span callSite = Span.of(
                this.groupAnchor.unit(), this.groupAnchor.start(), Math.max(this.groupAnchor.end(), this.groupEnd));
        try {
            if (this.detail == ProvenanceDetail.NONE) {
                this.anchorGroup(callSite);
            } else if (this.detail == ProvenanceDetail.FLATTENED) {
                try {
                    this.flattenGroup(callSite);
                } catch (final SourceLimitException failure) {
                    this.anchorGroup(callSite);
                    throw failure;
                }
            } else {
                throw new IllegalStateException("FULL detail cannot own a reduced-detail group");
            }
        } finally {
            this.groupStart = -1;
            this.groupAnchor = null;
            this.groupEnd = 0;
            this.groupArgumentEnd = 0;
            this.groupName = null;
            this.groupKind = null;
            this.groupDefinition = null;
        }
    }

    /**
     * Returns final non-EOF token count.
     *
     * @return row count
     */
    public int size() {
        return this.rows.size();
    }

    /**
     * Returns mutable final rows for terminal diagnostics and detail processing.
     *
     * @return session-confined rows
     */
    @NotNull
    public Rows rows() {
        return this.rows;
    }

    /**
     * Discards the suffix beginning with the first row that spells from one unavailable source unit.
     *
     * <p>Scratch sealing can fail after rows have been recorded. A final output must never retain a spelling into that
     * pending unit, so the containing run stops and removes the affected suffix. Diagnostics owned by that suffix are
     * returned to the session, which gives them a surviving final owner or reports them when no output remains.
     *
     * @param unit unavailable spelling unit id
     * @return diagnostics detached with the discarded suffix, in input processing order
     */
    @NotNull
    public List<Diagnostic> discardFromFirstSpellingUnit(final int unit) {
        int retained = this.rows.size();
        for (int index = 0; index < this.rows.size(); index++) {
            if (this.rows.spellingUnit(index) == unit) {
                retained = index;
                break;
            }
        }
        if (retained == this.rows.size()) {
            return List.of();
        }
        this.rows.truncate(retained);
        int firstDiscardedDiagnostic = this.diagnosticSize;
        while (firstDiscardedDiagnostic > 0
                && this.diagnosticOwners[firstDiscardedDiagnostic - 1] >= retained) {
            firstDiscardedDiagnostic--;
        }
        final List<Diagnostic> discarded = List.copyOf(
                this.diagnostics.subList(firstDiscardedDiagnostic, this.diagnosticSize));
        this.diagnostics.subList(firstDiscardedDiagnostic, this.diagnosticSize).clear();
        this.diagnosticSize = firstDiscardedDiagnostic;
        return discarded;
    }

    /**
     * Trims arrays, appends EOF metadata, and creates the immutable internal output.
     *
     * @param config immutable engine configuration
     * @param root root unit
     * @param rootTokens root token buffer
     * @param report completed run report
     * @param macros final macro environment
     * @param cancellation effective cancellation source
     * @return immutable token output
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if a reduced-detail group remains open
     */
    @NotNull
    public TokenOutput finish(@NotNull final TokenEngineConfig config,
            @NotNull final SourceUnit root,
            @NotNull final TokenBuffer rootTokens,
            @NotNull final PreprocessReport report,
            @NotNull final MacroTable macros,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(rootTokens, "rootTokens");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        if (this.groupAnchor != null) {
            throw new IllegalStateException("a reduced-detail token group remains open");
        }
        final int count = this.rows.size();
        final int size = count + 1;
        final char[] kinds = new char[size];
        final byte[] flags = new byte[size];
        final byte[] assemblyFlags = new byte[size];
        final int[] locationUnits = new int[size];
        final int[] locationStarts = new int[size];
        final int[] locationEnds = new int[size];
        final int[] spellingUnits = new int[size];
        final int[] spellingStarts = new int[size];
        final int[] spellingEnds = new int[size];
        int operationsUntilPoll = 1_024;
        for (int index = 0; index < count; index++) {
            if (--operationsUntilPoll == 0) {
                cancellation.checkCancelled();
                operationsUntilPoll = 1_024;
            }
            kinds[index] = (char) this.rows.kind(index);
            flags[index] = (byte) (this.rows.flags(index) & TokenFlags.ALL & ~TokenFlags.JOINT_WITH_NEXT);
            if ((this.rows.auxiliary(index) & Rows.ANCHORED) != 0) {
                assemblyFlags[index] |= ASSEMBLY_ANCHORED;
            }
            locationUnits[index] = this.rows.locationUnit(index);
            locationStarts[index] = this.rows.locationStart(index);
            locationEnds[index] = this.rows.locationEnd(index);
            spellingUnits[index] = this.rows.spellingUnit(index);
            spellingStarts[index] = this.rows.spellingStart(index);
            spellingEnds[index] = this.rows.spellingEnd(index);
        }
        for (int index = 0; index + 1 < count; index++) {
            if (--operationsUntilPoll == 0) {
                cancellation.checkCancelled();
                operationsUntilPoll = 1_024;
            }
            if ((assemblyFlags[index] & ASSEMBLY_ANCHORED) == 0
                    && (assemblyFlags[index + 1] & ASSEMBLY_ANCHORED) == 0
                    && this.rows.sourceSequence(index) >= 0
                    && this.rows.sourceSequence(index) == this.rows.sourceSequence(index + 1)
                    && this.rows.sourceIndex(index + 1) == this.rows.sourceIndex(index) + 1) {
                assemblyFlags[index + 1] |= ASSEMBLY_CONTIGUOUS;
                if (this.rows.locationUnit(index) == this.rows.locationUnit(index + 1)
                        && this.rows.locationEnd(index) == this.rows.locationStart(index + 1)) {
                    flags[index] |= (byte) TokenFlags.JOINT_WITH_NEXT;
                }
            }
        }
        final int eof = rootTokens.size() - 1;
        kinds[count] = (char) config.vocabulary().eof().id();
        flags[count] = (byte) (rootTokens.flags(eof) & TokenFlags.ALL & ~TokenFlags.JOINT_WITH_NEXT);
        locationUnits[count] = root.id().index();
        locationStarts[count] = root.length();
        locationEnds[count] = root.length();
        spellingUnits[count] = root.id().index();
        spellingStarts[count] = root.length();
        spellingEnds[count] = root.length();
        return new TokenOutput(
                config.vocabulary(), config.lexer(), config.lexOptions(), root, config.detail(),
                kinds, flags, assemblyFlags, locationUnits, locationStarts, locationEnds,
                spellingUnits, spellingStarts, spellingEnds,
                this.diagnostics, Arrays.copyOf(this.diagnosticOwners, this.diagnosticSize),
                Objects.requireNonNull(report, "report"), Objects.requireNonNull(macros, "macros"));
    }

    /**
     * Replaces every group-row location with one complete input-unit call site.
     *
     * @param callSite complete input-unit group call site
     */
    private void anchorGroup(@NotNull final Span callSite) {
        for (int index = this.groupStart; index < this.rows.size(); index++) {
            this.pollGroup(index);
            this.rows.location(index, callSite.unit().index(), callSite.start(), callSite.end());
            this.rows.auxiliary(index, this.rows.auxiliary(index) | Rows.ANCHORED);
            this.rows.source(index, -1, -1);
        }
    }

    /**
     * Builds one flattened virtual unit and retargets every group row into it.
     *
     * @param callSite complete input-unit group call site
     * @throws SourceLimitException if the source map rejects the unit
     */
    private void flattenGroup(@NotNull final Span callSite) throws SourceLimitException {
        final ExpansionBuilder builder = this.sources.beginExpansion(
                        callSite,
                        Objects.requireNonNull(this.groupName, "groupName"),
                        Objects.requireNonNull(this.groupKind, "groupKind"))
                .layout(ExpansionLayout.VIRTUAL)
                .detail(ProvenanceDetail.FLATTENED);
        if (this.groupDefinition != null) {
            builder.definition(this.groupDefinition);
        }
        final int count = this.rows.size() - this.groupStart;
        final int[] starts = new int[count];
        final int[] ends = new int[count];
        for (int ordinal = 0; ordinal < count; ordinal++) {
            final int index = this.groupStart + ordinal;
            this.pollGroup(index);
            final SegmentRole role = this.flattenedRole(index, callSite);
            final boolean spelled = this.rows.spellingUnit(index) == this.scratchSpellingUnit;
            final boolean contiguous = ordinal > 0
                    && this.flattenedContiguous(index - 1, index, callSite);
            if (contiguous) {
                final int gap = this.rows.spellingStart(index) - this.rows.spellingEnd(index - 1);
                starts[ordinal] = builder.length() + gap;
                builder.appendCopied(Span.of(
                        this.rows.spellingUnit(index), this.rows.spellingEnd(index - 1),
                        this.rows.spellingEnd(index)), role);
                ends[ordinal] = builder.length();
            } else {
                if (ordinal > 0) {
                    builder.appendSynthesized(" ");
                }
                starts[ordinal] = builder.length();
                final Span spelling = Objects.requireNonNull(this.rows.spellingSpan(index), "spelling");
                if (spelled) {
                    builder.appendSpelled(spelling);
                } else {
                    builder.appendCopied(spelling, role);
                }
                ends[ordinal] = builder.length();
            }
        }
        final SourceUnit unit = builder.finish();
        final int sequence = this.sequenceIds.getAsInt();
        for (int ordinal = 0; ordinal < count; ordinal++) {
            final int index = this.groupStart + ordinal;
            this.pollGroup(index);
            this.rows.location(index, unit.id().index(), starts[ordinal], ends[ordinal]);
            this.rows.source(index, sequence, ordinal);
            this.rows.auxiliary(index, this.rows.auxiliary(index)
                    & ~(Rows.ROLE_DEFINITION | Rows.ROLE_SPELLED | Rows.ANCHORED));
        }
    }

    /**
     * Reports whether two group rows can preserve their spelling gap in one copy.
     *
     * @param left previous row index
     * @param right current row index
     * @param callSite complete group call site
     * @return whether the rows are compatible consecutive copies
     */
    private boolean flattenedContiguous(final int left, final int right, @NotNull final Span callSite) {
        return this.rows.sourceSequence(left) >= 0
                && this.rows.sourceSequence(left) == this.rows.sourceSequence(right)
                && this.rows.sourceIndex(right) == this.rows.sourceIndex(left) + 1
                && this.rows.spellingUnit(left) != this.scratchSpellingUnit
                && this.rows.spellingUnit(right) != this.scratchSpellingUnit
                && this.flattenedRole(left, callSite) == this.flattenedRole(right, callSite)
                && this.rows.spellingUnit(left) == this.rows.spellingUnit(right)
                && this.rows.spellingEnd(left) <= this.rows.spellingStart(right);
    }

    /**
     * Selects the flattened role of one copied row.
     *
     * @param index row index
     * @param callSite complete group call site
     * @return argument or definition role
     */
    @NotNull
    private SegmentRole flattenedRole(final int index, @NotNull final Span callSite) {
        final int spellingUnit = this.rows.spellingUnit(index);
        final int argumentEnd = Math.max(callSite.end(), this.groupArgumentEnd);
        final boolean inputArgument = (this.rows.auxiliary(index) & Rows.ALL_ARGUMENT) != 0
                && this.inputUnits.test(spellingUnit)
                && (spellingUnit != callSite.unit().index()
                || this.rows.spellingStart(index) >= callSite.start()
                && this.rows.spellingEnd(index) <= argumentEnd);
        return inputArgument ? SegmentRole.ARGUMENT : SegmentRole.DEFINITION;
    }

    /**
     * Polls cancellation at a fixed threshold during group processing.
     *
     * @param index current final-row index
     * @throws IllegalArgumentException if {@code index} precedes the open group
     */
    private void pollGroup(final int index) {
        if (index < this.groupStart) {
            throw new IllegalArgumentException("group row precedes the open group: " + index);
        }
        this.groupOperations++;
        if (this.groupOperations >= this.nextGroupPoll) {
            this.cancellation.checkCancelled();
            this.nextGroupPoll = this.groupOperations + 1_024L;
        }
    }

    /**
     * Ensures sparse diagnostic-owner capacity.
     *
     * @param minimum required capacity
     * @throws IllegalStateException if the capacity exceeds the row-store limit
     */
    private void ensureDiagnosticCapacity(final int minimum) {
        if (minimum <= this.diagnosticOwners.length) {
            return;
        }
        final long grown = Math.max(minimum,
                this.diagnosticOwners.length + (long) (this.diagnosticOwners.length >> 1) + 1L);
        if (grown > Rows.MAX_CAPACITY) {
            throw new IllegalStateException("too many token diagnostics");
        }
        this.diagnosticOwners = Arrays.copyOf(this.diagnosticOwners, (int) grown);
    }
}

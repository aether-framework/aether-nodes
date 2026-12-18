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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Derives and interns rustc-style syntax contexts for locations in one source-map lineage.
 *
 * <p>A context is a root-to-leaf sequence of expansion marks. The table derives that sequence from an expanded unit's
 * segment role, resolution override, call site, hygiene mode, and copied origin. Argument segments pass their origin
 * context through unchanged. Definition and synthesized segments receive a mark unless hygiene is disabled, in which
 * case they use the call-site context. A resolved-at override selects a marked segment's base context; a
 * {@code NONE} expansion always uses its call-site context, so its override does not affect context derivation.
 * Context identifiers are dense and local to one table; only equality and {@link #marks(int)} have meaning.
 * Identifiers are not ordered, persistent, or interchangeable between tables.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=hygieneTableContextOf :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("main.c", "swap(tmp, x)"));
 * final SourceUnit body = sources.addSynthetic(SourceText.of("<swap>", "tmp = "), "body of swap", null);
 * final SourceUnit expansion = sources.beginExpansion(root.span(), "swap", ExpansionKind.FUNCTION_MACRO)
 *         .hygiene(HygieneMode.MIXED_SITE)
 *         .appendCopied(body.span(0, 6), SegmentRole.DEFINITION)
 *         .appendCopied(root.span(5, 8), SegmentRole.ARGUMENT)
 *         .finish();
 * final HygieneTable table = HygieneTable.create(sources);
 * final int written = table.contextOf(expansion.id(), 0);
 * final int passed = table.contextOf(expansion.id(), 6);
 * return table.marks(written) + " " + (passed == SyntaxContext.ROOT);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Bounds and diagnostics</h2>
 * A location derivation visits at most 65,536 structural levels and a context carries at most 65,536 marks.
 * Exceeding either bound returns {@link SyntaxContext#ROOT} and records {@code AN0470} once in
 * {@link #diagnostics()}; later refusals are silent. Direct {@link #applyMark(int, SourceId, Transparency)} misuse
 * that would exceed the mark bound instead throws {@link IllegalArgumentException}.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. A private monitor serializes interning, derivation, row access, and diagnostics. Queries
 * of non-expanded and empty expanded units return root without taking the monitor. The relation represented by contexts
 * and every mark list depend only on the source map; numeric ids and the single diagnostic anchor may depend on query
 * order or thread interleaving.
 *
 * <h2>Performance</h2>
 * A non-expanded or memoized query takes constant work apart from logarithmic segment lookup. A first query is linear
 * in the currently underived reachable unit-segment entries plus the total marks transplanted while deriving them.
 * Each entry has at most two dependencies, so a shallow dependency graph can still contain many reachable entries;
 * the 65,536 limits bound each dependency path and each resulting mark chain, not that total. The table walks only the
 * caller-held source map, so it has no cancellation overload. It never reads source text and therefore does not
 * materialize virtual expansion units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HygienePolicy
 * @see Transparency
 */
@ApiStatus.Experimental
public final class HygieneTable {

    /**
     * Maximum structural derivation depth and maximum marks in one context.
     */
    private static final int LIMIT = 65_536;

    /**
     * Sentinel memo depth for a refused derivation.
     */
    private static final int OVER_LIMIT = LIMIT + 1;

    /**
     * Maximum work-stack entries when each level contributes two dependencies.
     */
    private static final int MAX_WORK = LIMIT * 2 + 1;

    /**
     * Sentinel for a dependency whose context and depth are the root constants.
     */
    private static final long CONSTANT_DEPENDENCY = -1L;

    /**
     * Sentinel returned when checked mark application would exceed the bound.
     */
    private static final int REFUSED = -1;

    /**
     * Source lineage from which locations are derived.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Monitor guarding every mutable table structure.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Intern index from a canonical mark triple to its context id.
     */
    @NotNull
    private final LongIntPairMap intern = new LongIntPairMap();

    /**
     * Derivation memo from a unit/segment key to context and structural depth.
     */
    @NotNull
    private final LongIntPairMap memo = new LongIntPairMap();

    /**
     * At-most-one bound diagnostic retained for retrieval.
     */
    @NotNull
    private final List<Diagnostic> recordedDiagnostics = new ArrayList<>(1);

    /**
     * Parent context id per row.
     */
    @NotNull
    private int[] parents = new int[16];

    /**
     * Expansion unit index per row, with root storing {@code -1}.
     */
    @NotNull
    private int[] expansions = new int[16];

    /**
     * Encoded transparency per row, with root storing {@code -1}.
     */
    @NotNull
    private byte[] transparencies = new byte[16];

    /**
     * Cached opaque normalization per row.
     */
    @NotNull
    private int[] opaque = new int[16];

    /**
     * Cached opaque-and-semi-opaque normalization per row.
     */
    @NotNull
    private int[] semiOpaque = new int[16];

    /**
     * Number of marks per row.
     */
    @NotNull
    private int[] markDepths = new int[16];

    /**
     * Reusable derivation keys under the table monitor.
     */
    @NotNull
    private long[] workKeys = new long[64];

    /**
     * Reusable root-relative levels corresponding to {@link #workKeys}.
     */
    @NotNull
    private int[] workLevels = new int[64];

    /**
     * Reusable leaf-to-root context rows for mark transplantation.
     */
    @NotNull
    private int[] markScratch = new int[64];

    /**
     * Number of allocated context rows including root.
     */
    private int contextCount = 1;

    /**
     * Number of active entries in the reusable derivation stack.
     */
    private int workSize;

    /**
     * Creates a table initialized with the root context.
     *
     * @param sources the source-map lineage to interpret
     */
    private HygieneTable(@NotNull final SourceMap sources) {
        this.sources = sources;
        Arrays.fill(this.expansions, -1);
        Arrays.fill(this.transparencies, (byte) -1);
    }

    /**
     * Creates an empty hygiene table for one source-map lineage.
     *
     * @param sources the lineage whose locations the table accepts
     * @return a new table containing only {@link SyntaxContext#ROOT}
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static HygieneTable create(@NotNull final SourceMap sources) {
        return new HygieneTable(Objects.requireNonNull(sources, "sources"));
    }

    /**
     * Returns the source-map lineage interpreted by the table.
     *
     * @return the exact source map passed to {@link #create(SourceMap)}
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Returns the syntax context of a token starting at an offset in a source unit.
     *
     * <p>The complete-unit end offset is accepted for EOF and zero-length tokens. A non-expanded unit and an empty
     * expansion have the root context. Source ids are lineage-local, so an id from another map cannot be distinguished
     * when its integer value also identifies a unit in this table's map.
     *
     * @param unit the source unit containing the token
     * @param offset the token's inclusive UTF-16 offset in {@code [0, unit.length()]}
     * @return the table-local syntax context id
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if {@code unit} is unknown, removed, or an unsealed scratch unit
     * @throws IndexOutOfBoundsException if {@code offset} lies outside the unit
     */
    public int contextOf(@NotNull final SourceId unit,
            @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        Objects.requireNonNull(unit, "unit");
        return this.contextOf(unit, offset, Span.empty(unit, Math.max(offset, 0)));
    }

    /**
     * Returns the syntax context at a source span's start.
     *
     * <p>The span itself anchors a possible {@code AN0470}. Source ids are lineage-local, so a span from another map
     * cannot be distinguished when its id also identifies a unit in this table's map.
     *
     * @param location the token location whose start is queried
     * @return the table-local syntax context id
     * @throws NullPointerException if {@code location} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch unit
     * @throws IndexOutOfBoundsException if its end lies beyond the unit
     */
    public int contextOf(@NotNull final Span location) {
        Objects.requireNonNull(location, "location");
        final SourceUnit unit = this.sources.unit(location.unit());
        if (location.end() > unit.length()) {
            throw new IndexOutOfBoundsException(
                    "span end " + location.end() + " outside unit length " + unit.length());
        }
        return this.contextOf(unit, location.start(), location);
    }

    /**
     * Returns the syntax context of one token input row.
     *
     * <p>{@link TokenBuffer} and {@link ExpandedTokens} expose their lineage, which must be the exact map passed to
     * {@link #create(SourceMap)}. A custom token input exposes only lineage-local integer ids, so cross-lineage use
     * cannot always be detected.
     *
     * @param tokens the token input containing the location
     * @param index the token row index
     * @return the table-local syntax context id
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is not a token row
     * @throws IllegalStateException if a lineage exposed by {@code tokens} differs from {@link #sources()}
     * @throws IllegalArgumentException if the row's unit is unknown, removed, or an unsealed scratch unit
     */
    public int contextOf(@NotNull final TokenInput tokens, final int index) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.checkIndex(index, tokens.size());
        if (tokens instanceof final TokenBuffer buffer && buffer.unit().map() != this.sources) {
            throw new IllegalStateException("token buffer belongs to another source map");
        }
        if (tokens instanceof final ExpandedTokens expanded && expanded.sources() != this.sources) {
            throw new IllegalStateException("expanded tokens belong to another source map");
        }
        final SourceId unit = SourceId.of(tokens.unitId(index));
        return this.contextOf(unit, tokens.start(index), Span.empty(unit, tokens.start(index)));
    }

    /**
     * Applies one rustc-style expansion mark to a context.
     *
     * <p>An opaque mark uses only {@code context} and does not derive the expansion's call-site context. Transparent
     * and semi-opaque marks derive that context, which can transplant the base context's marks. The expansion's
     * recorded hygiene mode is ignored because {@code transparency} explicitly selects the mark.
     *
     * @param context the existing context allocated by this table
     * @param expansion an expanded source unit supplying the mark and call site
     * @param transparency the mark transparency to apply
     * @return the canonical table-local context id
     * @throws NullPointerException if {@code expansion} or {@code transparency} is {@code null}
     * @throws IllegalArgumentException if {@code context} is not allocated by this table, {@code expansion} is not a
     *         live expanded unit, or the result would exceed 65,536 marks
     */
    public int applyMark(final int context,
            @NotNull final SourceId expansion,
            @NotNull final Transparency transparency) {
        Objects.requireNonNull(expansion, "expansion");
        Objects.requireNonNull(transparency, "transparency");
        final SourceUnit unit = this.sources.unit(expansion);
        if (!(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
            throw new IllegalArgumentException("source unit " + expansion + " is not expanded");
        }
        synchronized (this.lock) {
            this.checkContext(context);
        }
        final int callContext = transparency == Transparency.OPAQUE
                ? SyntaxContext.ROOT
                : this.contextOf(expanded.callSite());
        synchronized (this.lock) {
            final int result = this.applyMarkChecked(context, expansion, transparency, callContext);
            if (result == REFUSED) {
                throw new IllegalArgumentException("applying the mark would exceed " + LIMIT + " marks");
            }
            return result;
        }
    }

    /**
     * Drops transparent and semi-opaque marks from a context.
     *
     * @param context the context allocated by this table
     * @return the canonical context containing only opaque marks
     * @throws IllegalArgumentException if {@code context} is not allocated by this table
     */
    @Contract(pure = true)
    public int normalizeToOpaque(final int context) {
        synchronized (this.lock) {
            this.checkContext(context);
            return this.opaque[context];
        }
    }

    /**
     * Drops transparent marks from a context.
     *
     * @param context the context allocated by this table
     * @return the canonical context containing opaque and semi-opaque marks
     * @throws IllegalArgumentException if {@code context} is not allocated by this table
     */
    @Contract(pure = true)
    public int normalizeToSemiOpaque(final int context) {
        synchronized (this.lock) {
            this.checkContext(context);
            return this.semiOpaque[context];
        }
    }

    /**
     * Returns a context with its newest mark removed.
     *
     * @param context the context allocated by this table
     * @return the parent context, with root mapping to itself
     * @throws IllegalArgumentException if {@code context} is not allocated by this table
     */
    @Contract(pure = true)
    public int parent(final int context) {
        synchronized (this.lock) {
            this.checkContext(context);
            return this.parents[context];
        }
    }

    /**
     * Returns a context's marks from oldest to newest.
     *
     * @param context the context allocated by this table
     * @return an unmodifiable root-to-leaf mark list, empty for root
     * @throws IllegalArgumentException if {@code context} is not allocated by this table
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Mark> marks(final int context) {
        synchronized (this.lock) {
            this.checkContext(context);
            if (context == SyntaxContext.ROOT) {
                return List.of();
            }
            final List<Mark> result = new ArrayList<>(this.markDepths[context]);
            int current = context;
            while (current != SyntaxContext.ROOT) {
                result.add(new Mark(
                        SourceId.of(this.expansions[current]),
                        transparency(this.transparencies[current])));
                current = this.parents[current];
            }
            Collections.reverse(result);
            return List.copyOf(result);
        }
    }

    /**
     * Returns the number of canonical contexts currently allocated.
     *
     * <p>The count includes root and can grow when a query, mark application, or normalization row is first needed.
     *
     * @return the positive context-row count
     */
    @Contract(pure = true)
    public @Range(from = 1, to = Integer.MAX_VALUE) int size() {
        synchronized (this.lock) {
            return this.contextCount;
        }
    }

    /**
     * Returns a snapshot of bound refusals recorded by derivation.
     *
     * <p>At most one {@code AN0470} is retained. Direct mark-application overflow is API misuse and is not recorded.
     *
     * @return an unmodifiable diagnostic snapshot in occurrence order
     */
    @NotNull
    public @Unmodifiable List<Diagnostic> diagnostics() {
        synchronized (this.lock) {
            return List.copyOf(this.recordedDiagnostics);
        }
    }

    /**
     * Returns a bounded summary without expanding contexts or source text.
     *
     * @return the current context and derived-segment counts
     */
    @NotNull
    @Override
    public String toString() {
        synchronized (this.lock) {
            return "HygieneTable[contexts=" + this.contextCount + ", derived=" + this.memo.size() + ']';
        }
    }

    /**
     * Normalizes a context for the policy hook without rejecting foreign context integers.
     *
     * @param context any syntax-context integer
     * @param normalization the namespace's normalization rule
     * @return the normalized context, or an unknown context unchanged except under {@link ContextNormalization#IGNORE}
     * @throws NullPointerException if {@code normalization} is {@code null}
     */
    int normalizeLenient(final int context, @NotNull final ContextNormalization normalization) {
        Objects.requireNonNull(normalization, "normalization");
        if (normalization == ContextNormalization.IGNORE) {
            return SyntaxContext.ROOT;
        }
        synchronized (this.lock) {
            if (context < 0 || context >= this.contextCount) {
                return context;
            }
            return switch (normalization) {
                case IGNORE -> SyntaxContext.ROOT;
                case OPAQUE -> this.opaque[context];
                case SEMI_OPAQUE -> this.semiOpaque[context];
                case EXACT -> context;
            };
        }
    }

    /**
     * Derives a location after its source unit has already been validated.
     *
     * @param unitId the validated unit id
     * @param offset the queried start offset
     * @param anchor the diagnostic anchor for a refusal
     * @return the derived context id
     * @throws IndexOutOfBoundsException if {@code offset} lies outside the unit
     */
    private int contextOf(@NotNull final SourceId unitId,
            final int offset,
            @NotNull final Span anchor) {
        final SourceUnit unit = this.sources.unit(unitId);
        return this.contextOf(unit, offset, anchor);
    }

    /**
     * Derives a location from a validated live unit without reading its text.
     *
     * @param unit the live unit
     * @param offset the queried start offset
     * @param anchor the diagnostic anchor for a refusal
     * @return the derived context id
     * @throws IndexOutOfBoundsException if {@code offset} lies outside the unit
     */
    private int contextOf(@NotNull final SourceUnit unit,
            final int offset,
            @NotNull final Span anchor) {
        if (offset < 0 || offset > unit.length()) {
            throw new IndexOutOfBoundsException(
                    "offset " + offset + " outside [0, " + unit.length() + "]");
        }
        if (!(unit.origin() instanceof SourceOrigin.Expanded)) {
            return SyntaxContext.ROOT;
        }
        final SegmentMap segments = Objects.requireNonNull(unit.segments(), "expanded segments");
        if (segments.size() == 0) {
            return SyntaxContext.ROOT;
        }
        final long key = memoKey(unit.index(), segments.indexAt(offset));
        synchronized (this.lock) {
            final int slot = this.memo.find(key);
            if (slot >= 0) {
                return this.memo.first(slot);
            }
            return this.derive(key, anchor);
        }
    }

    /**
     * Iteratively derives one absent memo key under the table monitor.
     *
     * <p>Pending-path levels enforce the structural depth bound independently of memo warmth. Every dependency points
     * to a smaller source-unit id, so the explicit stack terminates without recursion.
     *
     * @param rootKey the absent unit/segment key requested by the caller
     * @param anchor the location reported if the derivation is refused
     * @return the root key's derived context, or root after refusal
     * @throws IllegalStateException if an internal dependency or root memo entry is missing
     */
    private int derive(final long rootKey, @NotNull final Span anchor) {
        this.workSize = 0;
        this.pushWork(rootKey, 1);
        while (this.workSize > 0) {
            final int top = this.workSize - 1;
            final long key = this.workKeys[top];
            final int level = this.workLevels[top];
            if (this.memo.find(key) >= 0) {
                this.workSize--;
                continue;
            }

            final int unitIndex = (int) (key >>> 32);
            final int segmentIndex = (int) key;
            final SourceUnit unit = this.sources.findUnit(SourceId.of(unitIndex));
            if (unit == null || !(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
                this.memo.put(key, SyntaxContext.ROOT, 0);
                this.workSize--;
                continue;
            }
            final SegmentMap segments = expanded.segments();
            if (segments.size() == 0) {
                this.memo.put(key, SyntaxContext.ROOT, 0);
                this.workSize--;
                continue;
            }

            final Span resolvedAt = segments.resolvedAt(segmentIndex);
            final SegmentRole role = segments.role(segmentIndex);
            final boolean pass = resolvedAt == null && role == SegmentRole.ARGUMENT;
            final long baseKey;
            if (resolvedAt != null) {
                baseKey = this.locationDependency(resolvedAt);
            } else if (role == SegmentRole.SYNTHESIZED) {
                baseKey = CONSTANT_DEPENDENCY;
            } else {
                baseKey = this.locationDependency(segments.origin(segmentIndex));
            }
            final Transparency transparency = Transparency.of(expanded.hygiene());
            final boolean callOnly = !pass && transparency == null;
            final boolean baseOnly = pass || transparency == Transparency.OPAQUE;
            final long callKey = baseOnly ? CONSTANT_DEPENDENCY : this.locationDependency(expanded.callSite());

            boolean pushed = false;
            if (!callOnly && baseKey != CONSTANT_DEPENDENCY && this.memo.find(baseKey) < 0) {
                if (level >= LIMIT) {
                    return this.refusePending(rootKey, anchor);
                }
                this.pushWork(baseKey, level + 1);
                pushed = true;
            }
            if (!baseOnly && callKey != CONSTANT_DEPENDENCY && this.memo.find(callKey) < 0
                    && (callKey != baseKey || !pushed)) {
                if (level >= LIMIT) {
                    return this.refusePending(rootKey, anchor);
                }
                this.pushWork(callKey, level + 1);
                pushed = true;
            }
            if (pushed) {
                continue;
            }

            final int baseContext = callOnly ? SyntaxContext.ROOT : this.dependencyContext(baseKey);
            final int baseDepth = callOnly ? 0 : this.dependencyDepth(baseKey);
            final int callContext = baseOnly ? SyntaxContext.ROOT : this.dependencyContext(callKey);
            final int callDepth = baseOnly ? 0 : this.dependencyDepth(callKey);
            final int depth = 1 + Math.max(baseDepth, callDepth);
            if (baseDepth > LIMIT || callDepth > LIMIT || depth > LIMIT) {
                this.memo.put(key, SyntaxContext.ROOT, OVER_LIMIT);
                this.recordRefusal(anchor, false);
                this.workSize--;
                continue;
            }

            final int context;
            if (pass) {
                context = baseContext;
            } else if (transparency == null) {
                context = callContext;
            } else {
                context = this.applyMarkChecked(baseContext, unit.id(), transparency, callContext);
            }
            if (context == REFUSED) {
                this.memo.put(key, SyntaxContext.ROOT, OVER_LIMIT);
                this.recordRefusal(anchor, true);
            } else {
                this.memo.put(key, context, depth);
            }
            this.workSize--;
        }
        final int rootSlot = this.memo.find(rootKey);
        if (rootSlot < 0) {
            throw new IllegalStateException("hygiene derivation produced no root entry");
        }
        return this.memo.first(rootSlot);
    }

    /**
     * Refuses a cold pending path that proves the requested structural depth exceeds the limit.
     *
     * @param rootKey the originally requested key
     * @param anchor the diagnostic anchor
     * @return {@link SyntaxContext#ROOT}
     */
    private int refusePending(final long rootKey, @NotNull final Span anchor) {
        this.memo.put(rootKey, SyntaxContext.ROOT, OVER_LIMIT);
        this.recordRefusal(anchor, false);
        this.workSize = 0;
        return SyntaxContext.ROOT;
    }

    /**
     * Resolves a source location to a memo key or the root/depth-zero constant.
     *
     * @param location the location, or {@code null} for an unanchored segment
     * @return a non-negative memo key, or {@link #CONSTANT_DEPENDENCY}
     */
    private long locationDependency(@Nullable final Span location) {
        if (location == null) {
            return CONSTANT_DEPENDENCY;
        }
        final SourceUnit unit = this.sources.findUnit(location.unit());
        if (unit == null || !(unit.origin() instanceof SourceOrigin.Expanded)) {
            return CONSTANT_DEPENDENCY;
        }
        final SegmentMap segments = Objects.requireNonNull(unit.segments(), "expanded segments");
        if (segments.size() == 0) {
            return CONSTANT_DEPENDENCY;
        }
        return memoKey(unit.index(), segments.indexAt(location.start()));
    }

    /**
     * Returns a resolved dependency's context.
     *
     * @param key a memo key or the constant sentinel
     * @return root for the sentinel, otherwise the memoized context
     * @throws IllegalStateException if a non-constant dependency is not memoized
     */
    private int dependencyContext(final long key) {
        if (key == CONSTANT_DEPENDENCY) {
            return SyntaxContext.ROOT;
        }
        final int slot = this.memo.find(key);
        if (slot < 0) {
            throw new IllegalStateException("unresolved hygiene dependency " + key);
        }
        return this.memo.first(slot);
    }

    /**
     * Returns a resolved dependency's structural depth.
     *
     * @param key a memo key or the constant sentinel
     * @return zero for the sentinel, otherwise the memoized depth
     * @throws IllegalStateException if a non-constant dependency is not memoized
     */
    private int dependencyDepth(final long key) {
        if (key == CONSTANT_DEPENDENCY) {
            return 0;
        }
        final int slot = this.memo.find(key);
        if (slot < 0) {
            throw new IllegalStateException("unresolved hygiene dependency " + key);
        }
        return this.memo.second(slot);
    }

    /**
     * Applies a mark under the table monitor while guarding the resulting mark count.
     *
     * @param context the validated base context
     * @param expansion the expansion unit supplying the mark
     * @param transparency the mark transparency
     * @param callContext the validated call-site context for non-opaque marks, ignored for opaque marks
     * @return the canonical context, or {@link #REFUSED}
     */
    private int applyMarkChecked(final int context,
            @NotNull final SourceId expansion,
            @NotNull final Transparency transparency,
            final int callContext) {
        if (transparency == Transparency.OPAQUE) {
            return this.markDepths[context] >= LIMIT ? REFUSED : this.alloc(context, expansion, transparency);
        }
        int call = transparency == Transparency.SEMI_OPAQUE
                ? this.opaque[callContext]
                : this.semiOpaque[callContext];
        if (call == SyntaxContext.ROOT) {
            return this.markDepths[context] >= LIMIT ? REFUSED : this.alloc(context, expansion, transparency);
        }
        if ((long) this.markDepths[call] + this.markDepths[context] + 1L > LIMIT) {
            return REFUSED;
        }
        this.ensureMarkScratch(this.markDepths[context]);
        int markCount = 0;
        int current = context;
        while (current != SyntaxContext.ROOT) {
            this.markScratch[markCount++] = current;
            current = this.parents[current];
        }
        for (int index = markCount - 1; index >= 0; index--) {
            final int row = this.markScratch[index];
            call = this.alloc(
                    call,
                    SourceId.of(this.expansions[row]),
                    transparency(this.transparencies[row]));
        }
        return this.alloc(call, expansion, transparency);
    }

    /**
     * Interns one mark triple and computes its two cached normalizations.
     *
     * <p>The key is inserted before normalization so a normalized parent that is already canonical can find the
     * reserved row. Recursive calls therefore nest at most three levels and never traverse input-shaped data. A nested
     * hit returns the reserved id without reading its unfinished row.
     *
     * @param parent the canonical parent context
     * @param expansion the expansion unit supplying the mark
     * @param transparency the mark transparency
     * @return the canonical context id
     */
    private int alloc(final int parent,
            @NotNull final SourceId expansion,
            @NotNull final Transparency transparency) {
        final long key = internKey(parent, expansion.index(), transparency);
        final int existing = this.intern.find(key);
        if (existing >= 0) {
            return this.intern.first(existing);
        }
        this.ensureRows(this.contextCount + 1);
        final int id = this.contextCount++;
        this.intern.put(key, id, 0);

        final int opaqueContext;
        final int semiOpaqueContext;
        switch (transparency) {
            case TRANSPARENT -> {
                opaqueContext = this.opaque[parent];
                semiOpaqueContext = this.semiOpaque[parent];
            }
            case SEMI_OPAQUE -> {
                opaqueContext = this.opaque[parent];
                semiOpaqueContext = this.alloc(this.semiOpaque[parent], expansion, transparency);
            }
            case OPAQUE -> {
                opaqueContext = this.alloc(this.opaque[parent], expansion, transparency);
                semiOpaqueContext = this.alloc(this.semiOpaque[parent], expansion, transparency);
            }
            default -> throw new AssertionError(transparency);
        }

        this.parents[id] = parent;
        this.expansions[id] = expansion.index();
        this.transparencies[id] = transparencyCode(transparency);
        this.opaque[id] = opaqueContext;
        this.semiOpaque[id] = semiOpaqueContext;
        this.markDepths[id] = this.markDepths[parent] + 1;
        return id;
    }

    /**
     * Records the first bound diagnostic under the table monitor.
     *
     * @param anchor the query location that encountered the refusal
     * @param markLimit whether the refused result exceeded the mark-count bound
     */
    private void recordRefusal(@NotNull final Span anchor, final boolean markLimit) {
        if (!this.recordedDiagnostics.isEmpty()) {
            return;
        }
        final Diagnostic.Builder builder = Diagnostic.builder(
                        PreprocessCodes.HYGIENE_DERIVATION_EXCEEDED,
                        PreprocessCodes.HYGIENE_DERIVATION_EXCEEDED.template()
                                .bind(Arg.number("limit", LIMIT)))
                .primary(anchor, null);
        final Diagnostic.Builder withMarkNote = markLimit
                ? builder.note("a syntax context would carry more than 65536 marks")
                : builder;
        final Diagnostic.Builder complete = withMarkNote.note(
                "further derivations that exceed the limit are not reported");
        this.recordedDiagnostics.add(complete.build());
    }

    /**
     * Rejects a context that the table has not allocated.
     *
     * @param context the context to validate
     * @throws IllegalArgumentException if the context lies outside {@code [0, size())}
     */
    private void checkContext(final int context) {
        if (context < 0 || context >= this.contextCount) {
            throw new IllegalArgumentException(
                    "syntax context " + context + " outside [0, " + this.contextCount + ")");
        }
    }

    /**
     * Pushes one derivation frame, growing reusable storage when needed.
     *
     * @param key the memo key
     * @param level the root-relative pending-path level
     */
    private void pushWork(final long key, final int level) {
        this.ensureWork(this.workSize + 1);
        this.workKeys[this.workSize] = key;
        this.workLevels[this.workSize] = level;
        this.workSize++;
    }

    /**
     * Grows context-row arrays together.
     *
     * @param required the required row count
     * @throws IllegalStateException if array indexing cannot represent a larger table
     */
    private void ensureRows(final int required) {
        if (required <= this.parents.length) {
            return;
        }
        if (this.parents.length >= 1 << 30) {
            throw new IllegalStateException("hygiene table capacity exhausted");
        }
        final int oldLength = this.parents.length;
        final int capacity = Math.max(required, oldLength << 1);
        this.parents = Arrays.copyOf(this.parents, capacity);
        this.expansions = Arrays.copyOf(this.expansions, capacity);
        Arrays.fill(this.expansions, oldLength, capacity, -1);
        this.transparencies = Arrays.copyOf(this.transparencies, capacity);
        Arrays.fill(this.transparencies, oldLength, capacity, (byte) -1);
        this.opaque = Arrays.copyOf(this.opaque, capacity);
        this.semiOpaque = Arrays.copyOf(this.semiOpaque, capacity);
        this.markDepths = Arrays.copyOf(this.markDepths, capacity);
    }

    /**
     * Grows the bounded derivation-stack arrays together.
     *
     * @param required the required frame count
     * @throws IllegalStateException if an internal walk requests more than the fixed work bound
     */
    private void ensureWork(final int required) {
        if (required <= this.workKeys.length) {
            return;
        }
        if (required > MAX_WORK) {
            throw new IllegalStateException("hygiene derivation work bound exceeded");
        }
        final int capacity = Math.min(MAX_WORK, Math.max(required, this.workKeys.length << 1));
        this.workKeys = Arrays.copyOf(this.workKeys, capacity);
        this.workLevels = Arrays.copyOf(this.workLevels, capacity);
    }

    /**
     * Grows the reusable mark-transplantation array.
     *
     * @param required the required mark count
     */
    private void ensureMarkScratch(final int required) {
        if (required <= this.markScratch.length) {
            return;
        }
        this.markScratch = Arrays.copyOf(
                this.markScratch,
                Math.min(LIMIT, Math.max(required, this.markScratch.length << 1)));
    }

    /**
     * Encodes a canonical mark triple without a key sentinel.
     *
     * @param parent the parent context id
     * @param expansion the expansion unit index
     * @param transparency the mark transparency
     * @return the unique possibly-negative packed key
     */
    private static long internKey(final int parent,
            final int expansion,
            @NotNull final Transparency transparency) {
        return ((long) parent << 33) | ((long) expansion << 2) | transparencyCode(transparency);
    }

    /**
     * Encodes a unit and segment index as a non-negative memo key.
     *
     * @param unit the non-negative unit index
     * @param segment the non-negative segment index
     * @return the packed memo key
     */
    private static long memoKey(final int unit, final int segment) {
        return ((long) unit << 32) | (segment & 0xffff_ffffL);
    }

    /**
     * Encodes transparency independently of enum identity and ordinal use.
     *
     * @param transparency the mark transparency
     * @return zero for transparent, one for semi-opaque, or two for opaque
     */
    private static byte transparencyCode(@NotNull final Transparency transparency) {
        return switch (transparency) {
            case TRANSPARENT -> 0;
            case SEMI_OPAQUE -> 1;
            case OPAQUE -> 2;
        };
    }

    /**
     * Decodes a stored transparency value.
     *
     * @param code the row encoding
     * @return the corresponding enum constant
     * @throws IllegalStateException if a row contains an invalid encoding
     */
    @NotNull
    private static Transparency transparency(final byte code) {
        return switch (code) {
            case 0 -> Transparency.TRANSPARENT;
            case 1 -> Transparency.SEMI_OPAQUE;
            case 2 -> Transparency.OPAQUE;
            default -> throw new IllegalStateException("invalid transparency code " + code);
        };
    }

    /**
     * Describes one expansion mark in root-to-leaf context order.
     *
     * <p>The deterministic hash uses the frozen transparency encoding rather than the enum identity hash.
     *
     * <h2>Thread safety</h2>
     * Marks are immutable and thread-safe.
     *
     * @param expansion the expansion unit that introduced the mark
     * @param transparency how the mark participates in normalization
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record Mark(@NotNull SourceId expansion, @NotNull Transparency transparency) {

        /**
         * Validates the non-null mark components.
         *
         * @throws NullPointerException if either component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Mark {
            Objects.requireNonNull(expansion, "expansion");
            Objects.requireNonNull(transparency, "transparency");
        }

        /**
         * Compares both stable mark components.
         *
         * @param object the value to compare
         * @return {@code true} when expansion and transparency are equal
         */
        @Override
        public boolean equals(@Nullable final Object object) {
            return this == object
                    || (object instanceof final Mark other
                    && this.expansion.equals(other.expansion)
                    && this.transparency == other.transparency);
        }

        /**
         * Returns a deterministic hash from the expansion index and frozen transparency encoding.
         *
         * @return {@code 31 * expansion.index() + transparencyCode}
         */
        @Override
        public int hashCode() {
            return 31 * this.expansion.index() + transparencyCode(this.transparency);
        }
    }
}

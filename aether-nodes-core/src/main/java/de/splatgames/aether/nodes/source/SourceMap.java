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
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Owns one stable lineage of source units, ids and provenance references.
 *
 * <p>A batch compilation normally creates one map. An incremental IDE host keeps one map for its lifetime and sweeps it
 * only at revision boundaries. Spans from distinct maps must never be mixed: ids are lineage-local, and such mixing is
 * intentionally not detectable from a {@link Span} alone.
 *
 * <h2>Units, keys and versions</h2>
 * Root units are keyed by resource identity, or by a virtual identity derived from their text name when no resource is
 * supplied. Included units are keyed by parent id, directive start and resource; the directive end is deliberately not
 * a key component, so an interned unit retains the first directive span. Synthetic units are keyed by cause and
 * description, while their complete {@link SourceText} values determine content equality. Expanded units are keyed by
 * their sites and expansion metadata. Text-layout expansions compare source text; virtual-layout expansions compare
 * only segment data and retain the first matching unit's text and text name. The same key and equal content returns the
 * existing unit. Changed content allocates a new id and leaves the former version live but superseded until a sweep.
 * Reverting to an equal older live version returns that unit and makes it current again.
 *
 * <p>Ids increase from zero and are never reused, including after a sweep. Opening a scratch buffer reserves and
 * consumes an id immediately; abandoning it leaves a permanent hole. Other failed additions consume no id.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=lineage :
 * final SourceMap sources = SourceMap.create();
 * final ResourceId app = ResourceId.parse("file:///project/app.cfg");
 * final SourceUnit first = sources.addRoot(
 *         SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
 * final SourceUnit again = sources.addRoot(
 *         SourceText.of("app.cfg", "@include \"net.cfg\"\n"), app);
 * final SourceUnit net = sources.addIncluded(
 *         first.span(0, 18),
 *         SourceText.of("net.cfg", "port = 80\n"),
 *         Objects.requireNonNull(app.resolve("net.cfg")));
 * final List<IncludeFrame> frames = sources.includeStack(net.id());
 * // "#0 #0 #1 included net.cfg (10 chars) 1"
 * return first.id() + " " + again.id() + " " + net + " " + frames.size();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Limits</h2>
 * Every addition checks {@link SourceLimits} in {@link SourceLimit} declaration order. A violation throws a stackless
 * {@link SourceLimitException} before any state is published, leaving the map unchanged.
 *
 * <h2>Sweeping</h2>
 * {@link #sweep(Predicate)} removes superseded units, rejected current roots and all units derived from removals. It is
 * experimental and must run only when the caller's revision protocol guarantees that no reader retains spans of units
 * eligible for removal. Readers of retained units are unaffected.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sweep :
 * final SourceMap sources = SourceMap.create();
 * final ResourceId a = ResourceId.parse("file:///p/a.cfg");
 * final ResourceId b = ResourceId.parse("file:///p/b.cfg");
 * sources.addRoot(SourceText.of("a.cfg", "one"), a);
 * sources.addRoot(SourceText.of("b.cfg", "two"), b);
 * sources.addRoot(SourceText.of("a.cfg", "changed"), a);
 * return sources.sweep((final SourceUnit root) -> !root.name().equals("b.cfg"));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety and determinism</h2>
 * Additions and sweeps serialize on one internal lock. Reads are lock-free over chunked storage published through a
 * volatile table; {@link #units()} returns an immutable snapshot whose id range excludes later additions. Lazy virtual
 * text and reverse-index construction use separate monitors without acquiring the writer lock. Identical serial
 * creation sequences produce identical ids. Parallel creators receive a consistent creation order, but the order
 * depends on lock acquisition and can therefore vary between runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceUnit
 * @see SourceOrigin
 */
public final class SourceMap {

    /**
     * Number of low id bits selecting a slot within a chunk.
     */
    private static final int CHUNK_SHIFT = 10;

    /**
     * Number of source-unit slots per allocated chunk.
     */
    private static final int CHUNK_SIZE = 1 << CHUNK_SHIFT;

    /**
     * Mask selecting an id's slot within a chunk.
     */
    private static final int CHUNK_MASK = CHUNK_SIZE - 1;

    /**
     * Number of machine words used for one chunk's superseded flags.
     */
    private static final int SUPERSEDED_WORDS = CHUNK_SIZE / Long.SIZE;

    /**
     * Maximum directory length required for every allocatable non-negative id below {@link Integer#MAX_VALUE}.
     */
    private static final int MAX_CHUNKS = 2_097_152;

    /**
     * Maximum number of ancestry steps performed by one location query.
     */
    private static final int MAX_LOCATION_STEPS = 65_536;

    /**
     * Maximum number of spans returned across all map-down levels.
     */
    private static final int MAX_MAP_DOWN_RESULTS = 65_536;

    /**
     * Shared marker replacing a fully allocated chunk after all its units are removed.
     */
    @NotNull
    private static final SourceUnit[] REMOVED_CHUNK = new SourceUnit[0];

    /**
     * Finite bounds checked by every new allocation.
     */
    @NotNull
    private final SourceLimits limits;

    /**
     * Serializes additions, interning metadata and sweeping.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Maps each interning key to its live versions in version order, current last.
     */
    @NotNull
    private final HashMap<Object, int[]> versions = new HashMap<>();

    /**
     * Retains the exact allocation key for sweep removal, including non-derivable scratch keys.
     */
    @NotNull
    private final HashMap<Integer, Object> keys = new HashMap<>();

    /**
     * Serializes lazy virtual-text construction without ever nesting the writer lock.
     */
    @NotNull
    private final Object materializationLock = new Object();

    /**
     * Reserved source ids whose scratch units have not been registered yet.
     */
    @NotNull
    private final ConcurrentHashMap<Integer, ScratchBuffer> pendingScratch = new ConcurrentHashMap<>();

    /**
     * Presentation-only line remap tables published as immutable lists.
     */
    @NotNull
    private final ConcurrentHashMap<Integer, List<LineRemap>> lineRemapTables = new ConcurrentHashMap<>();

    /**
     * Serializes lazy map-down index construction and extension.
     */
    @NotNull
    private final Object mapDownLock = new Object();

    /**
     * Per-origin immutable reverse indexes, never iterated into results.
     */
    @NotNull
    private final ConcurrentHashMap<Integer, MapDownIndex> mapDownIndexes = new ConcurrentHashMap<>();

    /**
     * Publishes the current directory and counts to lock-free readers.
     *
     * <p>A writer stores or clears a slot before assigning a new table. A reader first reads this volatile reference
     * and then a slot, creating the required happens-before relationship for newly published immutable units.
     */
    @NotNull
    private volatile Table table;

    /**
     * Stores superseded flags in sixteen words per created chunk; writer lock required.
     */
    @NotNull
    private long[][] supersededBits;

    /**
     * Counts live units in each created chunk; writer lock required.
     */
    @NotNull
    private int[] liveInChunk;

    /**
     * Sum of UTF-16 lengths of all live units; writer lock required.
     */
    private long totalLength;

    /**
     * Prevents reentrant mutation from a sweep predicate; writer lock required.
     */
    private boolean sweeping;

    /**
     * Creates an empty source map with validated limits.
     *
     * @param limits the finite limits retained for the lineage lifetime
     */
    private SourceMap(@NotNull final SourceLimits limits) {
        this.limits = limits;
        final SourceUnit[][] chunks = new SourceUnit[1][];
        this.table = new Table(chunks, 0, 0);
        this.supersededBits = new long[1][];
        this.liveInChunk = new int[1];
    }

    /**
     * Creates an empty lineage with the framework's default source limits.
     *
     * @return a new source map
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static SourceMap create() {
        return new SourceMap(SourceLimits.defaults());
    }

    /**
     * Creates an empty lineage with explicit finite limits.
     *
     * @param limits the limits retained for the lineage lifetime
     * @return a new source map
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static SourceMap create(@NotNull final SourceLimits limits) {
        Objects.requireNonNull(limits, "limits");
        return new SourceMap(limits);
    }

    /**
     * Returns the finite limits applied to all additions.
     *
     * @return the immutable limits supplied at construction
     */
    @NotNull
    @Contract(pure = true)
    public SourceLimits limits() {
        return this.limits;
    }

    /**
     * Adds or interns an unresourced root source.
     *
     * <p>The interning key is {@code ResourceId.virtual(text.name())}, while the resulting unit's resource remains
     * {@code null}.
     *
     * @param text the complete immutable root text
     * @return the existing equal current or older version, or a newly allocated root unit
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if allocating a new unit would exceed a configured limit
     */
    @NotNull
    public SourceUnit addRoot(@NotNull final SourceText text) {
        return this.addRoot(text, null);
    }

    /**
     * Adds or interns a root source with an optional stable resource identity.
     *
     * <p>Resource presence is part of content equality. Supplying {@code null} and explicitly supplying the matching
     * virtual identity therefore create distinct versions under the same key, and each returned unit reports the exact
     * resource argument.
     *
     * @param text the complete immutable root text
     * @param resource the stable resource identity, or {@code null} for an unresourced root
     * @return the existing equal current or older version, or a newly allocated root unit
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if allocating a new unit would exceed a configured limit
     */
    @NotNull
    public SourceUnit addRoot(@NotNull final SourceText text, @Nullable final ResourceId resource) {
        Objects.requireNonNull(text, "text");
        final ResourceId keyResource = resource == null ? ResourceId.virtual(text.name()) : resource;
        final RootKey key = new RootKey(keyResource);
        synchronized (this.lock) {
            this.requireNotSweeping();
            final Predicate<SourceUnit> content = unit -> Objects.equals(unit.resource(), resource)
                    && unit.text().equals(text);
            return this.addPrepared(key, text, text.length(), text.name(), resource, new SourceOrigin.Root(),
                    null, null, 0, 0, null, content);
        }
    }

    /**
     * Adds or interns one occurrence of an included resource.
     *
     * <p>The directive must identify a live unit and remain within its text. Equal includes share a unit only when
     * their parent id, directive start, resource and text are equal. The directive end is not part of the key; an
     * interned unit therefore retains the first matching directive span in its origin and include stack.
     *
     * @param directive the include directive in the parent unit
     * @param text the complete immutable included text
     * @param resource the included resource identity
     * @return the existing equal version or a newly allocated included unit
     * @throws NullPointerException if any parameter is {@code null}
     * @throws IllegalArgumentException if {@code directive} refers to an unknown, removed or out-of-bounds unit range
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if allocating a new unit would exceed a configured limit
     */
    @NotNull
    public SourceUnit addIncluded(@NotNull final Span directive, @NotNull final SourceText text,
                                  @NotNull final ResourceId resource) {
        Objects.requireNonNull(directive, "directive");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(resource, "resource");
        synchronized (this.lock) {
            this.requireNotSweeping();
            final SourceUnit parent = this.validateSpan(directive);
            final SourceId pendingParent = parent == null ? directive.unit() : null;
            final IncludedKey key = new IncludedKey(directive.unit().index(), directive.start(), resource);
            final Predicate<SourceUnit> content = unit -> unit.text().equals(text);
            return this.addPrepared(key, text, text.length(), text.name(), resource,
                    new SourceOrigin.Included(directive), parent, pendingParent,
                    this.referenceIncludeDepth(directive) + 1, 0, directive, content);
        }
    }

    /**
     * Adds or interns tool-produced synthetic text.
     *
     * <p>An optional cause establishes the parent and carries the parent's include depth. Cause and description form
     * the interning key, while the complete {@code text} value, including its name, determines content equality.
     * Synthetic units are never editable and reset expansion depth to zero.
     *
     * @param text the complete immutable synthetic text
     * @param description the user-facing reason for creating the text
     * @param cause the optional source span that caused the text
     * @return the existing equal version or a newly allocated synthetic unit
     * @throws NullPointerException if {@code text} or {@code description} is {@code null}
     * @throws IllegalArgumentException if {@code cause} refers to an unknown, removed or out-of-bounds unit range
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if allocating a new unit would exceed a configured limit
     */
    @NotNull
    public SourceUnit addSynthetic(@NotNull final SourceText text, @NotNull final String description,
                                   @Nullable final Span cause) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(description, "description");
        synchronized (this.lock) {
            this.requireNotSweeping();
            final SourceUnit parent = cause == null ? null : this.validateSpan(cause);
            final SourceId pendingParent = cause != null && parent == null ? cause.unit() : null;
            final SyntheticKey key = new SyntheticKey(cause, description);
            final Predicate<SourceUnit> content = unit -> unit.text().equals(text);
            final int includeDepth = cause == null ? 0 : this.referenceIncludeDepth(cause);
            final SourceOrigin.Synthetic origin = new SourceOrigin.Synthetic(description, cause);
            return this.addPrepared(key, text, text.length(), text.name(), null, origin,
                    parent, pendingParent, includeDepth, 0, cause, content);
        }
    }

    /**
     * Adds or interns a fully assembled expanded unit.
     *
     * <p>The package construction layer supplies the origin and segment table. Every referenced span must be live and
     * in bounds. Text layout forbids a synthesized-text pool; virtual layout requires one. Text layout compares source
     * text during interning. Virtual layout compares only segment data because its text is derived from that data. A
     * matching virtual unit retains its originally registered text and text name; later {@code text} arguments are used
     * only to validate the segment length.
     *
     * @param origin the complete expanded origin
     * @param text the currently materialized output text
     * @return the existing equal version or a newly allocated expanded unit
     * @throws NullPointerException if {@code origin} or {@code text} is {@code null}
     * @throws IllegalArgumentException if a span is invalid, lengths differ or layout and pool disagree
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if allocating a new unit would exceed a configured limit
     */
    @NotNull
    SourceUnit addExpanded(@NotNull final SourceOrigin.Expanded origin, @NotNull final SourceText text) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(text, "text");
        synchronized (this.lock) {
            this.requireNotSweeping();
            final SourceUnit parent = this.validateSpan(origin.callSite());
            final SourceId pendingParent = parent == null ? origin.callSite().unit() : null;
            if (origin.definitionSite() != null) {
                this.validateSpan(origin.definitionSite());
            }
            final SegmentMap segments = origin.segments();
            for (int index = 0; index < segments.size(); index++) {
                final Span resolvedAt = segments.resolvedAt(index);
                if (resolvedAt != null) {
                    this.validateSpan(resolvedAt);
                }
            }
            for (int index = 0; index < segments.size(); index++) {
                final Span segmentOrigin = segments.origin(index);
                if (segmentOrigin != null) {
                    this.validateSpan(segmentOrigin);
                }
            }
            if (text.length() != segments.length()) {
                throw new IllegalArgumentException(
                        "text length " + text.length() + " differs from segment length " + segments.length());
            }
            if (origin.layout() == ExpansionLayout.TEXT && segments.hasPool()) {
                throw new IllegalArgumentException("TEXT expansion must not have a synthesized text pool");
            }
            if (origin.layout() == ExpansionLayout.VIRTUAL && !segments.hasPool()) {
                throw new IllegalArgumentException("VIRTUAL expansion requires a synthesized text pool");
            }

            final ExpandedKey key = new ExpandedKey(origin.callSite(), origin.name(), origin.kind(),
                    origin.definitionSite(), origin.hygiene(), origin.layout(), origin.detail());
            final Predicate<SourceUnit> content = unit -> {
                final SegmentMap existing = Objects.requireNonNull(unit.segments(), "segments");
                return existing.equals(segments)
                        && (origin.layout() == ExpansionLayout.VIRTUAL || unit.text().equals(text));
            };
            return this.addPrepared(key, text, text.length(), text.name(), null, origin,
                    parent, pendingParent, this.referenceIncludeDepth(origin.callSite()),
                    this.referenceExpansionDepth(origin.callSite()) + 1, origin.callSite(), content);
        }
    }

    /**
     * Starts recording one expansion after validating its live call site and depth.
     *
     * <p>The returned builder defaults to text layout, no hygiene, full provenance detail, no definition site and the
     * unit name {@code <name expansion>}.
     *
     * @param callSite the invocation or transformed host span
     * @param name the expansion display name
     * @param kind the operation that produces the output
     * @return a fresh single-use expansion builder
     * @throws NullPointerException if any parameter is {@code null}
     * @throws IllegalArgumentException if the call site identifies an unknown, removed, unsealed or out-of-bounds unit
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if one more expansion would exceed the expansion-depth limit
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public ExpansionBuilder beginExpansion(@NotNull final Span callSite, @NotNull final String name,
                                           @NotNull final ExpansionKind kind) {
        Objects.requireNonNull(callSite, "callSite");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(kind, "kind");
        synchronized (this.lock) {
            this.requireNotSweeping();
            final SourceUnit parent = this.requireLiveSpan(callSite);
            final int proposedDepth = parent.expansionDepth() + 1;
            if (proposedDepth > this.limits.maxExpansionDepth()) {
                throw new SourceLimitException(
                        SourceLimit.EXPANSION_DEPTH, this.limits.maxExpansionDepth(), proposedDepth, callSite);
            }
        }
        return new ExpansionBuilder(this, callSite, name, kind);
    }

    /**
     * Reserves an id for session-local spelling text and opens its mutable buffer.
     *
     * <p>The id immediately contributes to {@link #size()} and the allocated-id limit, but no live unit appears in
     * {@link #units()} or {@link #findUnit(SourceId)} until the buffer is sealed. Abandoning the buffer leaves a
     * permanent hole because ids are never reused.
     *
     * @param description the user-facing reason and eventual source-text name
     * @param cause the optional live source span that caused the spellings
     * @return a new thread-confined buffer with a reserved id
     * @throws NullPointerException if {@code description} is {@code null}
     * @throws IllegalArgumentException if {@code cause} is unknown, removed, unsealed or out of bounds
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if reserving the id exceeds the allocated-id limit
     */
    @NotNull
    @Contract("_, _ -> new")
    public ScratchBuffer openScratch(@NotNull final String description, @Nullable final Span cause) {
        Objects.requireNonNull(description, "description");
        synchronized (this.lock) {
            this.requireNotSweeping();
            if (cause != null) {
                this.requireLiveSpan(cause);
            }
            final Table snapshot = this.table;
            final long proposed = (long) snapshot.allocated + 1L;
            if (snapshot.allocated >= this.limits.maxAllocatedIds()) {
                throw new SourceLimitException(
                        SourceLimit.ALLOCATED_IDS, this.limits.maxAllocatedIds(), proposed, cause);
            }
            final int index = snapshot.allocated;
            final int chunkIndex = index >>> CHUNK_SHIFT;
            final SourceUnit[][] chunks = this.ensureDirectoryCapacity(chunkIndex);
            if (chunks[chunkIndex] == null || chunks[chunkIndex].length == 0) {
                chunks[chunkIndex] = new SourceUnit[CHUNK_SIZE];
                this.supersededBits[chunkIndex] = new long[SUPERSEDED_WORDS];
            }
            final SourceId id = SourceId.of(index);
            final ScratchBuffer buffer = new ScratchBuffer(this, id, description, cause);
            this.pendingScratch.put(index, buffer);
            this.table = new Table(chunks, index + 1, snapshot.live);
            return buffer;
        }
    }

    /**
     * Registers a virtual-layout expansion without constructing its source text.
     *
     * @param origin the fully validated virtual expansion origin
     * @param textName the display name used when text is later materialized
     * @return the existing equal version or a newly allocated deferred unit
     * @throws NullPointerException if {@code origin} or {@code textName} is {@code null}
     * @throws IllegalArgumentException if the layout is not virtual or any referenced span is invalid
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws SourceLimitException if allocating a new unit would exceed a configured limit
     */
    @NotNull
    SourceUnit addExpandedDeferred(@NotNull final SourceOrigin.Expanded origin,
                                   @NotNull final String textName) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(textName, "textName");
        synchronized (this.lock) {
            this.requireNotSweeping();
            if (origin.layout() != ExpansionLayout.VIRTUAL) {
                throw new IllegalArgumentException("deferred expansion requires VIRTUAL layout");
            }
            final SourceUnit parent = this.validateSpan(origin.callSite());
            final SourceId pendingParent = parent == null ? origin.callSite().unit() : null;
            if (origin.definitionSite() != null) {
                this.validateSpan(origin.definitionSite());
            }
            final SegmentMap segments = origin.segments();
            if (!segments.hasPool()) {
                throw new IllegalArgumentException("VIRTUAL expansion requires a synthesized text pool");
            }
            for (int index = 0; index < segments.size(); index++) {
                final Span segmentOrigin = segments.origin(index);
                if (segmentOrigin != null) {
                    this.validateSpan(segmentOrigin);
                }
                final Span resolvedAt = segments.resolvedAt(index);
                if (resolvedAt != null) {
                    this.validateSpan(resolvedAt);
                }
            }
            final ExpandedKey key = new ExpandedKey(origin.callSite(), origin.name(), origin.kind(),
                    origin.definitionSite(), origin.hygiene(), origin.layout(), origin.detail());
            final Predicate<SourceUnit> content = unit -> Objects.requireNonNull(unit.segments(), "segments")
                    .equals(segments);
            return this.addPrepared(key, null, segments.length(), textName, null, origin,
                    parent, pendingParent, this.referenceIncludeDepth(origin.callSite()),
                    this.referenceExpansionDepth(origin.callSite()) + 1, origin.callSite(), content);
        }
    }

    /**
     * Registers one scratch buffer at its reserved id without interning.
     *
     * @param buffer the pending buffer owned by this map
     * @return the newly registered synthetic unit, or its already sealed unit through the caller
     * @throws NullPointerException if {@code buffer} is {@code null}
     * @throws IllegalStateException if the buffer is not pending or called from the sweep predicate
     * @throws SourceLimitException if live-unit, unit-length or total-length limits reject registration
     */
    @NotNull
    SourceUnit sealScratch(@NotNull final ScratchBuffer buffer) {
        Objects.requireNonNull(buffer, "buffer");
        synchronized (this.lock) {
            this.requireNotSweeping();
            final int index = buffer.unit().index();
            if (this.pendingScratch.get(index) != buffer) {
                throw new IllegalStateException("scratch buffer is not pending in this source map");
            }
            final Table snapshot = this.table;
            final int length = buffer.length();
            final long proposedUnits = (long) snapshot.live + 1L;
            if (proposedUnits > this.limits.maxUnits()) {
                throw new SourceLimitException(
                        SourceLimit.UNITS, this.limits.maxUnits(), proposedUnits, buffer.cause());
            }
            if (length > this.limits.maxUnitLength()) {
                throw new SourceLimitException(
                        SourceLimit.UNIT_LENGTH, this.limits.maxUnitLength(), length, buffer.cause());
            }
            final long proposedTotal = this.totalLength + length;
            if (proposedTotal > this.limits.maxTotalLength()) {
                throw new SourceLimitException(
                        SourceLimit.TOTAL_LENGTH, this.limits.maxTotalLength(), proposedTotal, buffer.cause());
            }
            final Span cause = buffer.cause();
            final SourceUnit parent = cause == null ? null : unitAt(snapshot, cause.unit().index());
            final Span liveCause = parent == null ? null : cause;
            final int includeDepth = parent == null ? 0 : parent.includeDepth();
            final SourceText text = SourceText.of(buffer.description(), buffer.contents());
            final SourceOrigin.Synthetic origin = new SourceOrigin.Synthetic(buffer.description(), liveCause);
            final int chunkIndex = index >>> CHUNK_SHIFT;
            final SourceUnit[][] chunks = this.ensureDirectoryCapacity(chunkIndex);
            SourceUnit[] chunk = chunks[chunkIndex];
            if (chunk == null || chunk.length == 0) {
                chunk = new SourceUnit[CHUNK_SIZE];
                chunks[chunkIndex] = chunk;
                this.supersededBits[chunkIndex] = new long[SUPERSEDED_WORDS];
            }
            if (chunk[index & CHUNK_MASK] != null) {
                throw new IllegalStateException(
                        "reserved scratch source unit already has a live value: " + buffer.unit());
            }
            final ScratchKey key = new ScratchKey(index);
            final SourceUnit unit = new SourceUnit(this, buffer.unit(), buffer.description(), null, origin,
                    text, length, parent, null, includeDepth, 0);
            chunk[index & CHUNK_MASK] = unit;
            this.versions.put(key, new int[]{index});
            this.keys.put(index, key);
            this.liveInChunk[chunkIndex]++;
            this.totalLength = proposedTotal;
            this.table = new Table(chunks, snapshot.allocated, snapshot.live + 1);
            this.pendingScratch.remove(index, buffer);
            return unit;
        }
    }

    /**
     * Returns the number of ids allocated during the lineage lifetime.
     *
     * <p>The count never decreases and includes ids whose units a sweep removed.
     *
     * @return the next id index
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() {
        final Table snapshot = this.table;
        return snapshot.allocated;
    }

    /**
     * Finds a live unit without distinguishing an unknown id from a removed one.
     *
     * @param id the lineage-local id to find
     * @return the live unit, or {@code null} if the id was never allocated or has been removed
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SourceUnit findUnit(@NotNull final SourceId id) {
        Objects.requireNonNull(id, "id");
        final Table snapshot = this.table;
        return unitAt(snapshot, id.index());
    }

    /**
     * Returns a required live unit by id.
     *
     * @param id the lineage-local id
     * @return the live source unit
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id is unknown or its unit has been removed
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit(@NotNull final SourceId id) {
        Objects.requireNonNull(id, "id");
        final Table snapshot = this.table;
        if (id.index() >= snapshot.allocated) {
            throw new IllegalArgumentException("unknown source unit " + id);
        }
        final SourceUnit unit = unitAt(snapshot, id.index());
        if (unit == null) {
            if (this.pendingScratch.containsKey(id.index())) {
                throw new IllegalArgumentException("unsealed scratch source unit " + id);
            }
            throw new IllegalArgumentException("removed source unit " + id);
        }
        return unit;
    }

    /**
     * Returns a required live unit by primitive index.
     *
     * @param index the lineage-local unit index
     * @return the live source unit
     * @throws IllegalArgumentException if the index is negative, unknown or removed
     */
    @NotNull
    @Contract(pure = true)
    public SourceUnit unit(final int index) {
        final Table snapshot = this.table;
        if (index < 0 || index >= snapshot.allocated) {
            throw new IllegalArgumentException("unknown source unit index " + index);
        }
        final SourceUnit unit = unitAt(snapshot, index);
        if (unit == null) {
            if (this.pendingScratch.containsKey(index)) {
                throw new IllegalArgumentException("unsealed scratch source unit #" + index);
            }
            throw new IllegalArgumentException("removed source unit #" + index);
        }
        return unit;
    }

    /**
     * Finds the current live root version for a resource identity.
     *
     * <p>An unresourced root is found through {@code ResourceId.virtual(text.name())}. The lookup briefly takes the
     * writer lock because the version index is not part of the lock-free table.
     *
     * @param resource the root interning identity
     * @return the current root unit, or {@code null} when none is live
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public SourceUnit findRoot(@NotNull final ResourceId resource) {
        Objects.requireNonNull(resource, "resource");
        synchronized (this.lock) {
            final int[] ids = this.versions.get(new RootKey(resource));
            if (ids == null) {
                return null;
            }
            return unitAt(this.table, ids[ids.length - 1]);
        }
    }

    /**
     * Returns live units in ascending id order.
     *
     * <p>The returned unmodifiable list is a snapshot. Additions whose ids were not allocated when the table was read
     * do not appear.
     *
     * @return all units observed live in the snapshot's id range
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SourceUnit> units() {
        final Table snapshot = this.table;
        final ArrayList<SourceUnit> result = new ArrayList<>(snapshot.live);
        final int chunkCount = chunkCount(snapshot.allocated);
        for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
            final SourceUnit[] chunk = snapshot.chunks[chunkIndex];
            if (chunk == null || chunk.length == 0) {
                continue;
            }
            final int slotCount = Math.min(CHUNK_SIZE, snapshot.allocated - chunkIndex * CHUNK_SIZE);
            for (int slot = 0; slot < slotCount; slot++) {
                final SourceUnit unit = chunk[slot];
                if (unit != null) {
                    result.add(unit);
                }
            }
        }
        return List.of(result.toArray(SourceUnit[]::new));
    }

    /**
     * Extracts the text identified by a live, in-bounds span.
     *
     * <p>Extracting from a virtual-layout expansion materializes that unit's deferred text before slicing it.
     *
     * @param span the source span to extract
     * @return the exact substring, or an empty string for an empty span
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if the span's unit is unknown or removed
     * @throws IndexOutOfBoundsException if the span end exceeds the unit length
     * @throws IllegalStateException if lazy materialization can no longer resolve an origin
     */
    @NotNull
    public String text(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        final SourceUnit unit = this.unit(span.unit());
        return unit.text().slice(span.start(), span.end());
    }

    /**
     * Reports whether a required live unit accepts direct edits.
     *
     * @param id the lineage-local unit id
     * @return {@code true} for a root or included unit
     * @throws NullPointerException if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id is unknown or removed
     */
    @Contract(pure = true)
    public boolean isEditable(@NotNull final SourceId id) {
        return this.unit(id).isEditable();
    }

    /**
     * Returns consecutive include frames from an included unit outward.
     *
     * <p>The innermost unit is first. Traversal stops at the first non-included origin, so an expanded unit has an
     * empty include stack even when its call site lies inside included text. If an included directive belongs to an
     * unsealed scratch buffer, its frame is returned and traversal stops because that buffer has no source unit yet.
     * The include limit bounds traversal.
     *
     * @param unit the id from which to start
     * @return an unmodifiable innermost-first include stack
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the id is unknown or removed
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<IncludeFrame> includeStack(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        final ArrayList<IncludeFrame> frames = new ArrayList<>();
        SourceUnit current = this.unit(unit);
        while (current.origin() instanceof final SourceOrigin.Included included) {
            frames.add(new IncludeFrame(current.id(), included.directive(), current.resource()));
            final SourceUnit parent = current.parent();
            if (parent == null) {
                break;
            }
            current = parent;
        }
        return List.copyOf(frames);
    }

    /**
     * Maps a span through at most one expansion spelling step.
     *
     * <p>A range contained in one one-to-one segment maps exactly. A range crossing a segment boundary collapses to
     * its mapped start. Synthesized text that is not one-to-one remains in the expanded unit when every covered segment
     * is synthesized; otherwise its anchor or the expansion call-site start is returned as an empty span.
     *
     * @param span the live, in-bounds span to map
     * @return the immediate spelling or the unchanged span for a non-expanded unit
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span immediateSpelling(@NotNull final Span span) {
        final SourceUnit unit = this.requireLiveSpan(span);
        return unit.origin() instanceof SourceOrigin.Expanded
                ? this.immediateSpellingStep(unit, span) : span;
    }

    /**
     * Maps repeatedly through expansion spellings until reaching a fixed point or non-expanded unit.
     *
     * <p>The iterative walk performs at most 65,536 ancestry steps and returns the last valid location if that bound is
     * reached. An unsealed scratch is rejected only as the initial input; one reached through a live expansion is
     * the terminal spelling.
     *
     * @param span the live, in-bounds span to map
     * @return the outermost spelling reachable under the segment rules
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span spelling(@NotNull final Span span) {
        Span current = span;
        this.requireLiveSpan(current);
        for (int step = 0; step < MAX_LOCATION_STEPS; step++) {
            final SourceUnit unit = this.referenceUnit(current.unit());
            if (unit == null || !(unit.origin() instanceof SourceOrigin.Expanded)) {
                return current;
            }
            final Span next = this.immediateSpellingStep(unit, current);
            if (next.equals(current)) {
                return current;
            }
            current = next;
        }
        return current;
    }

    /**
     * Returns the outermost expansion call site containing a span.
     *
     * <p>Every expanded level replaces the current range with the complete call-site span. The iterative walk is
     * capped at 65,536 levels.
     *
     * @param span the live, in-bounds span to map
     * @return the outermost call site, or the unchanged span for a non-expanded unit
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span expansion(@NotNull final Span span) {
        Span current = span;
        this.requireLiveSpan(current);
        for (int step = 0; step < MAX_LOCATION_STEPS; step++) {
            final SourceUnit unit = this.unit(current.unit());
            if (!(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
                return current;
            }
            current = expanded.callSite();
        }
        return current;
    }

    /**
     * Maps a span to the file-oriented location used for primary diagnostics.
     *
     * <p>Argument segments follow one-to-one spelling, while definition and synthesized expansion text maps to the
     * complete call site. Synthetic units follow their optional cause. Root and included units are fixed points.
     * An unsealed scratch reached through a live expansion is the terminal location, although it remains invalid as
     * the initial query input. Presumed line remaps do not affect the returned span. The iterative walk is capped at
     * 65,536 levels.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=locateThroughExpansion :
     * final SourceMap sources = SourceMap.create();
     * final SourceUnit root = sources.addRoot(SourceText.of("input", "F(a) body"));
     * final SourceUnit expanded = sources.beginExpansion(root.span(0, 4), "F", ExpansionKind.FUNCTION_MACRO)
     *         .appendCopied(root.span(2, 3), SegmentRole.ARGUMENT)
     *         .appendCopied(root.span(5, 9), SegmentRole.DEFINITION)
     *         .finish();
     * final Span argument = expanded.span(0, 1);
     * final Span body = expanded.span(1, 5);
     * return sources.fileLocation(argument) + " " + sources.immediateCaller(body) + " "
     *         + sources.isInDefinitionBody(body);
     * }
     * <!-- @formatter:on -->
     *
     * @param span the live, in-bounds span to map
     * @return the first root, included or unanchored synthetic location reached
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span fileLocation(@NotNull final Span span) {
        Span current = span;
        this.requireLiveSpan(current);
        for (int step = 0; step < MAX_LOCATION_STEPS; step++) {
            final SourceUnit unit = this.referenceUnit(current.unit());
            if (unit == null) {
                return current;
            }
            switch (unit.origin()) {
                case SourceOrigin.Root _, SourceOrigin.Included _ -> {
                    return current;
                }
                case SourceOrigin.Synthetic synthetic -> {
                    if (synthetic.cause() == null) {
                        return current;
                    }
                    current = synthetic.cause();
                }
                case SourceOrigin.Expanded expanded -> {
                    final SegmentMap segments = expanded.segments();
                    if (segments.size() != 0
                            && segments.role(segments.indexAt(current.start())) == SegmentRole.ARGUMENT) {
                        current = this.oneToOneStep(unit, current);
                    } else {
                        current = expanded.callSite();
                    }
                }
            }
        }
        return current;
    }

    /**
     * Maps both endpoints of a span to one ordered file range when possible.
     *
     * <p>An empty span maps exactly as {@link #fileLocation(Span)}. A non-empty span returns {@code null} when its
     * endpoints reach different units or reverse order. When either endpoint maps to a complete expansion call site,
     * the returned range contains that complete endpoint range. The exclusive end is clamped to the reached unit's
     * length, including an unsealed scratch reached through live expansion ancestry.
     *
     * @param span the live, in-bounds span to map
     * @return one ordered file range, or {@code null} when no such range exists
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @Nullable
    @Contract(pure = true)
    public Span fileRange(@NotNull final Span span) {
        this.requireLiveSpan(span);
        if (span.isEmpty()) {
            return this.fileLocation(span);
        }
        final Span first = this.fileLocation(Span.empty(span.unit(), span.start()));
        final Span last = this.fileLocation(Span.empty(span.unit(), span.end() - 1));
        if (!first.unit().equals(last.unit()) || first.start() > last.start()) {
            return null;
        }
        final int unitLength = this.originLength(first.unit().index());
        final long endpointEnd = Math.max(first.end(), Math.max(last.end(), (long) last.start() + 1L));
        final int end = (int) Math.min(endpointEnd, unitLength);
        return first.start() <= end ? Span.of(first.unit(), first.start(), end) : null;
    }

    /**
     * Maps one expansion level toward the immediate caller.
     *
     * <p>Argument text follows one-to-one spelling. Definition, synthesized and empty expansion output maps to the
     * complete call-site span.
     *
     * @param span the live, in-bounds span to map
     * @return the immediate caller location, or the unchanged span for a non-expanded unit
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span immediateCaller(@NotNull final Span span) {
        final SourceUnit unit = this.requireLiveSpan(span);
        if (!(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
            return span;
        }
        final SegmentMap segments = expanded.segments();
        if (segments.size() != 0 && segments.role(segments.indexAt(span.start())) == SegmentRole.ARGUMENT) {
            return this.oneToOneStep(unit, span);
        }
        return expanded.callSite();
    }

    /**
     * Follows consecutive argument segments to their outermost caller spelling.
     *
     * <p>The walk stops at the first non-expanded unit, an unsealed scratch reached through live expansion ancestry,
     * or a non-argument segment and is capped at 65,536 steps.
     *
     * @param span the live, in-bounds span to map
     * @return the outermost consecutively passed-through argument location
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span topCaller(@NotNull final Span span) {
        Span current = span;
        this.requireLiveSpan(current);
        for (int step = 0; step < MAX_LOCATION_STEPS; step++) {
            final SourceUnit unit = this.referenceUnit(current.unit());
            if (unit == null || !(unit.origin() instanceof SourceOrigin.Expanded)) {
                return current;
            }
            final SegmentMap segments = Objects.requireNonNull(unit.segments(), "segments");
            if (segments.size() == 0
                    || segments.role(segments.indexAt(current.start())) != SegmentRole.ARGUMENT) {
                return current;
            }
            current = this.oneToOneStep(unit, current);
        }
        return current;
    }

    /**
     * Reports whether a location belongs to definition or synthesized expansion output.
     *
     * <p>Argument text is followed outward. A pending scratch reached through live expansion ancestry is treated as
     * non-definition content. Empty expanded output and ancestry-step exhaustion return {@code true} conservatively,
     * allowing refactoring clients to reject an unsafe edit.
     *
     * @param span the live, in-bounds span to inspect
     * @return {@code true} for definition or synthesized expansion content
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @Contract(pure = true)
    public boolean isInDefinitionBody(@NotNull final Span span) {
        Span current = span;
        this.requireLiveSpan(current);
        for (int step = 0; step < MAX_LOCATION_STEPS; step++) {
            final SourceUnit unit = this.referenceUnit(current.unit());
            if (unit == null || !(unit.origin() instanceof SourceOrigin.Expanded)) {
                return false;
            }
            final SegmentMap segments = Objects.requireNonNull(unit.segments(), "segments");
            if (segments.size() == 0) {
                return true;
            }
            final int segment = segments.indexAt(current.start());
            if (segments.role(segment) != SegmentRole.ARGUMENT) {
                return true;
            }
            current = this.oneToOneStep(unit, current);
        }
        return true;
    }

    /**
     * Returns visible expansion frames from innermost to outermost.
     *
     * <p>Preprocessed-output assembly units are skipped while their call-site ancestry is still traversed. The
     * iterative walk performs at most 65,536 steps and returns an immutable list.
     *
     * @param span the live, in-bounds starting span
     * @return visible frames in deterministic innermost-first order
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ExpansionFrame> expansionStack(@NotNull final Span span) {
        Span current = span;
        this.requireLiveSpan(current);
        final ArrayList<ExpansionFrame> frames = new ArrayList<>();
        for (int step = 0; step < MAX_LOCATION_STEPS; step++) {
            final SourceUnit unit = this.unit(current.unit());
            if (!(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
                break;
            }
            if (expanded.kind() != ExpansionKind.PREPROCESSED_OUTPUT) {
                frames.add(new ExpansionFrame(
                        unit.id(), expanded.name(), expanded.kind(), expanded.callSite(), expanded.definitionSite()));
            }
            current = expanded.callSite();
        }
        return List.copyOf(frames);
    }

    /**
     * Finds expansion ranges that copy a complete spelling span one-to-one.
     *
     * <p>Results are breadth-first by expansion depth and then sorted by unit id, start and end. Duplicates are
     * removed, the input span itself is never included, traversal is capped by the configured expansion depth and at
     * most 65,536 spans are returned. The first query for an origin unit scans existing live expanded units; later
     * queries scan only ids allocated since the cached immutable index was published. A sweep invalidates all indexes.
     *
     * @param spelled the complete live spelling to trace into expansions
     * @return immutable copied ranges in deterministic level order
     * @throws NullPointerException if {@code spelled} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the unit length
     */
    @NotNull
    public @Unmodifiable List<Span> mapDown(@NotNull final Span spelled) {
        this.requireLiveSpan(spelled);
        final ArrayList<Span> result = new ArrayList<>();
        List<Span> frontier = List.of(spelled);
        for (int level = 0; !frontier.isEmpty() && level < this.limits.maxExpansionDepth()
                && result.size() < MAX_MAP_DOWN_RESULTS; level++) {
            final ArrayList<Span> next = new ArrayList<>();
            for (final Span current : frontier) {
                final MapDownIndex index = this.indexFor(current.unit().index());
                final int last = index.lastStartAtMost(current.start());
                for (int row = last; row >= 0 && index.runningMaxEnd[row] >= current.end(); row--) {
                    if (index.originStarts[row] <= current.start() && current.end() <= index.originEnds[row]) {
                        final int mappedStart = index.segmentStarts[row]
                                + current.start() - index.originStarts[row];
                        final int mappedEnd = index.segmentStarts[row]
                                + current.end() - index.originStarts[row];
                        next.add(Span.of(index.expansionUnits[row], mappedStart, mappedEnd));
                    }
                }
            }
            next.sort((final Span left, final Span right) -> {
                int comparison = Integer.compare(left.unit().index(), right.unit().index());
                if (comparison == 0) {
                    comparison = Integer.compare(left.start(), right.start());
                }
                if (comparison == 0) {
                    comparison = Integer.compare(left.end(), right.end());
                }
                return comparison;
            });
            final ArrayList<Span> unique = new ArrayList<>(next.size());
            Span previous = null;
            final int remaining = MAX_MAP_DOWN_RESULTS - result.size();
            for (final Span candidate : next) {
                if (!candidate.equals(previous)) {
                    unique.add(candidate);
                    if (unique.size() == remaining) {
                        break;
                    }
                }
                previous = candidate;
            }
            result.addAll(unique);
            frontier = unique;
        }
        return List.copyOf(result);
    }

    /**
     * Replaces the presentation-only line remap table of one live unit.
     *
     * <p>Offsets must be strictly increasing and lie in {@code [0, unit.length()]}. The input list is copied
     * defensively; an empty list removes the table. Remaps do not affect source location queries.
     *
     * @param unit the live source unit receiving the table
     * @param remaps the complete ordered replacement table
     * @throws NullPointerException if {@code unit}, {@code remaps} or any element is {@code null}
     * @throws IllegalArgumentException if the unit is unknown, removed or unsealed, or offsets are invalid
     * @throws IllegalStateException if called from this map's sweep predicate
     */
    public void setLineRemaps(@NotNull final SourceId unit, @NotNull final List<LineRemap> remaps) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(remaps, "remaps");
        synchronized (this.lock) {
            this.requireNotSweeping();
            final SourceUnit source = this.requireLiveUnit(unit);
            final ArrayList<LineRemap> copy = new ArrayList<>(remaps.size());
            int previous = -1;
            for (int index = 0; index < remaps.size(); index++) {
                final LineRemap remap = Objects.requireNonNull(remaps.get(index), "remaps[" + index + "]");
                if (remap.offset() > source.length()) {
                    throw new IllegalArgumentException(
                            "line remap offset " + remap.offset() + " exceeds source unit length " + source.length());
                }
                if (remap.offset() <= previous) {
                    throw new IllegalArgumentException(
                            "line remap offsets must be strictly increasing: " + previous + ", " + remap.offset());
                }
                copy.add(remap);
                previous = remap.offset();
            }
            if (copy.isEmpty()) {
                this.lineRemapTables.remove(unit.index());
            } else {
                this.lineRemapTables.put(unit.index(), List.copyOf(copy));
            }
        }
    }

    /**
     * Returns the current presentation-only remap table of one live unit.
     *
     * @param unit the live source unit to inspect
     * @return the immutable ordered table, or an empty list when none is registered
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalArgumentException if the unit is unknown, removed or an unsealed scratch
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<LineRemap> lineRemaps(@NotNull final SourceId unit) {
        Objects.requireNonNull(unit, "unit");
        this.requireLiveUnit(unit);
        return this.lineRemapTables.getOrDefault(unit.index(), List.of());
    }

    /**
     * Computes a one-based presented position after applying the last remap at or before an offset.
     *
     * <p>The column always comes from the physical text in the requested unit. The remapped line formula assigns
     * {@link LineRemap#presentedLine()} to the physical line after the directive line. Values below one and arithmetic
     * overflow are clamped to the positive {@code int} range. Computing the position materializes virtual text.
     *
     * <!-- @formatter:off -->
     * {@snippet lang=java id=presumedPosition :
     * final SourceMap sources = SourceMap.create();
     * final SourceUnit unit = sources.addRoot(SourceText.of(
     *         "physical.cfg", "a\nb\n#line 100 \"virtual.cfg\"\nc\nd\ne\n"));
     * sources.setLineRemaps(unit.id(), List.of(new LineRemap(4, 100, "virtual.cfg")));
     * final int offset = unit.text().asString().indexOf("e\n");
     * final PresumedPosition position = sources.presumedPosition(unit.id(), offset, ColumnUnit.UTF16);
     * return position.name() + ":" + position.line() + ":" + position.column();
     * }
     * <!-- @formatter:on -->
     *
     * @param unit the live source unit
     * @param offset the UTF-16 offset in {@code [0, unit.length()]}
     * @param columnUnit the unit used to count the physical column
     * @return the one-based presented position
     * @throws NullPointerException if {@code unit} or {@code columnUnit} is {@code null}
     * @throws IllegalArgumentException if the unit is unknown, removed or an unsealed scratch
     * @throws IndexOutOfBoundsException if {@code offset} lies outside the unit
     */
    @NotNull
    public PresumedPosition presumedPosition(@NotNull final SourceId unit,
                                             @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                             @NotNull final ColumnUnit columnUnit) {
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(columnUnit, "columnUnit");
        final SourceUnit source = this.requireLiveUnit(unit);
        if (offset < 0 || offset > source.length()) {
            throw new IndexOutOfBoundsException(
                    "offset " + offset + " outside [0, " + source.length() + "]");
        }
        final LineMap lines = source.text().lines();
        final int physicalLine = lines.lineOf(offset);
        final int physicalColumn = lines.column(offset, columnUnit);
        final List<LineRemap> remaps = this.lineRemapTables.getOrDefault(unit.index(), List.of());
        int low = 0;
        int high = remaps.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (remaps.get(middle).offset() <= offset) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        final int column = (int) Math.min((long) physicalColumn + 1L, Integer.MAX_VALUE);
        if (low == 0) {
            final int line = (int) Math.min((long) physicalLine + 1L, Integer.MAX_VALUE);
            return new PresumedPosition(source.name(), line, column);
        }
        final LineRemap remap = remaps.get(low - 1);
        final long delta = (long) physicalLine - lines.lineOf(remap.offset()) - 1L;
        final long computed = remap.presentedLine() + delta;
        final int line = (int) Math.max(1L, Math.min(computed, Integer.MAX_VALUE));
        final String name = remap.presentedName() == null ? source.name() : remap.presentedName();
        return new PresumedPosition(name, line, column);
    }

    /**
     * Removes superseded units, rejected roots and every unit derived from a removal.
     *
     * <p>The predicate receives current, non-superseded roots in ascending id order. It runs before any mutation; if it
     * throws, the exception propagates and the map is unchanged. Reads are allowed from the predicate, but additions
     * and nested sweeps throw {@link IllegalStateException}. Other writers wait for the complete sweep.
     *
     * <p>After a successful sweep, every key has at most one live version, no live unit is superseded and every live
     * provenance reference identifies a live lower-id unit. Fully allocated empty chunks are released. Cost is linear
     * in allocated chunk slots, live units and their references.
     *
     * @param keepRoot predicate returning {@code true} for each current root to retain
     * @return the number of units removed
     * @throws NullPointerException if {@code keepRoot} is {@code null}
     * @throws IllegalStateException if called from this map's sweep predicate
     * @throws RuntimeException if the predicate throws one; the map remains unchanged
     */
    @ApiStatus.Experimental
    public int sweep(@NotNull final Predicate<? super SourceUnit> keepRoot) {
        Objects.requireNonNull(keepRoot, "keepRoot");
        synchronized (this.lock) {
            this.requireNotSweeping();
            this.sweeping = true;
            try {
                final Table snapshot = this.table;
                final IntBuffer rejected = new IntBuffer();
                final int chunkCount = chunkCount(snapshot.allocated);
                for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
                    final SourceUnit[] chunk = snapshot.chunks[chunkIndex];
                    if (chunk == null || chunk.length == 0) {
                        continue;
                    }
                    final int slotCount = Math.min(CHUNK_SIZE, snapshot.allocated - chunkIndex * CHUNK_SIZE);
                    for (int slot = 0; slot < slotCount; slot++) {
                        final SourceUnit unit = chunk[slot];
                        final int index = chunkIndex * CHUNK_SIZE + slot;
                        if (unit != null && unit.origin() instanceof SourceOrigin.Root
                                && !this.isSupersededIndex(index) && !keepRoot.test(unit)) {
                            rejected.add(index);
                        }
                    }
                }

                int removed = 0;
                for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
                    final SourceUnit[] chunk = snapshot.chunks[chunkIndex];
                    if (chunk == null || chunk.length == 0) {
                        continue;
                    }
                    final int slotCount = Math.min(CHUNK_SIZE, snapshot.allocated - chunkIndex * CHUNK_SIZE);
                    for (int slot = 0; slot < slotCount; slot++) {
                        final SourceUnit unit = chunk[slot];
                        if (unit == null) {
                            continue;
                        }
                        final int index = chunkIndex * CHUNK_SIZE + slot;
                        final boolean reject = rejected.take(index);
                        if (this.isSupersededIndex(index) || reject || this.referencesRemoved(unit)) {
                            this.removeUnit(unit, snapshot);
                            removed++;
                        }
                    }
                }

                final SourceUnit[][] chunks = snapshot.chunks;
                for (int chunkIndex = 0; chunkIndex < chunkCount; chunkIndex++) {
                    final SourceUnit[] chunk = chunks[chunkIndex];
                    final boolean fullyAllocated = (long) (chunkIndex + 1) * CHUNK_SIZE <= snapshot.allocated;
                    if (fullyAllocated && chunk != null && chunk.length != 0
                            && this.liveInChunk[chunkIndex] == 0) {
                        chunks[chunkIndex] = REMOVED_CHUNK;
                        this.supersededBits[chunkIndex] = null;
                    }
                }
                synchronized (this.mapDownLock) {
                    this.mapDownIndexes.clear();
                }
                this.table = new Table(chunks, snapshot.allocated, snapshot.live - removed);
                return removed;
            } finally {
                this.sweeping = false;
            }
        }
    }

    /**
     * Reports a live unit's version status for same-package invariant tests.
     *
     * @param id the unit id to inspect
     * @return {@code true} only when the unit is live and superseded
     * @throws NullPointerException if {@code id} is {@code null}
     */
    boolean isSuperseded(@NotNull final SourceId id) {
        Objects.requireNonNull(id, "id");
        synchronized (this.lock) {
            return unitAt(this.table, id.index()) != null && this.isSupersededIndex(id.index());
        }
    }

    /**
     * Counts created chunk arrays that have not been released.
     *
     * @return the number of retained storage chunks
     */
    int retainedChunkCount() {
        synchronized (this.lock) {
            int count = 0;
            final SourceUnit[][] chunks = this.table.chunks;
            for (final SourceUnit[] chunk : chunks) {
                if (chunk != null && chunk.length != 0) {
                    count++;
                }
            }
            return count;
        }
    }

    /**
     * Returns a bounded count summary without unit or source contents.
     *
     * @return allocated-id and live-unit counts
     */
    @NotNull
    @Override
    @Contract(pure = true)
    public String toString() {
        final Table snapshot = this.table;
        return "SourceMap[ids=" + snapshot.allocated + ", live=" + snapshot.live + "]";
    }

    /**
     * Rejects mutation attempted reentrantly from a sweep predicate.
     *
     * @throws IllegalStateException if predicate evaluation is in progress
     */
    private void requireNotSweeping() {
        if (this.sweeping) {
            throw new IllegalStateException("source map is being swept");
        }
    }

    /**
     * Validates a span used by source construction, including a pending scratch unit.
     *
     * @param span the non-null provenance reference
     * @return the live referenced unit, or {@code null} for a pending scratch unit
     * @throws IllegalArgumentException if the id is unknown or removed, or the end exceeds the current unit length
     */
    @Nullable
    private SourceUnit validateSpan(@NotNull final Span span) {
        final Table snapshot = this.table;
        final int index = span.unit().index();
        if (index >= snapshot.allocated) {
            throw new IllegalArgumentException(
                    "span " + span + " refers to unknown source unit " + span.unit());
        }
        final SourceUnit unit = unitAt(snapshot, index);
        if (unit != null) {
            if (span.end() > unit.length()) {
                throw new IllegalArgumentException(
                        "span " + span + " exceeds the length " + unit.length()
                                + " of source unit " + span.unit());
            }
            return unit;
        }
        final ScratchBuffer scratch = this.pendingScratch.get(index);
        if (scratch == null) {
            throw new IllegalArgumentException(
                    "span " + span + " refers to removed source unit " + span.unit());
        }
        if (span.end() > scratch.length()) {
            throw new IllegalArgumentException(
                    "span " + span + " exceeds the current length " + scratch.length()
                            + " of unsealed scratch source unit " + span.unit());
        }
        return null;
    }

    /**
     * Validates a builder origin while serializing against additions and sweeps.
     *
     * @param span the origin, anchor, spelling or resolved-at span
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if the span is unknown, removed or out of bounds
     */
    void validateExpansionSpan(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        synchronized (this.lock) {
            this.validateSpan(span);
        }
    }

    /**
     * Returns the current length of a live or pending origin unit.
     *
     * @param unitIndex the allocated unit index
     * @return the live unit length or current pending scratch length
     * @throws IllegalArgumentException if the index is unknown or removed
     */
    int originLength(final int unitIndex) {
        synchronized (this.lock) {
            final SourceUnit unit = unitAt(this.table, unitIndex);
            if (unit != null) {
                return unit.length();
            }
            final ScratchBuffer scratch = this.pendingScratch.get(unitIndex);
            if (scratch != null) {
                return scratch.length();
            }
            throw new IllegalArgumentException("unknown or removed origin source unit #" + unitIndex);
        }
    }

    /**
     * Appends characters from a live unit or pending scratch without changing provenance state.
     *
     * <p>The writer lock is released before a live virtual unit can materialize, preserving the lock order between
     * source registration and materialization.
     *
     * @param origin the validated source range
     * @param out the destination receiving its exact characters
     * @throws NullPointerException if {@code origin} or {@code out} is {@code null}
     * @throws IllegalArgumentException if the span is unknown, removed or out of bounds
     * @throws IllegalStateException if lazy materialization can no longer resolve an origin
     */
    void appendOriginText(@NotNull final Span origin, @NotNull final StringBuilder out) {
        Objects.requireNonNull(origin, "origin");
        Objects.requireNonNull(out, "out");
        final SourceUnit unit;
        final ScratchBuffer scratch;
        synchronized (this.lock) {
            unit = this.validateSpan(origin);
            scratch = unit == null ? this.pendingScratch.get(origin.unit().index()) : null;
        }
        if (scratch != null) {
            scratch.appendText(origin, out);
        } else {
            out.append(Objects.requireNonNull(unit, "origin unit").text().asString(), origin.start(), origin.end());
        }
    }

    /**
     * Reports whether a unit can provide a one-to-one synthetic spelling.
     *
     * @param id the allocated unit id
     * @return {@code true} for pending scratch and live synthetic units
     * @throws NullPointerException if {@code id} is {@code null}
     */
    boolean isSpellingUnit(@NotNull final SourceId id) {
        Objects.requireNonNull(id, "id");
        final SourceUnit unit = this.findUnit(id);
        return this.pendingScratch.containsKey(id.index())
                || (unit != null && unit.origin() instanceof SourceOrigin.Synthetic);
    }

    /**
     * Returns the include depth represented by a validated live or pending reference.
     *
     * @param span the validated reference
     * @return the referenced unit's include depth, or zero when a pending scratch's cause was removed
     */
    private int referenceIncludeDepth(@NotNull final Span span) {
        final SourceUnit unit = unitAt(this.table, span.unit().index());
        if (unit != null) {
            return unit.includeDepth();
        }
        final ScratchBuffer scratch = Objects.requireNonNull(
                this.pendingScratch.get(span.unit().index()), "pending scratch");
        if (scratch.cause() == null) {
            return 0;
        }
        final SourceUnit cause = unitAt(this.table, scratch.cause().unit().index());
        return cause == null ? 0 : cause.includeDepth();
    }

    /**
     * Returns the expansion depth represented by a validated live or pending reference.
     *
     * @param span the validated reference
     * @return the referenced live depth, or zero for a pending synthetic scratch
     */
    private int referenceExpansionDepth(@NotNull final Span span) {
        final SourceUnit unit = unitAt(this.table, span.unit().index());
        return unit == null ? 0 : unit.expansionDepth();
    }

    /**
     * Requires a live unit and distinguishes pending scratch from removed storage.
     *
     * @param id the non-null source id
     * @return the live unit
     * @throws IllegalArgumentException if the id is unknown, removed or pending
     */
    @NotNull
    private SourceUnit requireLiveUnit(@NotNull final SourceId id) {
        final Table snapshot = this.table;
        if (id.index() >= snapshot.allocated) {
            throw new IllegalArgumentException("unknown source unit " + id);
        }
        final SourceUnit unit = unitAt(snapshot, id.index());
        if (unit != null) {
            return unit;
        }
        if (this.pendingScratch.containsKey(id.index())) {
            throw new IllegalArgumentException("unsealed scratch source unit " + id);
        }
        throw new IllegalArgumentException("removed source unit " + id);
    }

    /**
     * Resolves a provenance-walk location without rejecting a pending scratch reached from a live unit.
     *
     * @param id the mapped source id
     * @return the live unit, or {@code null} when the id names a pending scratch buffer
     * @throws IllegalArgumentException if the id is unknown or has been removed
     */
    @Nullable
    private SourceUnit referenceUnit(@NotNull final SourceId id) {
        final Table snapshot = this.table;
        final SourceUnit unit = unitAt(snapshot, id.index());
        if (unit != null) {
            return unit;
        }
        if (this.pendingScratch.containsKey(id.index())) {
            return null;
        }
        return this.requireLiveUnit(id);
    }

    /**
     * Validates a public query span using query-specific exception categories.
     *
     * @param span the query input
     * @return the live containing unit
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if the unit is unknown, removed or pending
     * @throws IndexOutOfBoundsException if the end exceeds the unit length
     */
    @NotNull
    private SourceUnit requireLiveSpan(@NotNull final Span span) {
        Objects.requireNonNull(span, "span");
        final SourceUnit unit = this.requireLiveUnit(span.unit());
        if (span.end() > unit.length()) {
            throw new IndexOutOfBoundsException(
                    "span " + span + " exceeds the length " + unit.length()
                            + " of source unit " + span.unit());
        }
        return unit;
    }

    /**
     * Applies immediate-spelling rules to a validated span in an expanded unit.
     *
     * @param expanded the containing expanded unit
     * @param span the in-bounds span
     * @return the mapped or unchanged span
     */
    @NotNull
    private Span immediateSpellingStep(@NotNull final SourceUnit expanded, @NotNull final Span span) {
        final SegmentMap segments = Objects.requireNonNull(expanded.segments(), "segments");
        if (segments.size() == 0) {
            final SourceOrigin.Expanded origin = (SourceOrigin.Expanded) expanded.origin();
            return Span.empty(origin.callSite().unit(), origin.callSite().start());
        }
        final int first = segments.indexAt(span.start());
        final int last = segments.indexAt(Math.max(span.start(), span.end() - 1));
        if (isOneToOne(segments, first)) {
            return this.oneToOneStep(expanded, span);
        }
        for (int index = first; index <= last; index++) {
            if (segments.role(index) != SegmentRole.SYNTHESIZED || isOneToOne(segments, index)) {
                return this.oneToOneStep(expanded, span);
            }
        }
        return span;
    }

    /**
     * Maps one range through a segment's equal-length origin or returns a zero-width fallback.
     *
     * @param expanded the containing expanded unit
     * @param span the in-bounds range in that unit
     * @return an exact one-to-one mapping or a collapsed anchor or call-site position
     */
    @NotNull
    Span oneToOneStep(@NotNull final SourceUnit expanded, @NotNull final Span span) {
        final SourceOrigin.Expanded sourceOrigin = (SourceOrigin.Expanded) expanded.origin();
        final SegmentMap segments = sourceOrigin.segments();
        if (segments.size() == 0) {
            return Span.empty(sourceOrigin.callSite().unit(), sourceOrigin.callSite().start());
        }
        final int first = segments.indexAt(span.start());
        final int last = segments.indexAt(Math.max(span.start(), span.end() - 1));
        final Span origin = segments.origin(first);
        if (first == last && isOneToOne(segments, first)) {
            final int delta = span.start() - segments.start(first);
            return Span.of(Objects.requireNonNull(origin, "one-to-one origin").unit(),
                    origin.start() + delta,
                    origin.start() + span.end() - segments.start(first));
        }
        if (isOneToOne(segments, first)) {
            final int delta = span.start() - segments.start(first);
            return Span.empty(Objects.requireNonNull(origin, "one-to-one origin").unit(), origin.start() + delta);
        }
        if (origin != null) {
            return Span.empty(origin.unit(), origin.start());
        }
        return Span.empty(sourceOrigin.callSite().unit(), sourceOrigin.callSite().start());
    }

    /**
     * Reports whether a segment's origin exists and has equal UTF-16 length.
     *
     * @param segments the segment table
     * @param index the validated row index
     * @return {@code true} for a one-to-one row
     */
    private static boolean isOneToOne(@NotNull final SegmentMap segments, final int index) {
        final Span origin = segments.origin(index);
        return origin != null && origin.length() == segments.segmentLength(index);
    }

    /**
     * Returns or extends the immutable reverse index for one origin unit.
     *
     * @param originUnit the lineage-local origin index
     * @return an index covering every id allocated before its publication
     */
    @NotNull
    private MapDownIndex indexFor(final int originUnit) {
        synchronized (this.mapDownLock) {
            final int covered = this.table.allocated;
            final MapDownIndex existing = this.mapDownIndexes.get(originUnit);
            if (existing != null && existing.coveredUpTo >= covered) {
                return existing;
            }
            final ArrayList<MapDownRow> rows = new ArrayList<>();
            int start = 0;
            if (existing != null) {
                start = existing.coveredUpTo;
                for (int index = 0; index < existing.originStarts.length; index++) {
                    rows.add(new MapDownRow(existing.originStarts[index], existing.originEnds[index],
                            existing.expansionUnits[index], existing.segmentStarts[index]));
                }
            }
            final Table snapshot = this.table;
            final int end = Math.min(covered, snapshot.allocated);
            for (int unitIndex = start; unitIndex < end; unitIndex++) {
                final SourceUnit unit = unitAt(snapshot, unitIndex);
                if (unit == null || !(unit.origin() instanceof final SourceOrigin.Expanded expanded)) {
                    continue;
                }
                final SegmentMap segments = expanded.segments();
                for (int segment = 0; segment < segments.size(); segment++) {
                    final Span origin = segments.origin(segment);
                    if (origin != null && origin.unit().index() == originUnit
                            && origin.length() == segments.segmentLength(segment)) {
                        rows.add(new MapDownRow(origin.start(), origin.end(), unitIndex, segments.start(segment)));
                    }
                }
            }
            rows.sort((final MapDownRow left, final MapDownRow right) -> {
                int comparison = Integer.compare(left.originStart(), right.originStart());
                if (comparison == 0) {
                    comparison = Integer.compare(left.expansionUnit(), right.expansionUnit());
                }
                if (comparison == 0) {
                    comparison = Integer.compare(left.segmentStart(), right.segmentStart());
                }
                return comparison;
            });
            final MapDownIndex index = MapDownIndex.from(rows, end);
            this.mapDownIndexes.put(originUnit, index);
            return index;
        }
    }

    /**
     * Materializes a deferred virtual expansion through an explicit dependency stack.
     *
     * <p>The materialization monitor is never held while acquiring the writer lock. Segment origins always have lower
     * ids, and the explicit stack keeps arbitrarily deep valid chains independent of the Java call stack.
     *
     * @param unit the deferred source unit
     * @throws NullPointerException if {@code unit} is {@code null}
     * @throws IllegalStateException if the unit is not virtual or a required origin has been removed
     */
    void materialize(@NotNull final SourceUnit unit) {
        Objects.requireNonNull(unit, "unit");
        synchronized (this.materializationLock) {
            if (unit.materializedText() != null) {
                return;
            }
            if (!(unit.origin() instanceof final SourceOrigin.Expanded expanded)
                    || expanded.layout() != ExpansionLayout.VIRTUAL) {
                throw new IllegalStateException("source unit " + unit.id() + " has no deferred virtual text");
            }
            final ArrayList<MaterializationFrame> stack = new ArrayList<>();
            stack.add(new MaterializationFrame(unit));
            while (!stack.isEmpty()) {
                final MaterializationFrame frame = stack.getLast();
                final SegmentMap segments = Objects.requireNonNull(frame.unit.segments(), "segments");
                if (frame.segment == segments.size()) {
                    frame.unit.publishText(SourceText.of(frame.unit.name(), frame.output.toString()));
                    stack.removeLast();
                    continue;
                }
                final int segment = frame.segment;
                if (segments.hasPooledText(segment)) {
                    segments.appendPooledText(segment, frame.output);
                    frame.segment++;
                    continue;
                }
                final Span origin = segments.origin(segment);
                if (origin == null) {
                    throw new IllegalStateException(
                            "virtual source unit " + frame.unit.id() + " segment " + segment
                                    + " has neither an origin nor pooled text");
                }
                final Table snapshot = this.table;
                final SourceUnit originUnit = unitAt(snapshot, origin.unit().index());
                if (originUnit == null) {
                    final ScratchBuffer scratch = this.pendingScratch.get(origin.unit().index());
                    if (scratch == null) {
                        throw new IllegalStateException(
                                "cannot materialize " + frame.unit.id() + ": origin " + origin.unit()
                                        + " has been removed");
                    }
                    scratch.appendText(origin, frame.output);
                    frame.segment++;
                    continue;
                }
                final SourceText originText = originUnit.materializedText();
                if (originText == null) {
                    stack.add(new MaterializationFrame(originUnit));
                    continue;
                }
                frame.output.append(originText.asString(), origin.start(), origin.end());
                frame.segment++;
            }
        }
    }

    /**
     * Interns prepared, fully validated unit data or allocates and publishes a new unit.
     *
     * @param key the stable interning key
     * @param text the materialized source text, or {@code null} for deferred virtual text
     * @param length the validated UTF-16 unit length
     * @param name the unit display name
     * @param resource the optional resource identity
     * @param origin the complete source origin
     * @param parent the primary referenced unit when already live
     * @param pendingParent a reserved scratch parent, or {@code null}
     * @param includeDepth the proposed include depth
     * @param expansionDepth the proposed expansion depth
     * @param site the source site for a limit failure
     * @param contentEquals predicate comparing a live version's content to the proposal
     * @return an equal live version or the newly allocated unit
     * @throws SourceLimitException if allocation would exceed a configured limit
     */
    @NotNull
    private SourceUnit addPrepared(@NotNull final Object key, @Nullable final SourceText text, final int length,
                                   @NotNull final String name, @Nullable final ResourceId resource,
                                   @NotNull final SourceOrigin origin, @Nullable final SourceUnit parent,
                                   @Nullable final SourceId pendingParent, final int includeDepth,
                                   final int expansionDepth, @Nullable final Span site,
                                   @NotNull final Predicate<SourceUnit> contentEquals) {
        final int[] existingVersions = this.versions.get(key);
        if (existingVersions != null) {
            for (int position = existingVersions.length - 1; position >= 0; position--) {
                final int id = existingVersions[position];
                final SourceUnit existing = Objects.requireNonNull(unitAt(this.table, id), "version");
                if (contentEquals.test(existing)) {
                    if (position == existingVersions.length - 1) {
                        return existing;
                    }
                    final int lastId = existingVersions[existingVersions.length - 1];
                    this.setSuperseded(lastId, true);
                    this.setSuperseded(id, false);
                    final int[] moved = new int[existingVersions.length];
                    System.arraycopy(existingVersions, 0, moved, 0, position);
                    System.arraycopy(existingVersions, position + 1, moved, position,
                            existingVersions.length - position - 1);
                    moved[moved.length - 1] = id;
                    this.versions.put(key, moved);
                    return existing;
                }
            }
        }

        final Table snapshot = this.table;
        this.checkLimits(snapshot, length, includeDepth, expansionDepth, site);
        final int index = snapshot.allocated;
        final SourceUnit[][] chunks = this.ensureDirectoryCapacity(index >>> CHUNK_SHIFT);
        final int chunkIndex = index >>> CHUNK_SHIFT;
        SourceUnit[] chunk = chunks[chunkIndex];
        if (chunk == null) {
            chunk = new SourceUnit[CHUNK_SIZE];
            chunks[chunkIndex] = chunk;
            this.supersededBits[chunkIndex] = new long[SUPERSEDED_WORDS];
        }

        final SourceUnit unit = new SourceUnit(this, SourceId.of(index), name, resource, origin, text, length,
                parent, pendingParent, includeDepth, expansionDepth);
        chunk[index & CHUNK_MASK] = unit;
        if (existingVersions == null) {
            this.versions.put(key, new int[]{index});
        } else {
            this.setSuperseded(existingVersions[existingVersions.length - 1], true);
            final int[] appended = Arrays.copyOf(existingVersions, existingVersions.length + 1);
            appended[appended.length - 1] = index;
            this.versions.put(key, appended);
        }
        this.keys.put(index, key);
        this.liveInChunk[chunkIndex]++;
        this.totalLength += length;
        this.table = new Table(chunks, index + 1, snapshot.live + 1);
        return unit;
    }

    /**
     * Checks all source dimensions in declaration order without mutating map state.
     *
     * @param snapshot the current published counts
     * @param unitLength the proposed unit length
     * @param includeDepth the proposed include depth
     * @param expansionDepth the proposed expansion depth
     * @param site the source site associated with the addition
     * @throws SourceLimitException for the first exceeded dimension
     */
    private void checkLimits(@NotNull final Table snapshot, final int unitLength, final int includeDepth,
                             final int expansionDepth, @Nullable final Span site) {
        final long proposedUnits = (long) snapshot.live + 1L;
        if (proposedUnits > this.limits.maxUnits()) {
            throw new SourceLimitException(SourceLimit.UNITS, this.limits.maxUnits(), proposedUnits, site);
        }
        final long proposedAllocated = (long) snapshot.allocated + 1L;
        if (snapshot.allocated >= this.limits.maxAllocatedIds()) {
            throw new SourceLimitException(
                    SourceLimit.ALLOCATED_IDS, this.limits.maxAllocatedIds(), proposedAllocated, site);
        }
        if (unitLength > this.limits.maxUnitLength()) {
            throw new SourceLimitException(
                    SourceLimit.UNIT_LENGTH, this.limits.maxUnitLength(), unitLength, site);
        }
        final long proposedTotal = this.totalLength + unitLength;
        if (proposedTotal > this.limits.maxTotalLength()) {
            throw new SourceLimitException(
                    SourceLimit.TOTAL_LENGTH, this.limits.maxTotalLength(), proposedTotal, site);
        }
        if (includeDepth > this.limits.maxIncludeDepth()) {
            throw new SourceLimitException(
                    SourceLimit.INCLUDE_DEPTH, this.limits.maxIncludeDepth(), includeDepth, site);
        }
        if (expansionDepth > this.limits.maxExpansionDepth()) {
            throw new SourceLimitException(
                    SourceLimit.EXPANSION_DEPTH, this.limits.maxExpansionDepth(), expansionDepth, site);
        }
    }

    /**
     * Grows all writer directories together and returns the unit directory receiving an id.
     *
     * @param requiredChunk the chunk index that must fit
     * @return the current or newly grown unit directory
     */
    @NotNull
    private SourceUnit[][] ensureDirectoryCapacity(final int requiredChunk) {
        SourceUnit[][] chunks = this.table.chunks;
        if (requiredChunk < chunks.length) {
            return chunks;
        }
        int capacity = chunks.length;
        while (capacity <= requiredChunk) {
            capacity = Math.min(MAX_CHUNKS, capacity * 2);
        }
        chunks = Arrays.copyOf(chunks, capacity);
        this.supersededBits = Arrays.copyOf(this.supersededBits, capacity);
        this.liveInChunk = Arrays.copyOf(this.liveInChunk, capacity);
        return chunks;
    }

    /**
     * Returns the number of directory entries covering an allocated-id prefix.
     *
     * @param allocated the non-negative allocated-id count
     * @return zero for an empty map, otherwise the ceiling of {@code allocated / 1024}
     */
    private static int chunkCount(final int allocated) {
        return (int) (((long) allocated + CHUNK_MASK) >>> CHUNK_SHIFT);
    }

    /**
     * Reads a unit slot from one table snapshot without acquiring the writer lock.
     *
     * @param snapshot the volatile table snapshot
     * @param index the source-unit index
     * @return the live unit, or {@code null} for an unknown or removed id
     */
    @Nullable
    private static SourceUnit unitAt(@NotNull final Table snapshot, final int index) {
        if (index < 0 || index >= snapshot.allocated) {
            return null;
        }
        final SourceUnit[] chunk = snapshot.chunks[index >>> CHUNK_SHIFT];
        if (chunk == null || chunk.length == 0) {
            return null;
        }
        return chunk[index & CHUNK_MASK];
    }

    /**
     * Reads one superseded flag while holding the writer lock.
     *
     * @param index the allocated unit index
     * @return {@code true} when the flag is set
     */
    private boolean isSupersededIndex(final int index) {
        final long[] bits = this.supersededBits[index >>> CHUNK_SHIFT];
        return bits != null && (bits[index >>> 6 & (SUPERSEDED_WORDS - 1)]
                & 1L << (index & (Long.SIZE - 1))) != 0L;
    }

    /**
     * Changes one superseded flag while holding the writer lock.
     *
     * @param index the live unit index
     * @param value whether the version is superseded
     */
    private void setSuperseded(final int index, final boolean value) {
        final long[] bits = Objects.requireNonNull(this.supersededBits[index >>> CHUNK_SHIFT], "bits");
        final int word = index >>> 6 & (SUPERSEDED_WORDS - 1);
        final long mask = 1L << (index & (Long.SIZE - 1));
        if (value) {
            bits[word] |= mask;
        } else {
            bits[word] &= ~mask;
        }
    }

    /**
     * Reports whether any provenance reference of a unit has already been removed in the ascending sweep pass.
     *
     * @param unit the live unit being considered
     * @return {@code true} when at least one referenced source-unit slot is no longer live
     */
    private boolean referencesRemoved(@NotNull final SourceUnit unit) {
        return switch (unit.origin()) {
            case SourceOrigin.Root _ -> false;
            case SourceOrigin.Included included -> !this.isReferenceLive(included.directive());
            case SourceOrigin.Synthetic synthetic -> synthetic.cause() != null
                    && !this.isReferenceLive(synthetic.cause());
            case SourceOrigin.Expanded expanded -> this.expandedReferenceRemoved(expanded);
        };
    }

    /**
     * Checks all primary and segment references of an expanded origin during a sweep.
     *
     * @param expanded the origin to inspect
     * @return {@code true} when any referenced unit has been removed
     */
    private boolean expandedReferenceRemoved(@NotNull final SourceOrigin.Expanded expanded) {
        if (!this.isReferenceLive(expanded.callSite())) {
            return true;
        }
        if (expanded.definitionSite() != null && !this.isReferenceLive(expanded.definitionSite())) {
            return true;
        }
        final SegmentMap segments = expanded.segments();
        for (int index = 0; index < segments.size(); index++) {
            final Span origin = segments.origin(index);
            if (origin != null && !this.isReferenceLive(origin)) {
                return true;
            }
            final Span resolvedAt = segments.resolvedAt(index);
            if (resolvedAt != null && !this.isReferenceLive(resolvedAt)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tests only the source-unit slot of an already validated reference.
     *
     * @param span the provenance reference
     * @return {@code true} when its unit is currently live
     */
    private boolean isReferenceLive(@NotNull final Span span) {
        return unitAt(this.table, span.unit().index()) != null
                || this.pendingScratch.containsKey(span.unit().index());
    }

    /**
     * Clears one unit slot and all writer metadata associated with its live version.
     *
     * @param unit the unit to remove
     * @param snapshot the table whose shared directory contains the slot
     */
    private void removeUnit(@NotNull final SourceUnit unit, @NotNull final Table snapshot) {
        final int index = unit.index();
        final int chunkIndex = index >>> CHUNK_SHIFT;
        final SourceUnit[] chunk = snapshot.chunks[chunkIndex];
        chunk[index & CHUNK_MASK] = null;
        this.setSuperseded(index, false);
        this.liveInChunk[chunkIndex]--;
        this.totalLength -= unit.length();
        this.lineRemapTables.remove(index);
        final Object key = Objects.requireNonNull(this.keys.remove(index), "unit key");
        this.removeVersion(key, index);
    }

    /**
     * Removes one id from an interning key's version array without disturbing version order.
     *
     * @param key the recomputed unit key
     * @param id the id being removed
     * @throws IllegalStateException if the id is absent from the key's version index
     */
    private void removeVersion(@NotNull final Object key, final int id) {
        final int[] ids = Objects.requireNonNull(this.versions.get(key), "versions");
        int position = -1;
        for (int index = 0; index < ids.length; index++) {
            if (ids[index] == id) {
                position = index;
                break;
            }
        }
        if (position < 0) {
            throw new IllegalStateException("source unit #" + id + " is absent from its version index");
        }
        if (ids.length == 1) {
            this.versions.remove(key);
            return;
        }
        final int[] remaining = new int[ids.length - 1];
        System.arraycopy(ids, 0, remaining, 0, position);
        System.arraycopy(ids, position + 1, remaining, position, ids.length - position - 1);
        this.versions.put(key, remaining);
    }

    /**
     * Publishes one immutable directory-and-count snapshot to lock-free readers.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Table {

        /**
         * Directory of created, released and not-yet-created chunks.
         */
        @NotNull
        private final SourceUnit[][] chunks;

        /**
         * Number of ids ever allocated and exclusive upper bound for reads.
         */
        private final int allocated;

        /**
         * Number of unit slots live when the table was published.
         */
        private final int live;

        /**
         * Creates a publication snapshot over a writer-owned directory.
         *
         * @param chunks the chunk directory
         * @param allocated the allocated-id count
         * @param live the live-unit count
         */
        private Table(@NotNull final SourceUnit[][] chunks, final int allocated, final int live) {
            this.chunks = chunks;
            this.allocated = allocated;
            this.live = live;
        }
    }

    /**
     * Keys one sealed scratch unit by its reserved id so equal buffers never intern.
     *
     * @param index the permanently allocated scratch id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ScratchKey(int index) {

        /**
         * Creates a scratch key from an already reserved non-negative index.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ScratchKey {
        }
    }

    /**
     * Holds one reverse-index row before immutable arrays are published.
     *
     * @param originStart the inclusive source-origin start
     * @param originEnd the exclusive source-origin end
     * @param expansionUnit the unit containing the copied segment
     * @param segmentStart the copied segment start in that unit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MapDownRow(int originStart, int originEnd, int expansionUnit, int segmentStart) {

        /**
         * Creates a row from validated one-to-one segment data.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MapDownRow {
        }
    }

    /**
     * Stores one immutable per-origin reverse index and its covered allocation prefix.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MapDownIndex {

        /**
         * Sorted inclusive origin starts.
         */
        @NotNull
        private final int[] originStarts;

        /**
         * Exclusive origin ends corresponding to the sorted rows.
         */
        @NotNull
        private final int[] originEnds;

        /**
         * Prefix maximum of {@link #originEnds}, used to stop reverse scans.
         */
        @NotNull
        private final int[] runningMaxEnd;

        /**
         * Destination expanded-unit indices.
         */
        @NotNull
        private final int[] expansionUnits;

        /**
         * Destination segment starts.
         */
        @NotNull
        private final int[] segmentStarts;

        /**
         * Exclusive allocated-id bound scanned into these arrays.
         */
        private final int coveredUpTo;

        /**
         * Stores fully assembled immutable reverse-index arrays.
         *
         * @param originStarts sorted origin starts
         * @param originEnds corresponding origin ends
         * @param runningMaxEnd prefix maximum ends
         * @param expansionUnits destination unit indices
         * @param segmentStarts destination segment starts
         * @param coveredUpTo exclusive scanned allocation bound
         */
        private MapDownIndex(@NotNull final int[] originStarts, @NotNull final int[] originEnds,
                             @NotNull final int[] runningMaxEnd, @NotNull final int[] expansionUnits,
                             @NotNull final int[] segmentStarts, final int coveredUpTo) {
            this.originStarts = originStarts;
            this.originEnds = originEnds;
            this.runningMaxEnd = runningMaxEnd;
            this.expansionUnits = expansionUnits;
            this.segmentStarts = segmentStarts;
            this.coveredUpTo = coveredUpTo;
        }

        /**
         * Packs sorted row values and computes the running maximum end.
         *
         * @param rows rows sorted by origin start and deterministic destination order
         * @param coveredUpTo exclusive allocation bound represented by the rows
         * @return a new immutable index
         */
        @NotNull
        private static MapDownIndex from(@NotNull final List<MapDownRow> rows, final int coveredUpTo) {
            final int size = rows.size();
            final int[] starts = new int[size];
            final int[] ends = new int[size];
            final int[] maxima = new int[size];
            final int[] units = new int[size];
            final int[] segmentStarts = new int[size];
            int maximum = -1;
            for (int index = 0; index < size; index++) {
                final MapDownRow row = rows.get(index);
                starts[index] = row.originStart();
                ends[index] = row.originEnd();
                maximum = Math.max(maximum, row.originEnd());
                maxima[index] = maximum;
                units[index] = row.expansionUnit();
                segmentStarts[index] = row.segmentStart();
            }
            return new MapDownIndex(starts, ends, maxima, units, segmentStarts, coveredUpTo);
        }

        /**
         * Finds the last row whose origin start is not greater than a query start.
         *
         * @param value the query start
         * @return the matching row index, or {@code -1} when every row starts later
         */
        private int lastStartAtMost(final int value) {
            int low = 0;
            int high = this.originStarts.length;
            while (low < high) {
                final int middle = (low + high) >>> 1;
                if (this.originStarts[middle] <= value) {
                    low = middle + 1;
                } else {
                    high = middle;
                }
            }
            return low - 1;
        }
    }

    /**
     * Retains one unit's output and segment cursor on the iterative materialization stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MaterializationFrame {

        /**
         * Deferred unit currently being assembled.
         */
        @NotNull
        private final SourceUnit unit;

        /**
         * Output characters completed before {@link #segment}.
         */
        @NotNull
        private final StringBuilder output;

        /**
         * Next segment to append.
         */
        private int segment;

        /**
         * Creates a frame with capacity equal to the unit's known length.
         *
         * @param unit the deferred virtual unit
         */
        private MaterializationFrame(@NotNull final SourceUnit unit) {
            this.unit = unit;
            this.output = new StringBuilder(unit.length());
        }
    }

    /**
     * Interns roots by explicit or derived resource identity.
     *
     * @param resource the non-null interning identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RootKey(@NotNull ResourceId resource) {

        /**
         * Creates a root key from an already validated resource.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private RootKey {
        }
    }

    /**
     * Interns one included resource occurrence by parent, directive start and identity.
     *
     * @param parent the parent unit index
     * @param directiveStart the include directive's start offset
     * @param resource the included resource identity
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record IncludedKey(int parent, int directiveStart, @NotNull ResourceId resource) {

        /**
         * Creates an include key from map-validated data.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private IncludedKey {
        }
    }

    /**
     * Interns expanded units by their sites and expansion semantics.
     *
     * @param callSite the invocation span
     * @param name the expansion display name
     * @param kind the expansion kind
     * @param definitionSite the optional definition span
     * @param hygiene the hygiene mode
     * @param layout the text layout
     * @param detail the provenance detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExpandedKey(@NotNull Span callSite, @NotNull String name, @NotNull ExpansionKind kind,
                               @Nullable Span definitionSite, @NotNull HygieneMode hygiene,
                               @NotNull ExpansionLayout layout, @NotNull ProvenanceDetail detail) {

        /**
         * Creates an expansion key from an already validated origin.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ExpandedKey {
        }
    }

    /**
     * Interns synthetic units by their optional cause and description.
     *
     * @param cause the optional source cause
     * @param description the synthetic-text description
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SyntheticKey(@Nullable Span cause, @NotNull String description) {

        /**
         * Creates a synthetic key from validated addition arguments.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private SyntheticKey {
        }
    }

    /**
     * Collects rejected root ids without allocating one boxed object per root.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class IntBuffer {

        /**
         * Ascending ids collected during predicate evaluation.
         */
        @NotNull
        private int[] values = new int[16];

        /**
         * Number of initialized entries in {@link #values}.
         */
        private int size;

        /**
         * Next collected id considered by the ascending removal pass.
         */
        private int readIndex;

        /**
         * Creates an empty rejection buffer.
         */
        private IntBuffer() {
        }

        /**
         * Appends one id observed after every existing entry.
         *
         * @param value the next ascending rejected root id
         */
        private void add(final int value) {
            if (this.size == this.values.length) {
                this.values = Arrays.copyOf(this.values, this.values.length * 2);
            }
            this.values[this.size++] = value;
        }

        /**
         * Consumes the next rejected id when it matches the ascending sweep position.
         *
         * @param value the current source-unit id
         * @return {@code true} when the current id was rejected
         */
        private boolean take(final int value) {
            if (this.readIndex < this.size && this.values[this.readIndex] == value) {
                this.readIndex++;
                return true;
            }
            return false;
        }
    }
}

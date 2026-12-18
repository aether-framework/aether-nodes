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

package de.splatgames.aether.nodes.kit.config;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.internal.ValueText;
import de.splatgames.aether.nodes.kit.config.merge.MergeOutcome;
import de.splatgames.aether.nodes.kit.config.merge.MergePolicy;
import de.splatgames.aether.nodes.kit.config.merge.MergeStrategy;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.DeferredValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.kit.config.value.UnknownValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Performs one bounded, iterative layered-configuration resolution.
 *
 * <p>All mutable state belongs to one call. Flat-record indexes break order-key ties for entries originating in the
 * same table definition. First surviving appearances derived from those indexes order result table reconstruction.
 * Deferred lookups may complete later leaves early, but each entry remains attached to its first-appearance slot so the
 * final result keeps first-definition order.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConfigResolver {

    /**
     * Number of flat records or leaves between cancellation polls.
     */
    private static final long POLL_INTERVAL = 256;

    /**
     * Immutable configuration being resolved.
     */
    @NotNull
    private final LayeredConfig config;

    /**
     * Active merge policy and limits.
     */
    @NotNull
    private final ResolveOptions options;

    /**
     * Child collector dedicated to this resolution.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Cooperative cancellation signal.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Resolution-scoped deferred-value forcing state shared with the active merge context.
     */
    @NotNull
    final ForcingEngine forcing;

    /**
     * Clear records indexed by normalized prefix.
     */
    @NotNull
    private final PathTrie<FlatRecord> clears = new PathTrie<>();

    /**
     * Policy overrides indexed by normalized prefix.
     */
    @NotNull
    private final PathTrie<MergeStrategy> policies = new PathTrie<>();

    /**
     * Leaf slots by normalized path for flatten-time reuse.
     */
    @NotNull
    private final Map<ConfigPath, LeafSlot> slotsByPath = new HashMap<>();

    /**
     * Leaf slots in first-definition order.
     */
    @NotNull
    private final List<LeafSlot> slots = new ArrayList<>();

    /**
     * Table markers in flat-record order before clear filtering.
     */
    @NotNull
    private final List<FlatRecord> markers = new ArrayList<>();

    /**
     * Surviving table markers in their original flattening order.
     */
    @NotNull
    private final List<FlatRecord> survivingMarkers = new ArrayList<>();

    /**
     * Substituted values for definitions rejected by value-nesting limits.
     */
    @NotNull
    private final IdentityHashMap<Definition, ConfigValue> effectiveValues = new IdentityHashMap<>();

    /**
     * Rebuilt table lookups, including remembered absence.
     */
    @NotNull
    private final Map<ConfigPath, Optional<TableValue>> lookupTables = new HashMap<>();

    /**
     * Table snapshots that observed a leaf before its completion and must be invalidated by an ancestor completion.
     */
    @NotNull
    private final Map<ConfigPath, Boolean> transientLookupTables = new HashMap<>();

    /**
     * Leaf-subtree index built on the first table lookup.
     */
    @Nullable
    private PathTrie<LeafSlot> lookupLeaves;

    /**
     * Surviving-marker subtree index built on the first table lookup.
     */
    @Nullable
    private PathTrie<List<FlatRecord>> lookupMarkers;

    /**
     * Cached first surviving appearances used by rebuilt lookup tables.
     */
    @Nullable
    private Map<ConfigPath, Long> lookupAppearances;

    /**
     * Clears for candidate paths with no surviving value.
     */
    @NotNull
    private final Map<ConfigPath, Definition> clearedLeaves = new LinkedHashMap<>();

    /**
     * Next flat-record index.
     */
    private long flatIndex;

    /**
     * Flattening-work threshold at which cancellation is polled.
     */
    private long nextFlattenPoll;

    /**
     * Flattening items inspected, including records skipped for excessive path depth.
     */
    private long flattenWork;

    /**
     * Whether any definition was omitted by a count limit.
     */
    private boolean limitExceeded;

    /**
     * Whether flattening, clear filtering, and shape analysis completed.
     */
    private boolean flattenComplete;

    /**
     * Creates empty per-call state.
     *
     * @param config the immutable input configuration
     * @param options the active options
     * @param diagnostics the child collector
     * @param cancellation the cancellation signal
     */
    ConfigResolver(@NotNull final LayeredConfig config,
            @NotNull final ResolveOptions options,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Cancellation cancellation
    ) {
        this.config = config;
        this.options = options;
        this.diagnostics = diagnostics;
        this.cancellation = cancellation;
        this.forcing = new ForcingEngine(this, diagnostics, cancellation, options.limits());
    }

    /**
     * Executes every resolution phase and snapshots accepted diagnostics.
     *
     * @return the completed or definition-limited result
     */
    @NotNull
    ConfigResolution resolve() {
        this.cancellation.checkCancelled();
        final List<Definition> used = this.selectDefinitions();
        this.normalizePolicy();
        this.flatten(used);
        this.applyClears();
        this.checkShapes();
        this.flattenComplete = true;
        this.resolveLeaves();
        final ConfigResolution.Completion completion = this.limitExceeded
                ? ConfigResolution.Completion.LIMIT_EXCEEDED
                : ConfigResolution.Completion.COMPLETE;
        return new ConfigResolution(this.buildConfig(), this.diagnostics.snapshot(), completion);
    }

    /**
     * Builds the partial result after cancellation interrupted any phase.
     *
     * @return a cancelled result containing only completed leaves
     */
    @NotNull
    ConfigResolution cancelled() {
        final ResolvedConfig partial = this.flattenComplete
                ? this.buildConfig()
                : new ResolvedConfig(this.config.normalizer(), List.of(), List.of(), Map.of(), Map.of());
        return new ConfigResolution(
                partial,
                this.diagnostics.snapshot(),
                ConfigResolution.Completion.CANCELLED);
    }

    /**
     * Returns a candidate's current effective value.
     *
     * <p>Value-nesting substitutions are applied without starting deferred user code.
     *
     * @param definition the candidate definition
     * @return a nesting-limit substitution or the definition's opaque value
     */
    @NotNull
    ConfigValue effectiveValue(@NotNull final Definition definition) {
        final ConfigValue substituted = this.effectiveValues.get(definition);
        return substituted == null ? definition.value() : substituted;
    }

    /**
     * Describes a definition without starting deferred user code.
     *
     * @param definition the definition to describe
     * @return text for its memoized forced value, nesting substitution, or opaque value
     */
    @NotNull
    String describe(@NotNull final Definition definition) {
        final ConfigValue forced = this.forcing.forcedOrNull(definition);
        return ValueText.describe(forced == null ? this.effectiveValue(definition) : forced);
    }

    /**
     * Normalizes and resolves a path for one active deferred computation.
     *
     * @param requested the caller-supplied path
     * @return the forced leaf value, or {@code null} when no leaf exists
     * @throws NullPointerException if {@code requested} is {@code null}
     */
    @Nullable
    ConfigValue lookupForced(@NotNull final ConfigPath requested) {
        final ConfigPath path = this.config.normalizer().normalizePath(Objects.requireNonNull(requested, "requested"));
        if (path.depth() > this.options.limits().maxPathDepth()) {
            return null;
        }
        final LeafSlot slot = this.slotsByPath.get(path);
        if (slot != null && !slot.survivors().isEmpty()) {
            final ConfigValue value = this.leafValue(slot);
            if (value != null) {
                return value;
            }
        }
        return this.lookupTable(path);
    }

    /**
     * Returns one slot's forced value without normalizing its already normalized path.
     *
     * <p>A deferred force reached after unforced completion retains its failure or cancellation on the slot, so a
     * caught lookup cannot run the definition again or let ordinary resolution overlook the interruption.
     *
     * @param slot the slot whose survivor outcome is needed
     * @return the forced value, or {@code null} when the strategy omitted the leaf
     * @throws RuntimeException if a retained or newly forced computation fails or is cancelled
     */
    @Nullable
    private ConfigValue leafValue(@NotNull final LeafSlot slot) {
        if (slot.state() == LeafState.FAILED) {
            throw slot.failure();
        }
        if (slot.state() == LeafState.CANCELLED) {
            throw CancelledException.shared();
        }
        if (slot.state() == LeafState.MERGING) {
            return this.forcing.reportLeafCycle(slot.path());
        }
        if (slot.state() == LeafState.NEW) {
            this.ensureDone(slot);
        }
        final MergeOutcome outcome = slot.outcome();
        if (outcome == null || outcome.isAbsent()) {
            return null;
        }
        try {
            final Definition winner = Objects.requireNonNull(outcome.winner());
            if (outcome.kind() == null) {
                return this.forcing.force(winner, slot.path());
            }
            final ConfigValue value = Objects.requireNonNull(outcome.value());
            if ((outcome.kind() == ConfigProvenance.Kind.ACCUMULATED
                    || outcome.kind() == ConfigProvenance.Kind.UNIFIED)
                    && value instanceof final DeferredValue deferred) {
                return this.forcing.forceMerged(slot, slot.path(), winner, deferred);
            }
            return value;
        } catch (final CancelledException cancelled) {
            slot.state(LeafState.CANCELLED);
            throw cancelled;
        } catch (final RuntimeException | Error failure) {
            slot.failure(failure);
            slot.state(LeafState.FAILED);
            throw failure;
        }
    }

    /**
     * Rebuilds a table from every surviving leaf and marker below a normalized prefix.
     *
     * @param prefix the normalized table prefix
     * @return the memoized table, or {@code null} when no surviving descendant exists
     */
    @Nullable
    private TableValue lookupTable(@NotNull final ConfigPath prefix) {
        final Optional<TableValue> cached = this.lookupTables.get(prefix);
        if (cached != null) {
            return cached.orElse(null);
        }
        this.initializeLookupIndexes();
        final PathTrie<LeafSlot> leafIndex = Objects.requireNonNull(this.lookupLeaves);
        final PathTrie<List<FlatRecord>> markerIndex = Objects.requireNonNull(this.lookupMarkers);
        final List<LeafSlot> selectedLeaves = new ArrayList<>();
        final List<FlatRecord> selectedMarkers = new ArrayList<>();

        long visited = 0;
        long nextPoll = 0;
        final PathTrie.Node<LeafSlot> leafRoot = leafIndex.find(prefix);
        if (leafRoot != null) {
            final Deque<PathTrie.Node<LeafSlot>> pending = new ArrayDeque<>();
            pending.push(leafRoot);
            while (!pending.isEmpty()) {
                if (visited >= nextPoll) {
                    this.cancellation.checkCancelled();
                    nextPoll += POLL_INTERVAL;
                }
                final PathTrie.Node<LeafSlot> node = pending.pop();
                if (node.value() != null) {
                    selectedLeaves.add(node.value());
                }
                for (final PathTrie.Node<LeafSlot> child : node.children().values()) {
                    pending.push(child);
                }
                visited++;
            }
        }
        final PathTrie.Node<List<FlatRecord>> markerRoot = markerIndex.find(prefix);
        if (markerRoot != null) {
            final Deque<PathTrie.Node<List<FlatRecord>>> pending = new ArrayDeque<>();
            pending.push(markerRoot);
            while (!pending.isEmpty()) {
                if (visited >= nextPoll) {
                    this.cancellation.checkCancelled();
                    nextPoll += POLL_INTERVAL;
                }
                final PathTrie.Node<List<FlatRecord>> node = pending.pop();
                if (node.value() != null) {
                    selectedMarkers.addAll(node.value());
                }
                for (final PathTrie.Node<List<FlatRecord>> child : node.children().values()) {
                    pending.push(child);
                }
                visited++;
            }
        }
        if (selectedLeaves.isEmpty() && selectedMarkers.isEmpty()) {
            this.lookupTables.put(prefix, Optional.empty());
            return null;
        }

        selectedLeaves.sort(Comparator.comparingInt(LeafSlot::slotIndex));
        selectedMarkers.sort(Comparator.comparingLong(FlatRecord::flatIndex));
        final List<ResolvedEntry> entries = new ArrayList<>(selectedLeaves.size());
        final List<Definition> markers = new ArrayList<>(selectedMarkers.size());
        final Map<ConfigPath, Long> appearances = new LinkedHashMap<>();
        boolean transientSnapshot = false;
        for (final LeafSlot slot : selectedLeaves) {
            transientSnapshot |= slot.state() == LeafState.MERGING || slot.state() == LeafState.MERGED;
            final ConfigValue value = this.leafValue(slot);
            if (value != null) {
                entries.add(new ResolvedEntry(slot.path(), value, this.lookupProvenance(slot)));
                appearances.put(slot.path(), slot.firstSurvivingAppearance());
            }
        }
        for (final FlatRecord marker : selectedMarkers) {
            markers.add(marker.definition());
            appearances.merge(marker.definition().path(), marker.flatIndex(), Math::min);
        }
        final ResolvedConfig rebuilt = new ResolvedConfig(
                this.config.normalizer(),
                entries,
                markers,
                Map.of(),
                appearances);
        final TableValue table = rebuilt.tableNormalized(prefix);
        this.lookupTables.put(prefix, Optional.ofNullable(table));
        if (transientSnapshot) {
            this.transientLookupTables.put(prefix, Boolean.TRUE);
        }
        return table;
    }

    /**
     * Builds subtree indexes and first-appearance data once for all table lookups in the resolution.
     */
    private void initializeLookupIndexes() {
        if (this.lookupLeaves != null) {
            return;
        }
        final PathTrie<LeafSlot> leaves = new PathTrie<>();
        final PathTrie<List<FlatRecord>> markers = new PathTrie<>();
        long visited = 0;
        long nextPoll = 0;
        for (final LeafSlot slot : this.slots) {
            if (visited >= nextPoll) {
                this.cancellation.checkCancelled();
                nextPoll += POLL_INTERVAL;
            }
            if (!slot.survivors().isEmpty()) {
                leaves.node(slot.path()).value(slot);
            }
            visited++;
        }
        for (final FlatRecord marker : this.survivingMarkers) {
            if (visited >= nextPoll) {
                this.cancellation.checkCancelled();
                nextPoll += POLL_INTERVAL;
            }
            final PathTrie.Node<List<FlatRecord>> node = markers.node(marker.definition().path());
            List<FlatRecord> records = node.value();
            if (records == null) {
                records = new ArrayList<>();
                node.value(records);
            }
            records.add(marker);
            visited++;
        }
        this.lookupLeaves = leaves;
        this.lookupMarkers = markers;
        this.lookupAppearances = this.survivingAppearances();
    }

    /**
     * Returns provenance suitable for a temporary entry in a rebuilt table.
     *
     * <p>A slot whose strategy is still running has no outcome yet. Its temporary provenance is not exposed by the
     * table value, but it must identify a valid surviving winner so {@link ResolvedConfig} can build the table
     * deterministically.
     *
     * @param slot the selected leaf
     * @return retained or temporary provenance
     */
    @SuppressWarnings("ReferenceEquality")
    @NotNull
    private ConfigProvenance lookupProvenance(@NotNull final LeafSlot slot) {
        if (slot.entry() != null) {
            return slot.entry().provenance();
        }
        if (slot.outcome() != null) {
            final ResolvedEntry completed = this.complete(slot, slot.outcome());
            if (completed != null) {
                return completed.provenance();
            }
        }
        final Definition winner = slot.greatestSurvivor().definition();
        final List<Definition> overridden = new ArrayList<>();
        for (int index = slot.survivors().size() - 1; index >= 0; index--) {
            final Definition candidate = slot.survivors().get(index).definition();
            if (candidate != winner) {
                overridden.add(candidate);
            }
        }
        final ConfigProvenance.Kind kind = slot.survivors().size() == 1
                ? ConfigProvenance.Kind.SINGLE
                : ConfigProvenance.Kind.OVERRIDDEN;
        final Definition clear = slot.clearedBy() == null ? null : slot.clearedBy().definition();
        return new ConfigProvenance(kind, winner, List.of(winner), overridden, clear);
    }

    /**
     * Applies definition-count limits and emits the first diagnostic of the resolution when needed.
     *
     * @return the retained prefix selected for flattening
     */
    @NotNull
    private List<Definition> selectDefinitions() {
        final List<Definition> definitions = this.config.definitions();
        final int usedCount = Math.min(definitions.size(), this.options.limits().maxDefinitions());
        final boolean optionsCut = usedCount < definitions.size();
        if (this.config.droppedCount() != 0 || optionsCut) {
            this.limitExceeded = true;
            final Definition firstUnused = this.config.firstDropped() != null
                    ? this.config.firstDropped()
                    : definitions.get(usedCount);
            final int reportedLimit = this.config.firstDropped() != null
                    ? this.config.firstDroppedLimit()
                    : this.options.limits().maxDefinitions();
            this.diagnostics.error(
                    KitConfigCodes.TOO_MANY_DEFINITIONS,
                    siteAnchor(Objects.requireNonNull(firstUnused)),
                    Arg.number("limit", reportedLimit));
        }
        return definitions.subList(0, usedCount);
    }

    /**
     * Normalizes policy prefixes in declaration order so later normalized duplicates replace earlier ones.
     */
    private void normalizePolicy() {
        final MergePolicy policy = this.options.mergePolicy().normalized(this.config.normalizer(), this.cancellation);
        long index = 0;
        long nextPoll = 0;
        for (final Map.Entry<ConfigPath, MergeStrategy> entry : policy.overrides().entrySet()) {
            if (index >= nextPoll) {
                this.cancellation.checkCancelled();
                nextPoll += POLL_INTERVAL;
            }
            this.policies.put(entry.getKey(), entry.getValue());
            index++;
        }
    }

    /**
     * Flattens selected definitions into clear, marker, and leaf records without recursion.
     *
     * @param definitions the count-limited definition prefix
     */
    private void flatten(@NotNull final List<Definition> definitions) {
        for (final Definition definition : definitions) {
            this.pollFlattenWork();
            if (definition.path().depth() > this.options.limits().maxPathDepth()) {
                this.reportNested(
                        definition.path(),
                        this.options.limits().maxPathDepth(),
                        keyAnchor(definition));
                continue;
            }
            if (definition.operation() == Operation.CLEAR) {
                this.addClear(definition);
            } else if (definition.value() instanceof final TableValue table) {
                if (definition.operation() == Operation.APPEND) {
                    this.diagnostics.error(
                            KitConfigCodes.CANNOT_APPEND,
                            valueAnchor(definition),
                            Arg.code("path", definition.path().toString()),
                            Arg.text("reason", "the appended value is a table"));
                } else {
                    this.flattenTable(definition, table);
                }
            } else {
                this.addLeaf(definition);
            }
        }
    }

    /**
     * Flattens one set table with an explicit iterator stack.
     *
     * @param definition the top-level set definition
     * @param table the table value
     */
    private void flattenTable(@NotNull final Definition definition, @NotNull final TableValue table) {
        this.addMarker(definition);
        final Deque<TableFrame> stack = new ArrayDeque<>();
        stack.push(new TableFrame(definition, table));
        boolean depthReported = false;
        while (!stack.isEmpty()) {
            final TableFrame frame = stack.peek();
            if (!frame.hasNext()) {
                stack.pop();
                continue;
            }
            final TableValue.Entry entry = frame.next();
            this.pollFlattenWork();
            final ConfigPath keyPath = this.config.normalizer().normalizePath(ConfigPath.of(entry.key()));
            final String normalizedKey = keyPath.last();
            final ConfigPath spelledChild = frame.parent().spelledPath().child(entry.key());
            final ConfigPath normalizedChild = frame.parent().path().child(normalizedKey);
            if (normalizedChild.depth() > this.options.limits().maxPathDepth()) {
                if (!depthReported) {
                    this.reportNested(
                            normalizedChild,
                            this.options.limits().maxPathDepth(),
                            entry.keySite() == null ? keyAnchor(frame.parent()) : entry.keySite());
                    depthReported = true;
                }
                continue;
            }
            final Definition child = Definition.builder(spelledChild, entry.value())
                    .operation(Operation.SET)
                    .layer(frame.parent().layer())
                    .priority(frame.parent().priority())
                    .site(frame.parent().site())
                    .keySite(entry.keySite() == null ? frame.parent().keySite() : entry.keySite())
                    .valueSite(entry.valueSite() == null ? frame.parent().valueSite() : entry.valueSite())
                    .description(frame.parent().description())
                    .build()
                    .sequenced(normalizedChild, frame.parent().sequence());
            if (entry.value() instanceof final TableValue nested) {
                this.addMarker(child);
                stack.push(new TableFrame(child, nested));
            } else {
                this.addLeaf(child);
            }
        }
    }

    /**
     * Adds one clear record and keeps the greatest clear at its exact prefix.
     *
     * @param definition the clear definition
     */
    private void addClear(@NotNull final Definition definition) {
        final FlatRecord record = this.newRecord(definition);
        final FlatRecord previous = this.clears.put(definition.path(), record);
        if (previous != null && previous.compareTo(record) > 0) {
            this.clears.put(definition.path(), previous);
        }
    }

    /**
     * Adds one surviving-table candidate before clear filtering.
     *
     * @param definition the table marker definition
     */
    private void addMarker(@NotNull final Definition definition) {
        final FlatRecord record = this.newRecord(definition);
        this.markers.add(record);
    }

    /**
     * Adds one leaf candidate and substitutes a poisoned value when its container nesting exceeds the limit.
     *
     * @param definition the leaf definition
     */
    private void addLeaf(@NotNull final Definition definition) {
        final FlatRecord record = this.newRecord(definition);
        LeafSlot slot = this.slotsByPath.get(definition.path());
        if (slot == null) {
            slot = new LeafSlot(definition.path(), this.slots.size());
            this.slotsByPath.put(definition.path(), slot);
            this.slots.add(slot);
        }
        slot.candidates().add(record);
        if (this.exceedsValueNesting(definition.value())) {
            final ErrorReported proof = this.reportNested(
                    definition.path(),
                    this.options.limits().maxValueNesting(),
                    valueAnchor(definition));
            this.effectiveValues.put(definition, UnknownValue.poisoned(proof));
        }
    }

    /**
     * Creates a flat record and assigns its deterministic tie-breaking index.
     *
     * @param definition the flattened definition
     * @return the new indexed record
     */
    @NotNull
    private FlatRecord newRecord(@NotNull final Definition definition) {
        final FlatRecord record = new FlatRecord(definition, this.flatIndex);
        this.flatIndex++;
        return record;
    }

    /**
     * Measures list and table nesting inside one leaf value iteratively.
     *
     * @param value the leaf value
     * @return {@code true} as soon as container depth exceeds the active limit
     */
    boolean exceedsValueNesting(@NotNull final ConfigValue value) {
        if (!(value instanceof ListValue) && !(value instanceof TableValue)) {
            return false;
        }
        final Deque<ValueDepth> pending = new ArrayDeque<>();
        pending.push(new ValueDepth(value, 1));
        long visited = 0;
        long nextPoll = POLL_INTERVAL;
        while (!pending.isEmpty()) {
            final ValueDepth current = pending.pop();
            if (current.depth() > this.options.limits().maxValueNesting()) {
                return true;
            }
            visited++;
            if (visited >= nextPoll) {
                this.cancellation.checkCancelled();
                nextPoll += POLL_INTERVAL;
            }
            if (current.value() instanceof final ListValue list) {
                for (final ListValue.Element element : list.elements()) {
                    if (element.value() instanceof ListValue || element.value() instanceof TableValue) {
                        pending.push(new ValueDepth(element.value(), current.depth() + 1));
                    }
                }
            } else if (current.value() instanceof final TableValue table) {
                for (final TableValue.Entry entry : table.entries()) {
                    if (entry.value() instanceof ListValue || entry.value() instanceof TableValue) {
                        pending.push(new ValueDepth(entry.value(), current.depth() + 1));
                    }
                }
            }
        }
        return false;
    }

    /**
     * Filters every leaf candidate and marker through the greatest applicable ordered clear.
     */
    private void applyClears() {
        int index = 0;
        for (final LeafSlot slot : this.slots) {
            this.pollLeafWork(index);
            slot.candidates().sort(FlatRecord::compareTo);
            final FlatRecord clear = this.greatestClear(slot.path());
            boolean removed = false;
            for (final FlatRecord candidate : slot.candidates()) {
                if (clear == null || candidate.compareTo(clear) > 0) {
                    slot.survivors().add(candidate);
                } else {
                    removed = true;
                }
            }
            if (removed) {
                slot.clearedBy(clear);
                if (slot.survivors().isEmpty()) {
                    this.clearedLeaves.put(slot.path(), Objects.requireNonNull(clear).definition());
                }
            }
            index++;
        }
        index = 0;
        for (final FlatRecord marker : this.markers) {
            this.pollLeafWork(index);
            final FlatRecord clear = this.greatestClear(marker.definition().path());
            if (clear == null || marker.compareTo(clear) > 0) {
                this.survivingMarkers.add(marker);
            }
            index++;
        }
    }

    /**
     * Finds the greatest ordered clear at a path or any ancestor.
     *
     * @param path the normalized path
     * @return the greatest applicable clear, or {@code null}
     */
    @Nullable
    private FlatRecord greatestClear(@NotNull final ConfigPath path) {
        FlatRecord greatest = null;
        for (final FlatRecord clear : this.clears.valuesOnPath(path)) {
            if (greatest == null || clear.compareTo(greatest) > 0) {
                greatest = clear;
            }
        }
        return greatest;
    }

    /**
     * Detects every surviving scalar whose node is also represented by a table marker or descendant.
     */
    private void checkShapes() {
        final PathTrie<ShapeData> trie = new PathTrie<>();
        int shapeIndex = 0;
        for (final LeafSlot slot : this.slots) {
            this.pollLeafWork(shapeIndex);
            if (!slot.survivors().isEmpty()) {
                final PathTrie.Node<ShapeData> node = trie.node(slot.path());
                final ShapeData data = data(node);
                data.leaf(slot);
            }
            shapeIndex++;
        }
        shapeIndex = 0;
        for (final FlatRecord marker : this.survivingMarkers) {
            this.pollLeafWork(shapeIndex);
            final PathTrie.Node<ShapeData> node = trie.node(marker.definition().path());
            final ShapeData data = data(node);
            if (data.marker() == null || marker.compareTo(data.marker()) > 0) {
                data.marker(marker);
            }
            shapeIndex++;
        }
        int postOrderIndex = 0;
        for (final PathTrie.Node<ShapeData> node : trie.postOrder(this.cancellation)) {
            this.pollLeafWork(postOrderIndex);
            final ShapeData current = data(node);
            FlatRecord tableSide = current.marker();
            FlatRecord subtree = current.marker();
            for (final PathTrie.Node<ShapeData> child : node.children().values()) {
                final ShapeData childData = data(child);
                tableSide = later(tableSide, childData.greatestSubtree());
                subtree = later(subtree, childData.greatestSubtree());
            }
            if (current.leaf() != null) {
                subtree = later(subtree, current.leaf().greatestSurvivor());
            }
            current.greatestTableSide(tableSide);
            current.greatestSubtree(subtree);
            postOrderIndex++;
        }
        int index = 0;
        for (final LeafSlot slot : this.slots) {
            this.pollLeafWork(index);
            if (!slot.survivors().isEmpty()) {
                final PathTrie.Node<ShapeData> node = trie.find(slot.path());
                final FlatRecord tableSide = Objects.requireNonNull(node).value().greatestTableSide();
                if (tableSide != null) {
                    slot.forcedOutcome(this.reportShapeConflict(slot, tableSide));
                }
            }
            index++;
        }
    }

    /**
     * Reports one scalar/table conflict and returns its poisoned outcome.
     *
     * @param slot the scalar leaf
     * @param tableSide the greatest marker or descendant record
     * @return a conflict outcome for the scalar leaf
     */
    @SuppressWarnings("CheckReturnValue")
    @NotNull
    private MergeOutcome reportShapeConflict(@NotNull final LeafSlot slot, @NotNull final FlatRecord tableSide) {
        final FlatRecord scalar = slot.greatestSurvivor();
        final boolean scalarPrimary = scalar.compareTo(tableSide) >= 0;
        final Definition primaryDefinition = scalarPrimary ? scalar.definition() : tableSide.definition();
        final Definition supportingDefinition = scalarPrimary ? tableSide.definition() : scalar.definition();
        final String primaryText = scalarPrimary
                ? "set to " + this.describe(scalar.definition()) + " here"
                : "used as a table here";
        final String supportingText = scalarPrimary
                ? "used as a table here"
                : "set to " + this.describe(scalar.definition()) + " here";
        final Span primary = keyAnchor(primaryDefinition);
        final Span supporting = keyAnchor(supportingDefinition);
        final DiagnosticBuilder builder = this.diagnostics.build(
                KitConfigCodes.VALUE_AND_TABLE,
                primary,
                KitConfigCodes.VALUE_AND_TABLE.template().bind(Arg.code("path", slot.path().toString())));
        if (primary == null) {
            builder.note(primaryText);
        } else {
            builder.primaryLabel(primaryText);
        }
        addSupporting(builder, primary, supporting, supportingText);
        builder.help("clear or replace `" + slot.path() + "` first");
        final ErrorReported proof = builder.emitError();
        return MergeOutcome.conflict(proof, definitions(slot.survivors()));
    }

    /**
     * Resolves leaves in first-definition order and polls before indexes divisible by 256.
     *
     * <p>After the ordered pass, terminal states retained by a lookup of an already completed earlier leaf propagate
     * even when the deferred caller caught its immediate exception.
     */
    private void resolveLeaves() {
        long nextPoll = 0;
        for (int index = 0; index < this.slots.size(); index++) {
            if (index >= nextPoll) {
                this.cancellation.checkCancelled();
                nextPoll += POLL_INTERVAL;
            }
            final LeafSlot slot = this.slots.get(index);
            if (slot.state() != LeafState.DONE) {
                this.ensureDone(slot);
            }
        }
        this.propagateRetainedLookupState();
    }

    /**
     * Propagates terminal states retained after their slots passed the ordered completion loop.
     *
     * @throws RuntimeException if a caught lookup failure or cancellation must abort the resolution
     */
    private void propagateRetainedLookupState() {
        for (final LeafSlot slot : this.slots) {
            if (slot.state() == LeafState.FAILED) {
                throw slot.failure();
            }
            if (slot.state() == LeafState.CANCELLED) {
                throw CancelledException.shared();
            }
        }
    }

    /**
     * Merges and completes one leaf, retaining the result on its first-appearance slot.
     *
     * <p>Lookups may complete a later slot before the outer loop reaches it. Keeping the entry on the slot lets final
     * collection preserve first-definition order.
     *
     * @param slot the leaf to complete
     * @throws IllegalStateException if ordinary resolution re-enters a running merge
     */
    private void ensureDone(@NotNull final LeafSlot slot) {
        if (slot.state() == LeafState.DONE) {
            return;
        }
        if (slot.state() == LeafState.FAILED) {
            throw slot.failure();
        }
        if (slot.state() == LeafState.CANCELLED) {
            throw CancelledException.shared();
        }
        if (slot.state() == LeafState.MERGING) {
            throw new IllegalStateException("resolution re-entered merge at " + slot.path());
        }
        if (slot.survivors().isEmpty()) {
            slot.state(LeafState.DONE);
            return;
        }

        slot.state(LeafState.MERGING);
        try {
            final MergeOutcome outcome;
            if (slot.forcedOutcome() != null) {
                outcome = slot.forcedOutcome();
            } else {
                final List<Definition> candidates = definitions(slot.survivors());
                final LeafMergeContext context = new LeafMergeContext(
                        this, slot.path(), candidates, this.diagnostics, this.options.limits());
                try {
                    final MergeStrategy override = this.policies.longestPrefix(slot.path());
                    final MergeStrategy strategy = override == null
                            ? this.options.mergePolicy().defaultStrategy()
                            : override;
                    outcome = Objects.requireNonNull(
                            strategy.merge(context),
                            "merge strategy returned null at " + slot.path());
                } finally {
                    context.close();
                }
            }
            slot.outcome(outcome);
            slot.state(LeafState.MERGED);
            slot.entry(this.complete(slot, outcome));
            slot.state(LeafState.DONE);
            this.invalidateLookupTables(slot.path());
        } catch (final CancelledException cancelled) {
            slot.state(LeafState.CANCELLED);
            throw cancelled;
        } catch (final RuntimeException | Error failure) {
            slot.failure(failure);
            slot.state(LeafState.FAILED);
            throw failure;
        }
    }

    /**
     * Removes only transient rebuilt table snapshots on the completed leaf's ancestor path.
     *
     * <p>A cycle lookup can rebuild and cache an ancestor table with a temporary poisoned value for the active leaf. If
     * the strategy subsequently resolves that leaf from another candidate, later lookups must rebuild the ancestor from
     * the final outcome. Stable and absent snapshots need no invalidation, so cache maintenance is bounded by path
     * depth rather than the number of cached lookups.
     *
     * @param completedPath the path whose final entry is now available
     */
    private void invalidateLookupTables(@NotNull final ConfigPath completedPath) {
        ConfigPath prefix = completedPath;
        while (prefix != null) {
            if (this.transientLookupTables.remove(prefix) != null) {
                this.lookupTables.remove(prefix);
            }
            prefix = prefix.parent();
        }
    }

    /**
     * Validates and materializes one strategy outcome against the leaf's candidate identities.
     *
     * @param slot the active leaf slot
     * @param outcome the strategy outcome
     * @return a resolved entry, or {@code null} for absence
     * @throws IllegalStateException if the outcome violates the strategy contract
     */
    @SuppressWarnings("ReferenceEquality")
    @Nullable
    private ResolvedEntry complete(@NotNull final LeafSlot slot, @NotNull final MergeOutcome outcome) {
        if (outcome.isAbsent()) {
            return null;
        }
        final IdentityHashMap<Definition, FlatRecord> records = new IdentityHashMap<>();
        for (final FlatRecord record : slot.survivors()) {
            records.put(record.definition(), record);
        }
        final Definition winner = outcome.winner();
        if (winner == null || !records.containsKey(winner)) {
            throw this.invalidOutcome(slot, "a winner that is not a candidate");
        }

        final ConfigValue value;
        final ConfigProvenance.Kind kind;
        final List<Definition> contributors;
        final List<Definition> overridden;
        if (outcome.kind() == null) {
            value = this.options.forceDeferred()
                    ? this.forcing.force(winner, slot.path())
                    : this.effectiveValue(winner);
            contributors = new ArrayList<>();
            contributors.add(winner);
            overridden = new ArrayList<>();
            for (final FlatRecord record : slot.survivors()) {
                if (record.definition() != winner) {
                    overridden.add(record.definition());
                }
            }
            overridden.sort((left, right) -> records.get(right).compareTo(records.get(left)));
            kind = slot.survivors().size() == 1
                    ? ConfigProvenance.Kind.SINGLE
                    : ConfigProvenance.Kind.OVERRIDDEN;
        } else if (outcome.kind() == ConfigProvenance.Kind.CONFLICT) {
            if (outcome.proof() == null || !this.diagnostics.vouchesFor(outcome.proof())) {
                throw this.invalidOutcome(slot, "a conflict proof not vouched for by this resolution");
            }
            contributors = this.validateSubset(slot, outcome.contributors(), records, "conflicting contributors");
            if (contributors.isEmpty()) {
                throw this.invalidOutcome(slot, "an empty conflict");
            }
            overridden = remaining(slot.survivors(), contributors);
            overridden.sort((left, right) -> records.get(right).compareTo(records.get(left)));
            contributors.sort(Comparator.comparing(records::get));
            value = Objects.requireNonNull(outcome.value());
            kind = ConfigProvenance.Kind.CONFLICT;
        } else if (outcome.kind() == ConfigProvenance.Kind.ACCUMULATED
                || outcome.kind() == ConfigProvenance.Kind.UNIFIED) {
            contributors = this.validateSubset(slot, outcome.contributors(), records, "contributors");
            overridden = this.validateSubset(slot, outcome.overridden(), records, "overridden");
            final IdentityHashMap<Definition, Boolean> partition = new IdentityHashMap<>();
            for (final Definition contributor : contributors) {
                partition.put(contributor, Boolean.TRUE);
            }
            for (final Definition definition : overridden) {
                if (partition.put(definition, Boolean.TRUE) != null) {
                    throw this.invalidOutcome(slot, "overlapping contributor and overridden lists");
                }
            }
            if (partition.size() != slot.survivors().size()) {
                throw this.invalidOutcome(slot, "lists that do not partition every candidate");
            }
            if (!containsIdentity(contributors, winner)) {
                throw this.invalidOutcome(slot, "a winner outside the contributors");
            }
            contributors.sort(Comparator.comparing(records::get));
            overridden.sort((left, right) -> records.get(right).compareTo(records.get(left)));
            final ConfigValue merged = Objects.requireNonNull(outcome.value());
            value = this.options.forceDeferred() && merged instanceof final DeferredValue deferred
                    ? this.forcing.forceMerged(slot, slot.path(), winner, deferred)
                    : merged;
            kind = outcome.kind();
        } else {
            throw this.invalidOutcome(slot, "unsupported provenance kind " + outcome.kind());
        }
        final Definition clear = slot.clearedBy() == null ? null : slot.clearedBy().definition();
        final ConfigProvenance provenance = new ConfigProvenance(
                kind, winner, contributors, overridden, clear);
        return new ResolvedEntry(slot.path(), value, provenance);
    }

    /**
     * Validates an identity-unique list as a subset of one leaf's candidates.
     *
     * @param slot the active slot
     * @param supplied the outcome list
     * @param records candidate identity index
     * @param name the list description used in failures
     * @return a mutable copy suitable for sorting
     */
    @NotNull
    private List<Definition> validateSubset(@NotNull final LeafSlot slot,
            @NotNull final List<Definition> supplied,
            @NotNull final IdentityHashMap<Definition, FlatRecord> records,
            @NotNull final String name
    ) {
        final List<Definition> copy = new ArrayList<>();
        final IdentityHashMap<Definition, Boolean> seen = new IdentityHashMap<>();
        for (final Definition definition : supplied) {
            if (!records.containsKey(definition)) {
                throw this.invalidOutcome(slot, name + " containing a non-candidate");
            }
            if (seen.put(definition, Boolean.TRUE) != null) {
                throw this.invalidOutcome(slot, name + " containing a duplicate");
            }
            copy.add(definition);
        }
        return copy;
    }

    /**
     * Builds an actionable strategy-contract exception.
     *
     * @param slot the active slot
     * @param detail the violated relation
     * @return a new exception naming the leaf
     */
    @NotNull
    private IllegalStateException invalidOutcome(@NotNull final LeafSlot slot, @NotNull final String detail) {
        return new IllegalStateException("merge strategy returned " + detail + " at " + slot.path());
    }

    /**
     * Builds immutable indexes from current completed state.
     *
     * @return the current complete or partial resolved configuration
     */
    @NotNull
    private ResolvedConfig buildConfig() {
        final List<ResolvedEntry> entries = new ArrayList<>();
        for (final LeafSlot slot : this.slots) {
            if (slot.state() == LeafState.DONE && slot.entry() != null) {
                entries.add(slot.entry());
            }
        }
        final List<Definition> markerDefinitions = new ArrayList<>();
        for (final FlatRecord marker : this.survivingMarkers) {
            markerDefinitions.add(marker.definition());
        }
        return new ResolvedConfig(
                this.config.normalizer(),
                entries,
                markerDefinitions,
                this.clearedLeaves,
                this.survivingAppearances());
    }

    /**
     * Returns the earliest flat-record index of every path that still contributes a leaf or marker.
     *
     * <p>Cleared records cannot establish table-child order. A path may have several surviving candidates, so the
     * minimum flattened index represents its first surviving appearance independently of precedence order.
     *
     * @return insertion-ordered indexes for every surviving leaf candidate and marker
     */
    @NotNull
    private Map<ConfigPath, Long> survivingAppearances() {
        if (this.lookupAppearances != null) {
            return this.lookupAppearances;
        }
        final Map<ConfigPath, Long> appearances = new LinkedHashMap<>();
        for (final LeafSlot slot : this.slots) {
            for (final FlatRecord record : slot.survivors()) {
                appearances.merge(slot.path(), record.flatIndex(), Math::min);
            }
        }
        for (final FlatRecord marker : this.survivingMarkers) {
            appearances.merge(marker.definition().path(), marker.flatIndex(), Math::min);
        }
        this.lookupAppearances = appearances;
        return appearances;
    }

    /**
     * Emits a configured nesting error and returns its proof.
     *
     * @param path the normalized offending path
     * @param limit the exceeded limit
     * @param anchor the preferred source anchor, or {@code null}
     * @return proof of {@code AN1026}
     */
    @NotNull
    ErrorReported reportNested(@NotNull final ConfigPath path,
            final int limit,
            @Nullable final Span anchor
    ) {
        return this.diagnostics.error(
                KitConfigCodes.NESTED_TOO_DEEPLY,
                anchor,
                Arg.code("path", path.toString()),
                Arg.number("limit", limit));
    }

    /**
     * Polls cancellation before flattening every 256th inspected definition or table entry.
     *
     * <p>Entries skipped for path depth still count so a malformed wide table cannot defer cancellation indefinitely.
     */
    private void pollFlattenWork() {
        if (this.flattenWork >= this.nextFlattenPoll) {
            this.cancellation.checkCancelled();
            this.nextFlattenPoll += POLL_INTERVAL;
        }
        this.flattenWork++;
    }

    /**
     * Polls cancellation at a local leaf-work interval.
     *
     * @param index the zero-based item index
     */
    private void pollLeafWork(final int index) {
        if ((index & 255) == 0) {
            this.cancellation.checkCancelled();
        }
    }

    /**
     * Returns or creates shape data on a trie node.
     *
     * @param node the shape node
     * @return its mutable shape data
     */
    @NotNull
    private static ShapeData data(@NotNull final PathTrie.Node<ShapeData> node) {
        ShapeData data = node.value();
        if (data == null) {
            data = new ShapeData();
            node.value(data);
        }
        return data;
    }

    /**
     * Chooses the later of two optional flat records.
     *
     * @param first the first record, or {@code null}
     * @param second the second record, or {@code null}
     * @return the later non-null record, or {@code null}
     */
    @Nullable
    private static FlatRecord later(@Nullable final FlatRecord first, @Nullable final FlatRecord second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return first.compareTo(second) >= 0 ? first : second;
    }

    /**
     * Copies definitions from flat records in their current order.
     *
     * @param records the flat records
     * @return a new definition list
     */
    @NotNull
    private static List<Definition> definitions(@NotNull final List<FlatRecord> records) {
        final List<Definition> definitions = new ArrayList<>(records.size());
        for (final FlatRecord record : records) {
            definitions.add(record.definition());
        }
        return definitions;
    }

    /**
     * Finds candidates not present in an identity-based contributor list.
     *
     * @param records every candidate record
     * @param selected selected definitions
     * @return remaining definitions in ascending record order
     */
    @NotNull
    private static List<Definition> remaining(@NotNull final List<FlatRecord> records,
            @NotNull final List<Definition> selected
    ) {
        final IdentityHashMap<Definition, Boolean> membership = new IdentityHashMap<>();
        for (final Definition definition : selected) {
            membership.put(definition, Boolean.TRUE);
        }
        final List<Definition> remaining = new ArrayList<>();
        for (final FlatRecord record : records) {
            if (!membership.containsKey(record.definition())) {
                remaining.add(record.definition());
            }
        }
        return remaining;
    }

    /**
     * Tests identity membership without invoking structural equality.
     *
     * @param definitions the definitions to search
     * @param sought the exact instance
     * @return {@code true} when the instance occurs
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean containsIdentity(@NotNull final List<Definition> definitions,
            @NotNull final Definition sought
    ) {
        for (final Definition definition : definitions) {
            if (definition == sought) {
                return true;
            }
        }
        return false;
    }

    /**
     * Adds supporting diagnostic text as a label or note without constructing an invalid label set.
     *
     * @param builder the diagnostic builder
     * @param primary the primary location, or {@code null}
     * @param supporting the supporting location, or {@code null}
     * @param text the supporting text
     */
    @SuppressWarnings("CheckReturnValue")
    private static void addSupporting(@NotNull final DiagnosticBuilder builder,
            @Nullable final Span primary,
            @Nullable final Span supporting,
            @NotNull final String text
    ) {
        if (supporting == null) {
            builder.note(text);
        } else if (primary == null) {
            builder.note(supporting, text);
        } else {
            builder.secondary(supporting, text);
        }
    }

    /**
     * Selects a value-oriented anchor.
     *
     * @param definition the definition to inspect
     * @return value, complete, or key site, or {@code null}
     */
    @Nullable
    static Span valueAnchor(@NotNull final Definition definition) {
        if (definition.valueSite() != null) {
            return definition.valueSite();
        }
        if (definition.site() != null) {
            return definition.site();
        }
        return definition.keySite();
    }

    /**
     * Selects a key-oriented anchor.
     *
     * @param definition the definition to inspect
     * @return key, complete, or value site, or {@code null}
     */
    @Nullable
    private static Span keyAnchor(@NotNull final Definition definition) {
        if (definition.keySite() != null) {
            return definition.keySite();
        }
        if (definition.site() != null) {
            return definition.site();
        }
        return definition.valueSite();
    }

    /**
     * Selects a whole-definition-oriented anchor.
     *
     * @param definition the definition to inspect
     * @return complete, key, or value site, or {@code null}
     */
    @Nullable
    private static Span siteAnchor(@NotNull final Definition definition) {
        if (definition.site() != null) {
            return definition.site();
        }
        if (definition.keySite() != null) {
            return definition.keySite();
        }
        return definition.valueSite();
    }

    /**
     * Orders one flattened record by definition order and then entry order.
     *
     * @param definition the flattened definition
     * @param flatIndex the monotonically increasing flattening index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FlatRecord(@NotNull Definition definition, long flatIndex) implements Comparable<FlatRecord> {

        /**
         * Validates one flat record.
         *
         * @throws NullPointerException if {@code definition} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private FlatRecord {
            Objects.requireNonNull(definition, "definition");
        }

        /**
         * Compares definition order first and flat index as a deterministic tie-breaker.
         *
         * @param other the record to compare
         * @return a negative, zero, or positive ordering result
         * @throws NullPointerException if {@code other} is {@code null}
         */
        @Override
        public int compareTo(@NotNull final FlatRecord other) {
            final int definitionOrder = this.definition.compareOrder(Objects.requireNonNull(other, "other").definition);
            return definitionOrder != 0 ? definitionOrder : Long.compare(this.flatIndex, other.flatIndex);
        }
    }

    /**
     * Holds all candidates and resolution state for one first-seen leaf path.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LeafSlot {

        /**
         * Normalized leaf path.
         */
        @NotNull
        private final ConfigPath path;

        /**
         * First-definition position used to restore subtree collection order.
         */
        private final int slotIndex;

        /**
         * All flattened candidates before clear filtering.
         */
        @NotNull
        private final List<FlatRecord> candidates = new ArrayList<>();

        /**
         * Candidates surviving the applicable clear, ascending.
         */
        @NotNull
        private final List<FlatRecord> survivors = new ArrayList<>();

        /**
         * Greatest clear that removed at least one candidate.
         */
        @Nullable
        private FlatRecord clearedBy;

        /**
         * Precomputed shape-conflict outcome.
         */
        @Nullable
        private MergeOutcome forcedOutcome;

        /**
         * Strategy outcome retained for lookup-driven completion.
         */
        @Nullable
        private MergeOutcome outcome;

        /**
         * Completed entry retained in first-definition order.
         */
        @Nullable
        private ResolvedEntry entry;

        /**
         * Failure retained so a caught computation exception is rethrown without running the leaf again.
         */
        @Nullable
        private Throwable failure;

        /**
         * Current merge and completion state.
         */
        @NotNull
        private LeafState state = LeafState.NEW;

        /**
         * Creates an empty slot at its first flattened appearance.
         *
         * @param path the normalized leaf path
         * @param slotIndex its position in first-definition order
         */
        private LeafSlot(@NotNull final ConfigPath path, final int slotIndex) {
            this.path = path;
            this.slotIndex = slotIndex;
        }

        /**
         * Returns the leaf path.
         *
         * @return the normalized path
         */
        @NotNull
        private ConfigPath path() {
            return this.path;
        }

        /**
         * Returns the first-definition position used by table lookup ordering.
         *
         * @return the zero-based slot position
         */
        private int slotIndex() {
            return this.slotIndex;
        }

        /**
         * Returns the earliest flat-record index among surviving candidates.
         *
         * @return the first surviving appearance index
         */
        private long firstSurvivingAppearance() {
            long first = Long.MAX_VALUE;
            for (final FlatRecord survivor : this.survivors) {
                first = Math.min(first, survivor.flatIndex());
            }
            return first;
        }

        /**
         * Returns mutable candidates during flattening.
         *
         * @return the owned candidate list
         */
        @NotNull
        private List<FlatRecord> candidates() {
            return this.candidates;
        }

        /**
         * Returns mutable surviving candidates during filtering.
         *
         * @return the owned ascending survivor list
         */
        @NotNull
        private List<FlatRecord> survivors() {
            return this.survivors;
        }

        /**
         * Returns the greatest surviving candidate.
         *
         * @return the last ascending survivor
         */
        @NotNull
        private FlatRecord greatestSurvivor() {
            return this.survivors.getLast();
        }

        /**
         * Returns the applicable clear.
         *
         * @return the clear, or {@code null}
         */
        @Nullable
        private FlatRecord clearedBy() {
            return this.clearedBy;
        }

        /**
         * Records the applicable clear.
         *
         * @param clearedBy the greatest clear
         */
        private void clearedBy(@Nullable final FlatRecord clearedBy) {
            this.clearedBy = clearedBy;
        }

        /**
         * Returns a precomputed shape outcome.
         *
         * @return the conflict, or {@code null}
         */
        @Nullable
        private MergeOutcome forcedOutcome() {
            return this.forcedOutcome;
        }

        /**
         * Records a precomputed shape outcome.
         *
         * @param forcedOutcome the conflict outcome
         */
        private void forcedOutcome(@NotNull final MergeOutcome forcedOutcome) {
            this.forcedOutcome = forcedOutcome;
        }

        /**
         * Returns the retained strategy outcome.
         *
         * @return the outcome, or {@code null} before merging
         */
        @Nullable
        private MergeOutcome outcome() {
            return this.outcome;
        }

        /**
         * Retains the strategy outcome before value completion starts.
         *
         * @param outcome the validated non-null outcome
         */
        private void outcome(@NotNull final MergeOutcome outcome) {
            this.outcome = outcome;
        }

        /**
         * Returns the completed entry.
         *
         * @return the entry, or {@code null} for an absent or incomplete leaf
         */
        @Nullable
        private ResolvedEntry entry() {
            return this.entry;
        }

        /**
         * Retains the completed entry, including absence.
         *
         * @param entry the entry, or {@code null} for an absent leaf
         */
        private void entry(@Nullable final ResolvedEntry entry) {
            this.entry = entry;
        }

        /**
         * Retains an unchecked completion failure for exact later propagation.
         *
         * @param failure the runtime exception or error that aborted completion
         * @throws NullPointerException if {@code failure} is {@code null}
         */
        private void failure(@NotNull final Throwable failure) {
            this.failure = Objects.requireNonNull(failure, "failure");
        }

        /**
         * Returns the retained runtime failure or rethrows a retained error.
         *
         * @return the retained runtime exception
         */
        @NotNull
        private RuntimeException failure() {
            final Throwable retained = Objects.requireNonNull(this.failure, "failure");
            if (retained instanceof final RuntimeException runtime) {
                return runtime;
            }
            if (retained instanceof final Error error) {
                throw error;
            }
            throw new AssertionError("leaf failure was neither runtime exception nor error");
        }

        /**
         * Returns the current completion state.
         *
         * @return the leaf state
         */
        @NotNull
        private LeafState state() {
            return this.state;
        }

        /**
         * Advances the leaf state.
         *
         * @param state the new state
         */
        private void state(@NotNull final LeafState state) {
            this.state = state;
        }
    }

    /**
     * Tracks leaf merging and entry completion for lookup re-entry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum LeafState {
        /**
         * The leaf has not been visited.
         */
        NEW,
        /**
         * The leaf's strategy is currently running.
         */
        MERGING,
        /**
         * The strategy returned and entry completion is running.
         */
        MERGED,
        /**
         * A user or strategy failure is retained for exact later propagation.
         */
        FAILED,
        /**
         * Cancellation interrupted the leaf and must reach the outer resolution unchanged.
         */
        CANCELLED,
        /**
         * The leaf completed or was omitted.
         */
        DONE
    }

    /**
     * Carries one table iterator and the definition representing its parent marker.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TableFrame {

        /**
         * Definition whose value is the table being traversed.
         */
        @NotNull
        private final Definition parent;

        /**
         * Iterator over immutable table entries in insertion order.
         */
        @NotNull
        private final java.util.Iterator<TableValue.Entry> entries;

        /**
         * Creates one traversal frame.
         *
         * @param parent the table marker definition
         * @param table the table value
         */
        private TableFrame(@NotNull final Definition parent, @NotNull final TableValue table) {
            this.parent = parent;
            this.entries = table.entries().iterator();
        }

        /**
         * Returns the parent marker definition.
         *
         * @return the parent
         */
        @NotNull
        private Definition parent() {
            return this.parent;
        }

        /**
         * Reports whether an entry remains.
         *
         * @return {@code true} when {@link #next()} is valid
         */
        private boolean hasNext() {
            return this.entries.hasNext();
        }

        /**
         * Returns the next entry.
         *
         * @return the next insertion-order entry
         */
        @NotNull
        private TableValue.Entry next() {
            return this.entries.next();
        }
    }

    /**
     * Associates a nested configuration value with its iterative container depth.
     *
     * @param value the list or table value
     * @param depth the positive container depth
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ValueDepth(@NotNull ConfigValue value, int depth) {

        /**
         * Validates one traversal work item.
         *
         * @throws NullPointerException if {@code value} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private ValueDepth {
            Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Stores scalar and table-side summaries for one shape-trie node.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ShapeData {

        /**
         * Scalar leaf at the exact node.
         */
        @Nullable
        private LeafSlot leaf;

        /**
         * Greatest surviving table marker at the exact node.
         */
        @Nullable
        private FlatRecord marker;

        /**
         * Greatest marker or descendant record on the table side.
         */
        @Nullable
        private FlatRecord greatestTableSide;

        /**
         * Greatest scalar or marker anywhere in this node's subtree.
         */
        @Nullable
        private FlatRecord greatestSubtree;

        /**
         * Creates empty shape summaries.
         */
        private ShapeData() {
        }

        /**
         * Returns the exact scalar leaf.
         *
         * @return the leaf, or {@code null}
         */
        @Nullable
        private LeafSlot leaf() {
            return this.leaf;
        }

        /**
         * Records the exact scalar leaf.
         *
         * @param leaf the leaf
         */
        private void leaf(@NotNull final LeafSlot leaf) {
            this.leaf = leaf;
        }

        /**
         * Returns the exact marker.
         *
         * @return the greatest marker, or {@code null}
         */
        @Nullable
        private FlatRecord marker() {
            return this.marker;
        }

        /**
         * Records the greatest exact marker.
         *
         * @param marker the marker
         */
        private void marker(@NotNull final FlatRecord marker) {
            this.marker = marker;
        }

        /**
         * Returns the greatest table-side record.
         *
         * @return the record, or {@code null}
         */
        @Nullable
        private FlatRecord greatestTableSide() {
            return this.greatestTableSide;
        }

        /**
         * Records the greatest table-side record.
         *
         * @param greatestTableSide the record, or {@code null}
         */
        private void greatestTableSide(@Nullable final FlatRecord greatestTableSide) {
            this.greatestTableSide = greatestTableSide;
        }

        /**
         * Returns the greatest record in the whole subtree.
         *
         * @return the record, or {@code null}
         */
        @Nullable
        private FlatRecord greatestSubtree() {
            return this.greatestSubtree;
        }

        /**
         * Records the greatest record in the whole subtree.
         *
         * @param greatestSubtree the record, or {@code null}
         */
        private void greatestSubtree(@Nullable final FlatRecord greatestSubtree) {
            this.greatestSubtree = greatestSubtree;
        }
    }
}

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

package de.splatgames.aether.nodes.preprocess.ide;

import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.source.ExpansionFrame;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentMap;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Answers navigation and rename questions by reading expansion provenance from one source-map lineage.
 *
 * <p>A navigator contains no preprocessing-engine state. It reads units and segment maps produced by either the token
 * or text engine and never changes them. Mapping follows UTF-16, half-open spans. A rename is allowed only when every
 * occurrence reaches a root or included unit exclusively through one-to-one {@link SegmentRole#ARGUMENT} segments.
 * Definition-body and synthesized text remain navigable but are not independently editable.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=expansionNavigator :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit root = sources.addRoot(SourceText.of("app.cfg", "@define f(p) <${p}>\nv ${f(v)}\n"));
 * final TextPreprocessResult result = TextPreprocessor.builder()
 *         .directives(TextDirectiveSyntax.lineStart("@"))
 *         .directive("define", TextDirectives.define())
 *         .substitution(SubstitutionSyntax.delimited("${", "}"))
 *         .build()
 *         .run(PreprocessRequest.of(root, Diagnostics.create()));
 * final SourceUnit output = result.output();
 * final ExpansionNavigator navigator = ExpansionNavigator.of(sources);
 * final Span argument = output.span(4, 5);
 * final Span bracket = output.span(3, 4);
 * return navigator.editableOrigin(argument) + " " + navigator.navigationTarget(bracket) + " "
 *         + navigator.renameFeasibility(List.of(output.span(1, 2), argument));
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Which occurrence spans to use</h2>
 * Rename callers pass spans from the input their parser consumed. For token preprocessing, that is normally the
 * {@link ExpansionKind#PREPROCESSED_OUTPUT} assembly produced by
 * {@link ExpandedTokens#toTokenBuffer(de.splatgames.aether.nodes.kind.SyntaxKind)}. Direct token locations are also
 * suitable at {@link ProvenanceDetail#FULL} and {@link ProvenanceDetail#FLATTENED}. At
 * {@link ProvenanceDetail#NONE}, a macro-produced token location is the whole invocation; passing it would request an
 * edit of that invocation. Assembly spans retain synthesized provenance and are rejected instead. Text substitutions
 * support rename mapping only at full detail. Text copied through stringizing or pasting also changes when the source
 * is preprocessed again even though the synthesized occurrence itself is not an edit.
 *
 * <h2>Bounds</h2>
 * Upward walks are iterative and stop after 65,536 expansion steps. Downward mapping delegates to
 * {@link SourceMap#mapDown(Span)}, which returns at most 65,536 results and follows at most the map's configured
 * expansion
 * depth. Output filtering scans the token output once, and expansion lookup scans the live-unit snapshot once. These
 * in-memory walks therefore have no cancellation overload.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Source-map lazy indexes and virtual text retain the map's synchronization
 * guarantees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RenameFeasibility
 * @see SourceMap
 */
public final class ExpansionNavigator {

    /**
     * Maximum expanded-unit transitions in one upward walk, matching source location queries.
     */
    private static final int MAX_STEPS = 65_536;

    /**
     * Source-map lineage queried by every operation.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Creates a navigator over one source-map lineage.
     *
     * @param sources the lineage to query
     */
    private ExpansionNavigator(@NotNull final SourceMap sources) {
        this.sources = sources;
    }

    /**
     * Creates a navigator over one source-map lineage.
     *
     * @param sources the lineage populated by a preprocessing engine
     * @return a new immutable navigator
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ExpansionNavigator of(@NotNull final SourceMap sources) {
        return new ExpansionNavigator(Objects.requireNonNull(sources, "sources"));
    }

    /**
     * Returns the source-map lineage queried by the navigator.
     *
     * @return the exact map passed to {@link #of(SourceMap)}
     */
    @NotNull
    @Contract(pure = true)
    public SourceMap sources() {
        return this.sources;
    }

    /**
     * Finds every live expanded range that copies a spelling one-to-one.
     *
     * <p>The spelling itself is excluded. Results include copies with any segment role and include superseded units
     * that remain live. They are breadth-first by expansion level, then ordered by unit index, start, and end, with
     * duplicates
     * removed. Traversal follows at most the source map's configured expansion depth and returns at most 65,536 ranges.
     * Use a filtered overload when only parser input or one assembly unit matters.
     *
     * @param spelled the complete spelling span to trace downward
     * @return the immutable expanded ranges
     * @throws NullPointerException if {@code spelled} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the source-unit length
     */
    @NotNull
    public @Unmodifiable List<Span> expandedOccurrences(@NotNull final Span spelled) {
        this.requireLive(spelled, "spelled");
        return this.sources.mapDown(spelled);
    }

    /**
     * Finds one-to-one expanded copies of a spelling in one live source unit.
     *
     * <p>A typical target is the {@link ExpansionKind#PREPROCESSED_OUTPUT} assembly returned from token-buffer assembly
     * or the output unit of a text preprocessing run. Results are sorted by start and end. An empty list means that the
     * unit
     * contains no one-to-one copy of the spelling.
     *
     * @param spelled the complete spelling span to trace downward
     * @param unit the live unit whose ranges to retain
     * @return the immutable ranges in {@code unit}
     * @throws NullPointerException if {@code spelled} or {@code unit} is {@code null}
     * @throws IllegalArgumentException if either unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if the spelling end exceeds its source-unit length
     */
    @NotNull
    public @Unmodifiable List<Span> expandedOccurrences(@NotNull final Span spelled,
            @NotNull final SourceId unit) {
        this.requireLive(spelled, "spelled");
        final SourceId requiredUnit = Objects.requireNonNull(unit, "unit");
        this.sources.unit(requiredUnit);
        final ArrayList<Span> result = new ArrayList<>();
        for (final Span candidate : this.sources.mapDown(spelled)) {
            if (candidate.unit().equals(requiredUnit)) {
                result.add(candidate);
            }
        }
        result.sort(ExpansionNavigator::compareSpans);
        return List.copyOf(result);
    }

    /**
     * Finds token locations in one expanded output that equal the spelling or one of its one-to-one copies.
     *
     * <p>EOF is excluded. Results follow ascending token order, and an equal location appears once at its first token.
     * The method scans the output once and allocates spans only for token units that occur among the downward
     * candidates. At {@link ProvenanceDetail#NONE}, macro-produced token locations use their invocation anchor and
     * therefore cannot be inferred from a spelled argument.
     *
     * @param spelled the complete spelling span to trace
     * @param output the token output to filter
     * @return the immutable distinct token locations
     * @throws NullPointerException if {@code spelled} or {@code output} is {@code null}
     * @throws IllegalArgumentException if the spelling unit is unknown, removed, or unsealed, or if {@code output}
     *         belongs to another source map
     * @throws IndexOutOfBoundsException if the spelling end exceeds its source-unit length
     */
    @NotNull
    public @Unmodifiable List<Span> expandedOccurrences(@NotNull final Span spelled,
            @NotNull final ExpandedTokens output) {
        this.requireLive(spelled, "spelled");
        final ExpandedTokens requiredOutput = Objects.requireNonNull(output, "output");
        if (requiredOutput.sources() != this.sources) {
            throw new IllegalArgumentException("output belongs to another source map");
        }
        final Set<Span> candidates = new HashSet<>();
        candidates.add(spelled);
        candidates.addAll(this.sources.mapDown(spelled));
        final Set<Integer> candidateUnits = new HashSet<>();
        for (final Span candidate : candidates) {
            candidateUnits.add(candidate.unit().index());
        }
        final Set<Span> seen = new HashSet<>();
        final ArrayList<Span> result = new ArrayList<>();
        for (int index = 0; index < requiredOutput.size() - 1; index++) {
            if (!candidateUnits.contains(requiredOutput.unitId(index))) {
                continue;
            }
            final Span location = requiredOutput.location(index);
            if (candidates.contains(location) && seen.add(location)) {
                result.add(location);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Maps one expanded occurrence through one-to-one argument segments to editable input.
     *
     * <p>A span already in a root or included unit is returned unchanged. Definition, synthesized, crossing, empty,
     * synthetic, pending, and over-limit provenance returns {@code null}. An empty span follows the later segment at a
     * boundary, as selected by {@link SegmentMap#indexAt(int)}. Every successful step preserves both length and text.
     *
     * @param expanded the occurrence to map
     * @return its editable root or included origin, or {@code null} when no strict mapping exists
     * @throws NullPointerException if {@code expanded} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the source-unit length
     */
    @Nullable
    @Contract(pure = true)
    public Span editableOrigin(@NotNull final Span expanded) {
        this.requireLive(expanded, "expanded");
        return this.walkEditable(expanded).edit();
    }

    /**
     * Selects the best live source target for navigating from an expanded occurrence.
     *
     * <p>The strict editable origin wins. Otherwise the method tries an editable spelling, the diagnostic provenance
     * display location, and finally the source map's file location, in that order. Resolved-at hygiene overrides are
     * not
     * consulted because navigation follows source location. The result is never {@code null}.
     *
     * @param expanded the occurrence from which navigation starts
     * @return the best available source target
     * @throws NullPointerException if {@code expanded} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the source-unit length
     */
    @NotNull
    @Contract(pure = true)
    public Span navigationTarget(@NotNull final Span expanded) {
        this.requireLive(expanded, "expanded");
        final Span edit = this.walkEditable(expanded).edit();
        if (edit != null) {
            return edit;
        }
        final Span spelling = this.sources.spelling(expanded);
        final SourceUnit spellingUnit = this.sources.findUnit(spelling.unit());
        if (spellingUnit != null && spellingUnit.isEditable()) {
            return spelling;
        }
        final Span display = Provenance.resolve(expanded, this.sources).display();
        if (display != null) {
            return display;
        }
        return this.sources.fileLocation(expanded);
    }

    /**
     * Determines whether every occurrence maps to an independent editable source range.
     *
     * <p>All occurrences are validated before mapping begins. The first failing occurrence in iteration order produces
     * a
     * {@link RenameFeasibility.Rejected} result. Success removes exact duplicates, collapses equal ranges of repeated
     * inclusions that share a non-null resource and equal source text, sorts edits by unit index, start, and end, and
     * rejects overlapping edits. An empty collection is allowed with no edits. Allowed results do not depend on input
     * iteration order; a rejected blocker is deliberately the first failure in that order.
     *
     * <h4>Which spans to pass</h4>
     * Occurrences normally come from the parser's input unit. For token preprocessing, use assembly spans or direct
     * token
     * locations under full or flattened detail. A direct token location under no detail may be the whole macro call and
     * is indistinguishable from ordinary file text; use its assembly span so synthesized output is rejected safely.
     * Text-engine substitutions map through arguments only at full detail.
     *
     * <p>Apart from file-identity resolution, the cost is {@code O(n log n + n * steps * log segments)} with at most
     * 65,536 upward steps per occurrence. File-identity resolution compares source text once per distinct editable unit
     * and distinct text value under the same resource, never once per occurrence.
     *
     * @param occurrences the occurrences to map in failure-precedence order
     * @return sorted source edits or the first mapping rejection
     * @throws NullPointerException if {@code occurrences} or one of its elements is {@code null}
     * @throws IllegalArgumentException if an occurrence unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if an occurrence end exceeds its source-unit length
     */
    @NotNull
    @Contract(pure = true)
    public RenameFeasibility renameFeasibility(@NotNull final Collection<Span> occurrences) {
        Objects.requireNonNull(occurrences, "occurrences");
        final ArrayList<Span> validated = new ArrayList<>(occurrences.size());
        for (final Span occurrence : occurrences) {
            final Span required = Objects.requireNonNull(occurrence, "occurrence");
            this.requireLive(required, "occurrence");
            validated.add(required);
        }

        final ArrayList<EditCandidate> candidates = new ArrayList<>(validated.size());
        for (int index = 0; index < validated.size(); index++) {
            final Span occurrence = validated.get(index);
            final EditableWalk walk = this.walkEditable(occurrence);
            if (walk.edit() == null) {
                return new RenameFeasibility.Rejected(
                        occurrence,
                        macroName(walk.expansion(), walk.segmentOrigin()),
                        Objects.requireNonNull(walk.reason(), "reason"));
            }
            candidates.add(new EditCandidate(walk.edit(), occurrence, index));
        }

        final Map<SourceId, EditFile> files = this.resolveEditFiles(candidates);
        final ArrayList<EditCandidate> collapsed = this.collapseSameFile(candidates, files);
        collapsed.sort(ExpansionNavigator::compareCandidates);
        final ArrayList<EditCandidate> distinct = new ArrayList<>(collapsed.size());
        for (final EditCandidate candidate : collapsed) {
            if (distinct.isEmpty() || !distinct.getLast().edit().equals(candidate.edit())) {
                distinct.add(candidate);
            }
        }
        final EditCandidate overlap = this.firstSameFileOverlap(distinct, files);
        if (overlap != null) {
            return new RenameFeasibility.Rejected(
                    overlap.occurrence(), null, RejectReason.NOT_ONE_TO_ONE);
        }
        final ArrayList<Span> edits = new ArrayList<>(distinct.size());
        for (final EditCandidate candidate : distinct) {
            edits.add(candidate.edit());
        }
        return new RenameFeasibility.Allowed(edits);
    }

    /**
     * Finds recorded expansion operations whose call sites contain a source site.
     *
     * <p>Assembly units are omitted. Text transforms and directive-argument expansions remain visible. Their call sites
     * are independently useful. Results include superseded units that remain live and are ordered by call-site length
     * from shortest to longest, then by expansion-unit index. Nested results are innermost first. The method scans one
     * snapshot of all live units, so its cost is linear in the unit count.
     *
     * @param site the source range or cursor position to inspect
     * @return immutable expansion frames containing {@code site}
     * @throws NullPointerException if {@code site} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the source-unit length
     */
    @NotNull
    public @Unmodifiable List<ExpansionFrame> expansionsAt(@NotNull final Span site) {
        this.requireLive(site, "site");
        final ArrayList<ExpansionFrame> frames = new ArrayList<>();
        for (final SourceUnit unit : this.sources.units()) {
            if (unit.origin() instanceof final SourceOrigin.Expanded expanded
                    && expanded.kind() != ExpansionKind.PREPROCESSED_OUTPUT
                    && expanded.callSite().unit().equals(site.unit())
                    && expanded.callSite().start() <= site.start()
                    && site.end() <= expanded.callSite().end()) {
                frames.add(new ExpansionFrame(
                        unit.id(), expanded.name(), expanded.kind(), expanded.callSite(), expanded.definitionSite()));
            }
        }
        frames.sort((final ExpansionFrame left, final ExpansionFrame right) -> {
            int comparison = Integer.compare(left.callSite().length(), right.callSite().length());
            if (comparison == 0) {
                comparison = Integer.compare(left.unit().index(), right.unit().index());
            }
            return comparison;
        });
        return List.copyOf(frames);
    }

    /**
     * Returns the text of one expanded source unit, materializing virtual layout lazily when needed.
     *
     * @param expansion the required live expansion unit
     * @return the unit's immutable source text
     * @throws NullPointerException if {@code expansion} is {@code null}
     * @throws IllegalArgumentException if the id is unknown, removed, or unsealed, or does not identify an expansion
     * @throws IllegalStateException if virtual text can no longer resolve an origin removed from the source map
     */
    @NotNull
    public SourceText materialize(@NotNull final SourceId expansion) {
        final SourceId required = Objects.requireNonNull(expansion, "expansion");
        final SourceUnit unit = this.sources.unit(required);
        if (!(unit.origin() instanceof SourceOrigin.Expanded)) {
            throw new IllegalArgumentException("source unit " + required + " is not an expansion");
        }
        return unit.text();
    }

    /**
     * Reports whether a span belongs to definition or synthesized expansion output.
     *
     * <p>Definition-body and synthesized output, including pasted tokens and no-detail anchored output, return
     * {@code true}. Text reached only through one-to-one argument copies returns {@code false}. Empty expansions and
     * ancestry-step exhaustion return {@code true} conservatively.
     *
     * @param span the location to classify
     * @return whether the location is in macro-body or synthesized output
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the source-unit length
     */
    @Contract(pure = true)
    public boolean isInMacroBody(@NotNull final Span span) {
        this.requireLive(span, "span");
        return this.sources.isInDefinitionBody(span);
    }

    /**
     * Returns a bounded identity summary without source text.
     *
     * @return the lineage's allocated unit count
     */
    @NotNull
    @Override
    public String toString() {
        return "ExpansionNavigator[units=" + this.sources.size() + ']';
    }

    /**
     * Validates a caller-supplied span and returns its live unit.
     *
     * @param span the span to validate
     * @param name parameter name used for a null failure
     * @return the required live source unit
     * @throws NullPointerException if {@code span} is {@code null}
     * @throws IllegalArgumentException if its unit is unknown, removed, or an unsealed scratch
     * @throws IndexOutOfBoundsException if its end exceeds the source-unit length
     */
    @NotNull
    private SourceUnit requireLive(@NotNull final Span span, @NotNull final String name) {
        Objects.requireNonNull(span, name);
        final SourceUnit unit = this.sources.unit(span.unit());
        if (span.end() > unit.length()) {
            throw new IndexOutOfBoundsException(
                    "span " + span + " exceeds the length " + unit.length() + " of source unit " + span.unit());
        }
        return unit;
    }

    /**
     * Walks only one-to-one argument provenance toward editable input.
     *
     * <p>The role rule matches the private walk behind
     * {@code de.splatgames.aether.nodes.diagnostic.render.Provenance.mapEdit}; that renderer walk has a smaller display
     * bound, while IDE location queries use the 65,536-step source-location bound.
     *
     * @param expanded the already validated starting span
     * @return a successful edit or a classified failure
     */
    @NotNull
    private EditableWalk walkEditable(@NotNull final Span expanded) {
        Span cursor = expanded;
        int steps = 0;
        while (true) {
            final SourceUnit unit = this.sources.findUnit(cursor.unit());
            if (unit == null) {
                return EditableWalk.failed(null, null, RejectReason.NOT_EDITABLE);
            }
            switch (unit.origin()) {
                case SourceOrigin.Root _, SourceOrigin.Included _ -> {
                    return EditableWalk.allowed(cursor);
                }
                case SourceOrigin.Synthetic _ -> {
                    return EditableWalk.failed(null, null, RejectReason.NOT_EDITABLE);
                }
                case SourceOrigin.Expanded expansion -> {
                    final SegmentMap segments = expansion.segments();
                    if (segments.size() == 0) {
                        return EditableWalk.failed(expansion, null, RejectReason.NOT_ONE_TO_ONE);
                    }
                    final int segment = segments.indexAt(cursor.start());
                    final SegmentRole role = segments.role(segment);
                    if (role != SegmentRole.ARGUMENT) {
                        final RejectReason reason = role == SegmentRole.DEFINITION
                                ? RejectReason.IN_DEFINITION_BODY : RejectReason.SYNTHESIZED;
                        return EditableWalk.failed(expansion, segments.origin(segment), reason);
                    }
                    final Span next = segments.spellingOf(cursor.start(), cursor.end());
                    if (next == null) {
                        return EditableWalk.failed(expansion, null, RejectReason.NOT_ONE_TO_ONE);
                    }
                    if (steps == MAX_STEPS) {
                        return EditableWalk.failed(null, null, RejectReason.NOT_EDITABLE);
                    }
                    steps++;
                    cursor = next;
                }
            }
        }
    }

    /**
     * Resolves every candidate unit to the logical editable file it represents.
     *
     * <p>One resource can transiently have several texts, so resource identity alone is insufficient. The resolution
     * compares a unit's text only while its file identity is first established. Subsequent occurrences reuse the
     * result instead of repeatedly structurally comparing the whole text.
     *
     * @param candidates successful occurrence mappings
     * @return source-unit ids mapped to their per-request file identities
     */
    @NotNull
    private Map<SourceId, EditFile> resolveEditFiles(@NotNull final List<EditCandidate> candidates) {
        final Map<SourceId, EditFile> files = new HashMap<>();
        final Map<ResourceId, ArrayList<FileRepresentative>> byResource = new HashMap<>();
        for (final EditCandidate candidate : candidates) {
            final SourceId unitId = candidate.edit().unit();
            if (files.containsKey(unitId)) {
                continue;
            }
            final SourceUnit unit = this.sources.unit(unitId);
            final ResourceId resource = unit.resource();
            final EditFile file = new EditFile(unitId);
            if (resource == null) {
                files.put(unitId, file);
                continue;
            }
            final ArrayList<FileRepresentative> known = byResource.computeIfAbsent(resource,
                    ignored -> new ArrayList<>());
            final EditFile matched = this.matchingFile(known, unit.text());
            final EditFile resolved = matched == null ? file : matched;
            if (matched == null) {
                known.add(new FileRepresentative(unit.text(), file));
            }
            files.put(unitId, resolved);
        }
        return files;
    }

    /**
     * Finds the first known text value that represents the requested source text.
     *
     * @param known known text values for one resource
     * @param text source text to resolve
     * @return the matched logical file, or {@code null} when this text is new for the resource
     */
    @Nullable
    private EditFile matchingFile(@NotNull final List<FileRepresentative> known,
            @NotNull final SourceText text) {
        for (final FileRepresentative representative : known) {
            if (representative.text().equals(text)) {
                return representative.file();
            }
        }
        return null;
    }

    /**
     * Collapses equal ranges of repeated inclusions while retaining unresourced and different-text units.
     *
     * @param candidates successful occurrence mappings
     * @param files resolved logical files for every candidate unit
     * @return candidates after same-file collapse
     */
    @NotNull
    private ArrayList<EditCandidate> collapseSameFile(@NotNull final List<EditCandidate> candidates,
            @NotNull final Map<SourceId, EditFile> files) {
        final Map<CollapseKey, EditCandidate> included = new HashMap<>();
        final ArrayList<EditCandidate> result = new ArrayList<>();
        for (final EditCandidate candidate : candidates) {
            final EditFile file = this.editFile(files, candidate.edit().unit());
            final CollapseKey key = new CollapseKey(file, candidate.edit().start(), candidate.edit().end());
            final EditCandidate previous = included.get(key);
            if (previous == null
                    || candidate.edit().unit().index() < previous.edit().unit().index()
                    || candidate.edit().unit().equals(previous.edit().unit())
                    && candidate.order() < previous.order()) {
                included.put(key, candidate);
            }
        }
        result.addAll(included.values());
        return result;
    }

    /**
     * Returns the resolved editable-file identity for one successful mapping.
     *
     * @param files source-unit ids mapped to per-request file identities
     * @param unit source unit holding the edit
     * @return the resolved logical file
     */
    @NotNull
    private EditFile editFile(@NotNull final Map<SourceId, EditFile> files, @NotNull final SourceId unit) {
        return Objects.requireNonNull(files.get(unit), "file");
    }

    /**
     * Finds the first output-ordered edit that overlaps another edit in the same editable file.
     *
     * <p>Repeated inclusions have distinct source-unit ids but represent one file when their resource and source text
     * agree. Grouping by the resolved identity prevents a downstream document adapter from receiving overlapping edits.
     *
     * @param candidates distinct edits in output order
     * @param files resolved logical files for every candidate unit
     * @return the first overlapping candidate in output order, or {@code null} when every file is non-overlapping
     */
    @Nullable
    private EditCandidate firstSameFileOverlap(@NotNull final List<EditCandidate> candidates,
            @NotNull final Map<SourceId, EditFile> files) {
        final Map<EditFile, ArrayList<EditCandidate>> byFile = new HashMap<>();
        for (final EditCandidate candidate : candidates) {
            final EditFile file = this.editFile(files, candidate.edit().unit());
            byFile.computeIfAbsent(file, ignored -> new ArrayList<>()).add(candidate);
        }
        EditCandidate first = null;
        for (final ArrayList<EditCandidate> fileCandidates : byFile.values()) {
            fileCandidates.sort(ExpansionNavigator::compareFileRanges);
            for (int index = 1; index < fileCandidates.size(); index++) {
                final EditCandidate previous = fileCandidates.get(index - 1);
                final EditCandidate current = fileCandidates.get(index);
                if (previous.edit().end() > current.edit().start()
                        && (first == null || compareCandidates(current, first) < 0)) {
                    first = current;
                }
            }
        }
        return first;
    }

    /**
     * Selects a trustworthy macro name for a blocked segment.
     *
     * @param expansion the blocking expanded origin, or {@code null}
     * @param segmentOrigin the blocking segment origin used to verify flattened definitions, or {@code null}
     * @return the responsible macro name, or {@code null} when the origin does not identify it safely
     */
    @Nullable
    private static String macroName(@Nullable final SourceOrigin.Expanded expansion,
            @Nullable final Span segmentOrigin) {
        if (expansion == null || !isMacroKind(expansion.kind())) {
            return null;
        }
        if (expansion.detail() == ProvenanceDetail.FULL) {
            return expansion.name();
        }
        final Span definition = expansion.definitionSite();
        if (segmentOrigin != null && definition != null
                && segmentOrigin.unit().equals(definition.unit())
                && definition.start() <= segmentOrigin.start()
                && segmentOrigin.end() <= definition.end()) {
            return expansion.name();
        }
        return null;
    }

    /**
     * Reports whether an expansion kind has a user-facing macro or template name.
     *
     * @param kind the expansion kind to classify
     * @return whether blocked output may name its macro
     */
    private static boolean isMacroKind(@NotNull final ExpansionKind kind) {
        return switch (kind) {
            case OBJECT_MACRO, FUNCTION_MACRO, PROCEDURAL_MACRO, PATTERN_MACRO, BUILTIN, TEXT_SUBSTITUTION -> true;
            default -> false;
        };
    }

    /**
     * Compares spans by source-unit index, start, and end.
     *
     * @param left the first span
     * @param right the second span
     * @return a negative value, zero, or a positive value according to the deterministic span order
     */
    private static int compareSpans(@NotNull final Span left, @NotNull final Span right) {
        int comparison = Integer.compare(left.unit().index(), right.unit().index());
        if (comparison == 0) {
            comparison = Integer.compare(left.start(), right.start());
        }
        if (comparison == 0) {
            comparison = Integer.compare(left.end(), right.end());
        }
        return comparison;
    }

    /**
     * Compares successful mappings by edit and then original iteration order.
     *
     * @param left the first mapping
     * @param right the second mapping
     * @return the deterministic mapping order
     */
    private static int compareCandidates(@NotNull final EditCandidate left, @NotNull final EditCandidate right) {
        final int spanComparison = compareSpans(left.edit(), right.edit());
        return spanComparison != 0 ? spanComparison : Integer.compare(left.order(), right.order());
    }

    /**
     * Orders edits in one file by range before the output order used to choose an overlap blocker.
     *
     * @param left the first mapping
     * @param right the second mapping
     * @return the range order within one file
     */
    private static int compareFileRanges(@NotNull final EditCandidate left, @NotNull final EditCandidate right) {
        int comparison = Integer.compare(left.edit().start(), right.edit().start());
        if (comparison == 0) {
            comparison = Integer.compare(left.edit().end(), right.edit().end());
        }
        return comparison != 0 ? comparison : compareCandidates(left, right);
    }

    /**
     * Carries either a successful editable span or enough metadata to classify one failed walk.
     *
     * @param edit the editable span on success, otherwise {@code null}
     * @param expansion the blocking expanded origin when naming may be possible, otherwise {@code null}
     * @param segmentOrigin the blocking segment origin, otherwise {@code null}
     * @param reason the rejection reason on failure, otherwise {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EditableWalk(@Nullable Span edit,
            @Nullable SourceOrigin.Expanded expansion,
            @Nullable Span segmentOrigin,
            @Nullable RejectReason reason) {

        /**
         * Creates a successful walk.
         *
         * @param edit the editable origin
         * @return a successful result
         */
        @NotNull
        private static EditableWalk allowed(@NotNull final Span edit) {
            return new EditableWalk(edit, null, null, null);
        }

        /**
         * Creates a failed walk.
         *
         * @param expansion the blocking expansion, or {@code null}
         * @param segmentOrigin the blocking segment origin, or {@code null}
         * @param reason the failure category
         * @return a failed result
         */
        @NotNull
        private static EditableWalk failed(@Nullable final SourceOrigin.Expanded expansion,
                @Nullable final Span segmentOrigin,
                @NotNull final RejectReason reason) {
            return new EditableWalk(null, expansion, segmentOrigin, reason);
        }
    }

    /**
     * Associates one mapped edit with the first caller occurrence that produced it.
     *
     * @param edit the editable source range
     * @param occurrence the caller-supplied occurrence
     * @param order the occurrence's iteration index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EditCandidate(@NotNull Span edit, @NotNull Span occurrence, int order) {
    }

    /**
     * Identifies one logical editable file for the duration of one rename query.
     *
     * <p>The representative unit is only an identity token. Equal texts under one resource resolve to the same token;
     * unresourced units retain their own token because no document identity exists outside the source map.
     *
     * @param representative source unit chosen to identify this logical file
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record EditFile(@NotNull SourceId representative) {
    }

    /**
     * Associates one source-text value with its resolved logical file.
     *
     * @param text source text used to distinguish snapshots of one resource
     * @param file logical file represented by the text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FileRepresentative(@NotNull SourceText text, @NotNull EditFile file) {
    }

    /**
     * Identifies one range in a resolved logical editable file.
     *
     * @param file the logical file holding the range
     * @param start the inclusive range offset
     * @param end the exclusive range offset
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CollapseKey(@NotNull EditFile file, int start, int end) {
    }
}

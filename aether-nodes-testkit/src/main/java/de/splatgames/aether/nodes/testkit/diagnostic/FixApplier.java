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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.Provenance;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * Applies non-conflicting diagnostic suggestions to in-memory editable source text.
 *
 * <p>Candidates keep diagnostic and suggestion order. Provenance maps every candidate to editable source. Repeated
 * inclusions sharing the same {@link SourceText} instance and resource identity use their lowest source id as a
 * representative, so conflicts are detected across both copies. The first candidate wins; a multi-edit suggestion is
 * accepted only when every edit is conflict-free. Insertions at replacement boundaries are compatible and sort before
 * a replacement at the same start.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=machineApplicableFixes :
 * final SourceMap sources = SourceMap.create();
 * final SourceUnit unit = sources.addRoot(SourceText.of("/main", "eighty"));
 * final Suggestion fix = Suggestion.of(
 *         Message.text("replace with a number"),
 *         Applicability.MACHINE_APPLICABLE,
 *         List.of(TextEdit.replace(unit.span(), "80")));
 * final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected an integer"))
 *         .primary(unit.span(), null)
 *         .suggest(fix)
 *         .build();
 * final FixResult result = FixApplier.applyMachineApplicable(
 *         DiagnosticList.of(List.of(diagnostic)), sources);
 * // "80"
 * final String fixed = result.texts().get(unit.id());
 * }
 * <!-- @formatter:on -->
 *
 * <p>To check a round trip, compile each returned text and compare diagnostic code ids before and after; a fixed source
 * must not introduce a code absent from the original list.
 *
 * <h2>Performance and thread safety</h2>
 * Representative discovery is linear in source units. Conflict resolution is {@code O(E log E)} for candidate edits,
 * and splicing walks each changed source once. No file is read or written. The utility is stateless and thread-safe;
 * returned results are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FixResult
 * @see Provenance#mapToEditable(Suggestion, SourceMap)
 */
public final class FixApplier {

    /**
     * Maximum UTF-16 length of one produced source text.
     */
    public static final int MAX_RESULT_LENGTH = 67_108_864;

    /**
     * Sentinel grouping editable units that have no resource id.
     */
    private static final Object NULL_RESOURCE = new Object();

    /**
     * Prevents utility-class instantiation.
     */
    private FixApplier() {
    }

    /**
     * Applies only unambiguous machine-applicable suggestions.
     *
     * <p>A diagnostic contributes a candidate only when it has exactly one suggestion and that suggestion is
     * {@link Applicability#MACHINE_APPLICABLE}. Suggestions of diagnostics with multiple alternatives are absent from
     * both result lists.
     *
     * @param diagnostics diagnostics in candidate order
     * @param sources source-map lineage owning every edit
     * @return immutable changed texts and candidate partition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if one result would exceed {@value #MAX_RESULT_LENGTH} UTF-16 units
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _ -> new", pure = true)
    public static FixResult applyMachineApplicable(@NotNull final DiagnosticList diagnostics,
                                                   @NotNull final SourceMap sources) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        final List<Suggestion> candidates = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics) {
            if (diagnostic.suggestions().size() == 1) {
                final Suggestion suggestion = diagnostic.suggestions().getFirst();
                if (suggestion.applicability() == Applicability.MACHINE_APPLICABLE) {
                    candidates.add(suggestion);
                }
            }
        }
        return applyCandidates(candidates, sources);
    }

    /**
     * Applies every suggestion accepted by a caller-supplied filter.
     *
     * <p>Every suggestion of every diagnostic is offered to {@code accept} in stable order. An exception from the
     * predicate propagates unchanged; no source-map or file-system state has been modified.
     *
     * @param diagnostics diagnostics in candidate order
     * @param sources source-map lineage owning every edit
     * @param accept predicate selecting candidates
     * @return immutable changed texts and candidate partition
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException if one result would exceed {@value #MAX_RESULT_LENGTH} UTF-16 units
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "_, _, _ -> new")
    public static FixResult apply(@NotNull final DiagnosticList diagnostics, @NotNull final SourceMap sources,
                                  @NotNull final Predicate<? super Suggestion> accept) {
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(accept, "accept");
        final List<Suggestion> candidates = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics) {
            for (final Suggestion suggestion : diagnostic.suggestions()) {
                if (accept.test(suggestion)) {
                    candidates.add(suggestion);
                }
            }
        }
        return applyCandidates(candidates, sources);
    }

    /**
     * Maps, partitions and splices an already ordered candidate list.
     *
     * @param candidates original suggestions in candidate order
     * @param sources source-map lineage
     * @return immutable application result
     * @throws IllegalStateException if one result exceeds the length limit
     */
    @NotNull
    private static FixResult applyCandidates(@NotNull final List<Suggestion> candidates,
                                             @NotNull final SourceMap sources) {
        final IdentityHashMap<SourceText, Map<Object, SourceId>> representatives = representatives(sources);
        final Map<SourceId, EditTable> tables = new HashMap<>();
        final List<Suggestion> applied = new ArrayList<>();
        final List<Suggestion> skipped = new ArrayList<>();
        for (final Suggestion original : candidates) {
            final Suggestion mapped = Provenance.mapToEditable(original, sources);
            if (mapped == null) {
                skipped.add(original);
                continue;
            }
            final List<TextEdit> edits = representativeEdits(mapped, sources, representatives);
            if (edits == null || conflicts(edits, tables)) {
                skipped.add(original);
                continue;
            }
            for (final TextEdit edit : edits) {
                final SourceId representative = edit.span().unit();
                tables.computeIfAbsent(representative, ignored -> new EditTable()).add(edit);
            }
            applied.add(original);
        }
        final Map<SourceId, String> texts = splice(tables, sources);
        return new FixResult(texts, applied, skipped);
    }

    /**
     * Finds the lowest editable source id for each shared text/resource group.
     *
     * @param sources source-map lineage
     * @return identity-keyed grouping used only for lookup
     */
    @NotNull
    private static IdentityHashMap<SourceText, Map<Object, SourceId>> representatives(
            @NotNull final SourceMap sources) {
        final IdentityHashMap<SourceText, Map<Object, SourceId>> result = new IdentityHashMap<>();
        for (final SourceUnit unit : sources.units()) {
            if (!unit.isEditable() || !unit.isMaterialized()) {
                continue;
            }
            final Map<Object, SourceId> byResource = result.computeIfAbsent(unit.text(), ignored -> new HashMap<>());
            final ResourceId resource = unit.resource();
            final Object key = resource == null ? NULL_RESOURCE : resource;
            byResource.putIfAbsent(key, unit.id());
        }
        return result;
    }

    /**
     * Rewrites mapped edit unit ids to deterministic representatives.
     *
     * @param mapped provenance-mapped suggestion
     * @param sources source-map lineage
     * @param representatives precomputed group representatives
     * @return representative edits, or {@code null} if a mapped unit is unexpectedly unavailable or non-editable
     */
    @Nullable
    private static List<TextEdit> representativeEdits(@NotNull final Suggestion mapped,
            @NotNull final SourceMap sources,
            @NotNull final IdentityHashMap<SourceText, Map<Object, SourceId>> representatives) {
        final List<TextEdit> edits = new ArrayList<>(mapped.edits().size());
        for (final TextEdit edit : mapped.edits()) {
            final SourceUnit unit = sources.findUnit(edit.span().unit());
            if (unit == null || !unit.isEditable() || !unit.isMaterialized()) {
                return null;
            }
            final Map<Object, SourceId> byResource = representatives.get(unit.text());
            final Object key = unit.resource() == null ? NULL_RESOURCE : unit.resource();
            final SourceId representative = byResource == null ? null : byResource.get(key);
            if (representative == null) {
                return null;
            }
            edits.add(new TextEdit(Span.of(representative, edit.span().start(), edit.span().end()),
                    edit.replacement()));
        }
        return List.copyOf(edits);
    }

    /**
     * Tests one candidate atomically against accepted edits and against its own representative-collapsed edits.
     *
     * @param edits candidate edits with representative units
     * @param accepted accepted tables by representative
     * @return {@code true} when any edit conflicts
     */
    private static boolean conflicts(@NotNull final List<TextEdit> edits,
                                     @NotNull final Map<SourceId, EditTable> accepted) {
        final Map<SourceId, EditTable> pending = new HashMap<>();
        for (final TextEdit edit : edits) {
            final SourceId unit = edit.span().unit();
            final EditTable acceptedTable = accepted.get(unit);
            if (acceptedTable != null && acceptedTable.conflicts(edit)) {
                return true;
            }
            final EditTable pendingTable = pending.computeIfAbsent(unit, ignored -> new EditTable());
            if (pendingTable.conflicts(edit)) {
                return true;
            }
            pendingTable.add(edit);
        }
        return false;
    }

    /**
     * Splices accepted edits into each representative source in id order.
     *
     * @param tables accepted edit tables by representative
     * @param sources source-map lineage
     * @return changed texts keyed by representative
     * @throws IllegalStateException if one result exceeds the length limit
     */
    @NotNull
    private static Map<SourceId, String> splice(@NotNull final Map<SourceId, EditTable> tables,
                                                @NotNull final SourceMap sources) {
        final List<SourceId> units = new ArrayList<>(tables.keySet());
        units.sort(SourceId::compareTo);
        final Map<SourceId, String> texts = new HashMap<>();
        for (final SourceId id : units) {
            final SourceUnit unit = sources.unit(id);
            final String original = unit.text().asString();
            final List<TextEdit> edits = new ArrayList<>(tables.get(id).accepted());
            edits.sort(Comparator.comparingInt((final TextEdit edit) -> edit.span().start())
                    .thenComparingInt(edit -> edit.span().end()));
            long resultLength = original.length();
            for (final TextEdit edit : edits) {
                resultLength += (long) edit.replacement().length() - edit.span().length();
            }
            if (resultLength > MAX_RESULT_LENGTH) {
                throw new IllegalStateException("fixed text for " + id + " would have " + resultLength
                        + " UTF-16 units from original length " + original.length()
                        + ", exceeding limit " + MAX_RESULT_LENGTH);
            }
            final StringBuilder fixed = new StringBuilder((int) resultLength);
            int cursor = 0;
            for (final TextEdit edit : edits) {
                fixed.append(original, cursor, edit.span().start());
                fixed.append(edit.replacement());
                cursor = edit.span().end();
            }
            fixed.append(original, cursor, original.length());
            texts.put(id, fixed.toString());
        }
        return texts;
    }
}

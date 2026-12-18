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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.BracketPair;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroTable;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.StringizeRule;
import de.splatgames.aether.nodes.preprocess.token.TokenPreprocessor;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.ScratchBuffer;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.hygiene.HygieneMode;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatIndexOutOfBoundsException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-context interning, derivation, validation, and normalization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HygieneTableTest {

    @Test
    @DisplayName("a fresh table exposes only the root context")
    void startsWithRootContext() {
        final SourceMap sources = SourceMap.create();
        final HygieneTable table = HygieneTable.create(sources);

        assertAll(
                () -> assertThat(table.sources()).isSameAs(sources),
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.parent(SyntaxContext.ROOT)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.normalizeToOpaque(SyntaxContext.ROOT)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.normalizeToSemiOpaque(SyntaxContext.ROOT)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.marks(SyntaxContext.ROOT)).isEmpty(),
                () -> assertThat(table.diagnostics()).isEmpty(),
                () -> assertThat(table.toString()).isEqualTo("HygieneTable[contexts=1, derived=0]"));
    }

    @Test
    @DisplayName("creation rejects a null source map")
    void rejectsNullSourceMap() {
        assertThatNullPointerException()
                .isThrownBy(() -> HygieneTable.create(null))
                .withMessage("sources");
    }

    @Test
    @DisplayName("non-expanded and empty expanded units have the root context without memo entries")
    void returnsRootForUnitsWithoutSegments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "abc"));
        final SourceUnit included = sources.addIncluded(
                root.span(0, 1),
                SourceText.of("included.c", "pq"),
                ResourceId.virtual("included.c"));
        final SourceUnit synthetic = sources.addSynthetic(SourceText.of("<s>", "xy"), "test", null);
        final SourceUnit empty = sources.beginExpansion(root.span(0, 1), "empty", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertAll(
                () -> assertEveryOffsetIsRoot(table, root),
                () -> assertEveryOffsetIsRoot(table, included),
                () -> assertEveryOffsetIsRoot(table, synthetic),
                () -> assertThat(table.contextOf(empty.id(), 0)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.size()).isEqualTo(1),
                () -> assertThat(table.toString()).isEqualTo("HygieneTable[contexts=1, derived=0]"));
    }

    @Test
    @DisplayName("definition segments are marked while argument segments pass the origin context")
    void derivesDefinitionAndArgumentSegments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "a"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<m>", "d"), "body", null);
        final SourceUnit expansion = sources.beginExpansion(root.span(), "m", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        final int definition = table.contextOf(expansion.id(), 0);
        final int argument = table.contextOf(expansion.id(), 1);

        assertAll(
                () -> assertThat(table.marks(definition)).containsExactly(
                        new HygieneTable.Mark(expansion.id(), Transparency.SEMI_OPAQUE)),
                () -> assertThat(argument).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.contextOf(expansion.id(), expansion.length()))
                        .isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.normalizeToSemiOpaque(definition)).isEqualTo(definition),
                () -> assertThat(table.normalizeToOpaque(definition)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.diagnostics()).isEmpty());
    }

    @Test
    @DisplayName("disabled hygiene uses the call-site context and does not consult the definition origin")
    void disabledHygieneUsesCallSiteContext() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "y"), "body", null);
        final SourceUnit outer = sources.beginExpansion(root.span(), "outer", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit inner = sources.beginExpansion(outer.span(), "inner", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.NONE)
                .appendCopied(root.span(), SegmentRole.DEFINITION)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertThat(table.contextOf(inner.id(), 0)).isEqualTo(table.contextOf(outer.id(), 0));
    }

    @Test
    @DisplayName("semi-opaque and transparent marks transplant a non-root call-site context")
    void transplantsCallSiteContext() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "y"), "body", null);
        final SourceUnit outer = sources.beginExpansion(root.span(), "outer", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit mixed = sources.beginExpansion(outer.span(), "mixed", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.MIXED_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit transparent = sources.beginExpansion(outer.span(), "call", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.CALL_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        final int outerContext = table.contextOf(outer.id(), 0);
        final int mixedContext = table.contextOf(mixed.id(), 0);
        final int transparentContext = table.contextOf(transparent.id(), 0);

        assertAll(
                () -> assertThat(table.marks(mixedContext)).containsExactly(
                        new HygieneTable.Mark(outer.id(), Transparency.OPAQUE),
                        new HygieneTable.Mark(mixed.id(), Transparency.SEMI_OPAQUE)),
                () -> assertThat(table.normalizeToOpaque(mixedContext)).isEqualTo(outerContext),
                () -> assertThat(table.marks(transparentContext)).containsExactly(
                        new HygieneTable.Mark(outer.id(), Transparency.OPAQUE),
                        new HygieneTable.Mark(transparent.id(), Transparency.TRANSPARENT)),
                () -> assertThat(table.normalizeToOpaque(transparentContext)).isEqualTo(outerContext));
    }

    @Test
    @DisplayName("nested argument segments pass the original root context through every expansion")
    void passesArgumentsThroughNestedExpansions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "q"));
        final SourceUnit inner = sources.beginExpansion(root.span(), "inner", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit outer = sources.beginExpansion(root.span(), "outer", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(inner.span(), SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertThat(table.contextOf(outer.id(), 0)).isEqualTo(SyntaxContext.ROOT);
    }

    @Test
    @DisplayName("a resolved-at override wins over argument pass-through and applies the expansion mark")
    void resolvedAtOverridesSegmentRole() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "a"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "d"), "body", null);
        final SourceUnit expansion = sources.beginExpansion(root.span(), "m", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(root.span(), SegmentRole.ARGUMENT, body.span())
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertAll(
                () -> assertThat(table.marks(table.contextOf(expansion.id(), 0))).containsExactly(
                        new HygieneTable.Mark(expansion.id(), Transparency.OPAQUE)),
                () -> assertThat(sources.fileLocation(expansion.span())).isEqualTo(root.span()));
    }

    @Test
    @DisplayName("disabled hygiene uses its call site even when a resolved-at override names a definition context")
    void disabledHygieneIgnoresResolvedAtOverride() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "a"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "d"), "body", null);
        final SourceUnit outer = sources.beginExpansion(root.span(), "outer", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit inner = sources.beginExpansion(root.span(), "inner", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.NONE)
                .appendCopied(root.span(), SegmentRole.ARGUMENT, outer.span())
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertAll(
                () -> assertThat(table.marks(table.contextOf(outer.id(), 0))).containsExactly(
                        new HygieneTable.Mark(outer.id(), Transparency.OPAQUE)),
                () -> assertThat(table.contextOf(inner.id(), 0)).isEqualTo(SyntaxContext.ROOT));
    }

    @Test
    @DisplayName("a copied origin in an unsealed scratch buffer is treated as root")
    void pendingScratchDependencyIsRoot() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final ScratchBuffer scratch = sources.openScratch("pending", null);
        final Span pending = scratch.append("p");
        final SourceUnit expansion = sources.beginExpansion(root.span(), "pending", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(pending, SegmentRole.ARGUMENT)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertThat(table.contextOf(expansion.id(), 0)).isEqualTo(SyntaxContext.ROOT);
    }

    @Test
    @DisplayName("applyMark interns self-normalizing contexts and is idempotent")
    void appliesAndInternsMarks() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit expansion = sources.beginExpansion(root.span(), "mark", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        final int opaque = table.applyMark(SyntaxContext.ROOT, expansion.id(), Transparency.OPAQUE);
        final int afterOpaque = table.size();
        final int sameOpaque = table.applyMark(SyntaxContext.ROOT, expansion.id(), Transparency.OPAQUE);
        final int semi = table.applyMark(SyntaxContext.ROOT, expansion.id(), Transparency.SEMI_OPAQUE);
        final int transparent = table.applyMark(SyntaxContext.ROOT, expansion.id(), Transparency.TRANSPARENT);

        assertAll(
                () -> assertThat(sameOpaque).isEqualTo(opaque),
                () -> assertThat(table.size()).isEqualTo(afterOpaque + 2),
                () -> assertThat(table.normalizeToOpaque(opaque)).isEqualTo(opaque),
                () -> assertThat(table.normalizeToSemiOpaque(opaque)).isEqualTo(opaque),
                () -> assertThat(table.normalizeToOpaque(semi)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.normalizeToSemiOpaque(semi)).isEqualTo(semi),
                () -> assertThat(table.normalizeToOpaque(transparent)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.normalizeToSemiOpaque(transparent)).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(table.parent(opaque)).isEqualTo(SyntaxContext.ROOT));
    }

    @Test
    @DisplayName("source, span, token, context, and mark inputs are validated")
    void validatesInputs() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit expansion = sources.beginExpansion(root.span(), "mark", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final Span tooLong = Span.of(root.id(), 0, 2);
        final TokenBuffer tokens = MiniCpp.tokens("x");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> table.contextOf((SourceId) null, 0))
                        .withMessage("unit"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> table.contextOf((Span) null))
                        .withMessage("location"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> table.contextOf((TokenInput) null, 0))
                        .withMessage("tokens"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.contextOf(SourceId.of(99), 0)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> table.contextOf(root.id(), -1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> table.contextOf(root.id(), 2)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> table.contextOf(tooLong)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> table.contextOf(tokens, -1)),
                () -> assertThatIndexOutOfBoundsException()
                        .isThrownBy(() -> table.contextOf(tokens, tokens.size())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.normalizeToOpaque(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.normalizeToOpaque(table.size())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.normalizeToSemiOpaque(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.normalizeToSemiOpaque(table.size())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.parent(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.parent(table.size())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.marks(-1)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.marks(table.size())),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(-1, expansion.id(), Transparency.SEMI_OPAQUE)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(table.size(), expansion.id(), Transparency.SEMI_OPAQUE)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(0, root.id(), Transparency.OPAQUE)),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(0, SourceId.of(99), Transparency.OPAQUE)),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> table.applyMark(0, null, Transparency.OPAQUE))
                        .withMessage("expansion"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> table.applyMark(0, expansion.id(), null))
                        .withMessage("transparency"));
    }

    @Test
    @DisplayName("applyMark rejects an unallocated context before deriving its call site")
    void applyMarkValidatesContextBeforeCallSiteDerivation() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "y"), "body", null);
        final SourceUnit outer = sources.beginExpansion(root.span(), "outer", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit inner = sources.beginExpansion(outer.span(), "inner", ExpansionKind.FUNCTION_MACRO)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final int unallocated = table.size();

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.applyMark(unallocated, inner.id(), Transparency.SEMI_OPAQUE))
                        .withMessageContaining("syntax context " + unallocated),
                () -> assertThat(table.size()).isEqualTo(1));
    }

    @Test
    @DisplayName("removed and pending queried units are rejected")
    void rejectsUnavailableQueriedUnits() {
        final SourceMap removedSources = SourceMap.create();
        final SourceUnit removed = removedSources.addRoot(SourceText.of("removed", "x"));
        final HygieneTable removedTable = HygieneTable.create(removedSources);
        removedSources.sweep((final SourceUnit ignored) -> false);

        final SourceMap pendingSources = SourceMap.create();
        final ScratchBuffer pending = pendingSources.openScratch("pending", null);
        final HygieneTable pendingTable = HygieneTable.create(pendingSources);

        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> removedTable.contextOf(removed.id(), 0))
                        .withMessageContaining("removed"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> pendingTable.contextOf(pending.unit(), 0))
                        .withMessageContaining("unsealed"));
    }

    @Test
    @DisplayName("token buffers that expose another source lineage are rejected")
    void rejectsCrossLineageTokenBuffer() {
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("main.c", "x"));
        final HygieneTable table = HygieneTable.create(sources);
        final TokenBuffer foreign = MiniCpp.tokens("x");

        assertThatIllegalStateException()
                .isThrownBy(() -> table.contextOf(foreign, 0))
                .withMessageContaining("another source map");
    }

    @Test
    @DisplayName("diagnostic snapshots and mark lists are unmodifiable")
    void returnsUnmodifiableLists() {
        final SourceMap sources = SourceMap.create();
        final HygieneTable table = HygieneTable.create(sources);

        assertAll(
                () -> assertThatThrownBy(() -> table.diagnostics().clear())
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> table.marks(SyntaxContext.ROOT).clear())
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("marks compare, print, and hash deterministically")
    void markIsDeterministicValue() {
        final HygieneTable.Mark mark = new HygieneTable.Mark(SourceId.of(2), Transparency.SEMI_OPAQUE);

        assertAll(
                () -> assertThat(mark).isEqualTo(
                        new HygieneTable.Mark(SourceId.of(2), Transparency.SEMI_OPAQUE)),
                () -> assertThat(mark).isNotEqualTo(
                        new HygieneTable.Mark(SourceId.of(3), Transparency.SEMI_OPAQUE)),
                () -> assertThat(mark.hashCode()).isEqualTo(63),
                () -> assertThat(mark.toString()).isEqualTo(
                        "Mark[expansion=#2, transparency=SEMI_OPAQUE]"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new HygieneTable.Mark(null, Transparency.OPAQUE))
                        .withMessage("expansion"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> new HygieneTable.Mark(SourceId.of(0), null))
                        .withMessage("transparency"));
    }

    @Test
    @DisplayName("mark hashes remain distinct across many expansion and transparency combinations")
    void markHashesRemainApart() {
        final Set<Integer> hashes = new HashSet<>();
        for (int expansion = 0; expansion < 4_096; expansion++) {
            for (final Transparency transparency : Transparency.values()) {
                hashes.add(new HygieneTable.Mark(SourceId.of(expansion), transparency).hashCode());
            }
        }

        assertThat(hashes).hasSize(12_288);
    }

    @Test
    @DisplayName("a live context remains usable after its source expansion is swept")
    void retainsContextsAfterSweep() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        final SourceUnit body = sources.addSynthetic(SourceText.of("<body>", "y"), "body", null);
        final SourceUnit expansion = sources.beginExpansion(root.span(), "m", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(body.span(), SegmentRole.DEFINITION)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);
        final int context = table.contextOf(expansion.id(), 0);
        final List<HygieneTable.Mark> marks = table.marks(context);
        sources.sweep((final SourceUnit ignored) -> false);

        assertAll(
                () -> assertThat(table.marks(context)).isEqualTo(marks),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> table.contextOf(expansion.id(), 0)));
    }

    @Test
    @DisplayName("an expanded-token input from another run is rejected")
    void rejectsCrossLineageExpandedTokens() {
        final SourceMap sources = SourceMap.create();
        sources.addRoot(SourceText.of("main.c", "x"));
        final HygieneTable table = HygieneTable.create(sources);
        final MiniCpp.Run foreign = MiniCpp.run("x", MacroTable.empty());

        assertThatIllegalStateException()
                .isThrownBy(() -> table.contextOf(foreign.output(), 0))
                .withMessageContaining("another source map");
    }

    @Test
    @DisplayName("copying a segmented expansion preserves distinct nested definition and argument contexts")
    void preservesContextsAcrossCopiedSegmentBoundaries() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "foo"));
        final SourceUnit prefix = sources.addSynthetic(SourceText.of("<prefix>", "("), "prefix", null);
        final SourceUnit suffix = sources.addSynthetic(SourceText.of("<suffix>", "bar"), "suffix", null);
        final SourceUnit outer = sources.beginExpansion(root.span(), "m", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(prefix.span(), SegmentRole.DEFINITION)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .appendCopied(suffix.span(), SegmentRole.DEFINITION)
                .finish();
        final SourceUnit inner = sources.beginExpansion(root.span(), "n", ExpansionKind.FUNCTION_MACRO)
                .hygiene(HygieneMode.DEF_SITE)
                .appendCopied(outer.span(), SegmentRole.DEFINITION)
                .finish();
        final HygieneTable table = HygieneTable.create(sources);

        assertAll(
                () -> assertThat(table.marks(table.contextOf(inner.id(), 1))).containsExactly(
                        new HygieneTable.Mark(inner.id(), Transparency.OPAQUE)),
                () -> assertThat(table.marks(table.contextOf(inner.id(), 4))).containsExactly(
                        new HygieneTable.Mark(outer.id(), Transparency.OPAQUE),
                        new HygieneTable.Mark(inner.id(), Transparency.OPAQUE)));
    }

    @Test
    @DisplayName("assembled significant tokens preserve every full-detail expansion context")
    void assemblyPassesContextsThrough() {
        final TokenBuffer body = MiniCpp.tokens("{ int tmp = a; a = b; b = tmp; }");
        final FunctionMacro swap = new FunctionMacro(
                "swap",
                List.of("a", "b"),
                false,
                TokenSlice.of(body, 0, body.size() - 1),
                null,
                HygieneMode.MIXED_SITE);
        final MiniCpp.Run run = MiniCpp.run("tmp swap(tmp, x);", MacroTable.of(List.of(swap)));
        final ExpandedTokens output = run.output();
        final TokenBuffer assembled = output.toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final HygieneTable table = HygieneTable.create(output.sources());
        final int firstDefinition = table.contextOf(output, 3);
        final int firstArgument = table.contextOf(output, 5);
        final int trailingSourceToken = table.contextOf(output, 16);

        int outputIndex = 0;
        boolean foundHygienic = false;
        for (int bufferIndex = 0; bufferIndex < assembled.size(); bufferIndex++) {
            if (assembled.kind(bufferIndex) == MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE)) {
                continue;
            }
            final int outputContext = table.contextOf(output, outputIndex);
            final int assembledContext = table.contextOf(assembled, bufferIndex);
            assertThat(assembledContext).isEqualTo(outputContext);
            foundHygienic |= outputContext != SyntaxContext.ROOT;
            outputIndex++;
        }

        final int matched = outputIndex;
        final boolean sawHygienic = foundHygienic;
        assertAll(
                () -> assertThat(MiniCpp.spellings(output))
                        .isEqualTo("tmp { int tmp = tmp ; tmp = x ; x = tmp ; } ;"),
                () -> assertThat(table.marks(firstDefinition)).containsExactly(
                        new HygieneTable.Mark(SourceId.of(2), Transparency.SEMI_OPAQUE)),
                () -> assertThat(firstArgument).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(trailingSourceToken).isEqualTo(SyntaxContext.ROOT),
                () -> assertThat(matched).isEqualTo(output.size()),
                () -> assertThat(sawHygienic).isTrue());
    }

    @Test
    @DisplayName("reduced provenance records disabled hygiene and every output token derives root")
    void reducedDetailDisablesHygiene() {
        final DetailRun flattened = runSwap(ProvenanceDetail.FLATTENED);
        final DetailRun none = runSwap(ProvenanceDetail.NONE);

        assertAll(
                () -> assertEveryContextIsRoot(flattened.output()),
                () -> assertEveryContextIsRoot(none.output()),
                () -> assertThat(MiniCpp.codes(flattened.diagnostics())).contains("AN0471"),
                () -> assertThat(MiniCpp.codes(none.diagnostics())).contains("AN0471"));
    }

    @Test
    @DisplayName("nested token expansions derive their real call-site and argument contexts")
    void derivesContextsThroughNestedTokenExpansions() {
        final TokenBuffer fBody = MiniCpp.tokens("G(x) y");
        final FunctionMacro f = new FunctionMacro(
                "F",
                List.of("x"),
                false,
                TokenSlice.of(fBody, 0, fBody.size() - 1),
                null,
                HygieneMode.DEF_SITE);
        final TokenBuffer gBody = MiniCpp.tokens("z w");
        final FunctionMacro g = new FunctionMacro(
                "G",
                List.of("z"),
                false,
                TokenSlice.of(gBody, 0, gBody.size() - 1),
                null,
                HygieneMode.MIXED_SITE);
        final ExpandedTokens fgOutput = MiniCpp.run("F(1)", MacroTable.of(List.of(f, g))).output();
        final HygieneTable fgTable = HygieneTable.create(fgOutput.sources());
        final int wContext = fgTable.contextOf(fgOutput, indexOf(fgOutput, "w"));
        final int yContext = fgTable.contextOf(fgOutput, indexOf(fgOutput, "y"));

        final FunctionMacro callSiteG = new FunctionMacro(
                "G",
                List.of("z"),
                false,
                TokenSlice.of(gBody, 0, gBody.size() - 1),
                null,
                HygieneMode.CALL_SITE);
        final ExpandedTokens fgCallSiteOutput = MiniCpp.run(
                "F(1)", MacroTable.of(List.of(f, callSiteG))).output();
        final HygieneTable fgCallSiteTable = HygieneTable.create(fgCallSiteOutput.sources());
        final int callSiteWContext = fgCallSiteTable.contextOf(
                fgCallSiteOutput, indexOf(fgCallSiteOutput, "w"));

        final TokenBuffer oBody = MiniCpp.tokens("P p");
        final ObjectMacro o = new ObjectMacro(
                "O", TokenSlice.of(oBody, 0, oBody.size() - 1), null, HygieneMode.DEF_SITE);
        final TokenBuffer pBody = MiniCpp.tokens("k");
        final ObjectMacro p = new ObjectMacro(
                "P", TokenSlice.of(pBody, 0, pBody.size() - 1), null, HygieneMode.NONE);
        final ExpandedTokens opOutput = MiniCpp.run("O", MacroTable.of(List.of(o, p))).output();
        final HygieneTable opTable = HygieneTable.create(opOutput.sources());
        final int kContext = opTable.contextOf(opOutput, indexOf(opOutput, "k"));

        final TokenBuffer idBody = MiniCpp.tokens("x");
        final FunctionMacro id = new FunctionMacro(
                "ID",
                List.of("x"),
                false,
                TokenSlice.of(idBody, 0, idBody.size() - 1),
                null,
                HygieneMode.DEF_SITE);
        final ExpandedTokens idOutput = MiniCpp.run("ID(ID(q))", MacroTable.of(List.of(id))).output();
        final HygieneTable idTable = HygieneTable.create(idOutput.sources());

        assertAll(
                () -> assertThat(MiniCpp.spellings(fgOutput)).isEqualTo("1 w y"),
                () -> assertThat(fgTable.marks(wContext)).containsExactly(
                        new HygieneTable.Mark(SourceId.of(2), Transparency.OPAQUE),
                        new HygieneTable.Mark(SourceId.of(4), Transparency.SEMI_OPAQUE)),
                () -> assertThat(fgTable.marks(yContext)).containsExactly(
                        new HygieneTable.Mark(SourceId.of(2), Transparency.OPAQUE)),
                () -> assertThat(MiniCpp.spellings(fgCallSiteOutput)).isEqualTo("1 w y"),
                () -> assertThat(fgCallSiteTable.marks(callSiteWContext)).containsExactly(
                        new HygieneTable.Mark(SourceId.of(2), Transparency.OPAQUE),
                        new HygieneTable.Mark(SourceId.of(4), Transparency.TRANSPARENT)),
                () -> assertThat(MiniCpp.spellings(opOutput)).isEqualTo("k p"),
                () -> assertThat(opTable.marks(kContext)).containsExactly(
                        new HygieneTable.Mark(SourceId.of(2), Transparency.OPAQUE)),
                () -> assertThat(MiniCpp.spellings(idOutput)).isEqualTo("q"),
                () -> assertThat(idTable.contextOf(idOutput, indexOf(idOutput, "q")))
                        .isEqualTo(SyntaxContext.ROOT));
    }

    /**
     * Finds the unique output row carrying an expected spelling.
     *
     * @param tokens expanded output to inspect
     * @param spelling expected row spelling
     * @return the matching row index
     * @throws AssertionError if no row carries {@code spelling}
     */
    private static int indexOf(@NotNull final ExpandedTokens tokens, @NotNull final String spelling) {
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.text(index).equals(spelling)) {
                return index;
            }
        }
        throw new AssertionError("missing token spelling " + spelling);
    }

    /**
     * Asserts that every valid offset of a non-expanded unit has the root context.
     *
     * @param table table under test
     * @param unit non-expanded source unit
     */
    private static void assertEveryOffsetIsRoot(@NotNull final HygieneTable table,
            @NotNull final SourceUnit unit) {
        for (int offset = 0; offset <= unit.length(); offset++) {
            assertThat(table.contextOf(unit.id(), offset)).isEqualTo(SyntaxContext.ROOT);
        }
    }

    /**
     * Runs a mixed-site swap macro at one provenance detail.
     *
     * @param detail requested detail
     * @return diagnostics and expanded output
     */
    @NotNull
    private static DetailRun runSwap(@NotNull final ProvenanceDetail detail) {
        final TokenBuffer body = MiniCpp.tokens("{ int tmp = a; a = b; b = tmp; }");
        final FunctionMacro swap = new FunctionMacro(
                "swap",
                List.of("a", "b"),
                false,
                TokenSlice.of(body, 0, body.size() - 1),
                null,
                HygieneMode.MIXED_SITE);
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "tmp swap(tmp, x);"));
        final Diagnostics diagnostics = Diagnostics.create();
        final ExpandedTokens output = processor(detail).run(
                PreprocessRequest.of(root, diagnostics),
                MacroTable.of(List.of(swap)));
        return new DetailRun(diagnostics, output);
    }

    /**
     * Creates the complete token fixture at one provenance detail.
     *
     * @param detail requested detail
     * @return configured token preprocessor
     */
    @NotNull
    private static TokenPreprocessor processor(@NotNull final ProvenanceDetail detail) {
        return TokenPreprocessor.builder(MiniCpp.VOCABULARY, MiniCpp.LEXER)
                .identifiers(KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.IDENT)))
                .parentheses(new BracketPair(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))
                .operators(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.HASH_HASH),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.COMMA))
                .stringize(StringizeRule.cStyle(KindSet.of(
                        MiniCpp.KINDS.kind(MiniCpp.Kind.STRING),
                        MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR))))
                .variadicOptional("__VA_OPT__")
                .definedOperator("defined")
                .detail(detail)
                .build();
    }

    /**
     * Asserts that every token row derives the root context.
     *
     * @param output reduced-detail output
     */
    private static void assertEveryContextIsRoot(@NotNull final ExpandedTokens output) {
        final HygieneTable table = HygieneTable.create(output.sources());
        for (int index = 0; index < output.size(); index++) {
            assertThat(table.contextOf(output, index)).isEqualTo(SyntaxContext.ROOT);
        }
    }

    /**
     * Retains one reduced-detail engine result.
     *
     * @param diagnostics emitted diagnostics
     * @param output expanded token output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record DetailRun(@NotNull Diagnostics diagnostics, @NotNull ExpandedTokens output) {
    }
}

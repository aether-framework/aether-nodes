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

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ExpansionLayout;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.SourceLimits;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies bounded display resolution and strict editable suggestion mapping over real source lineages.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ProvenanceTest {

    @Test
    @DisplayName("included spans stay displayed in the included file and record directive frames")
    void resolvesIncludedSource() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "include"));
        final Span directive = root.span(0, 7);
        final SourceUnit included = sources.addIncluded(
                directive, SourceText.of("included", "value"), ResourceId.virtual("included"));

        final ResolvedSpan resolved = Provenance.resolve(included.span(1, 3), sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(included.span(1, 3)),
                () -> assertThat(resolved.relocated()).isFalse(),
                () -> assertThat(resolved.frames()).containsExactly(
                        new OriginFrame(OriginKind.INCLUDED, directive, null, "included", false)),
                () -> assertThat(resolved.includeFrames()).isSameAs(resolved.frames()),
                () -> assertThat(resolved.expansionFrames()).isEmpty(),
                () -> assertThat(resolved.truncated()).isFalse());
    }

    @Test
    @DisplayName("two inclusions of one resource retain distinct directive sites")
    void distinguishesRepeatedIncludes() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "aa"));
        final ResourceId resource = ResourceId.virtual("same");
        final SourceUnit first = sources.addIncluded(
                root.span(0, 1), SourceText.of("same", "x"), resource);
        final SourceUnit second = sources.addIncluded(
                root.span(1, 2), SourceText.of("same", "x"), resource);

        assertThat(Provenance.resolve(first.span(), sources).frames())
                .isNotEqualTo(Provenance.resolve(second.span(), sources).frames());
    }

    @Test
    @DisplayName("argument text relocates exactly while argument-to-definition ranges use the call site")
    void resolvesExpandedArgumentAndMixedRange() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "argBODY"));
        final Span call = root.span(0, 3);
        final Span definition = root.span(3, 7);
        final SourceUnit expanded = sources.beginExpansion(call, "M", ExpansionKind.FUNCTION_MACRO)
                .definition(definition)
                .appendCopied(root.span(0, 3), SegmentRole.ARGUMENT)
                .appendCopied(root.span(3, 7), SegmentRole.DEFINITION)
                .finish();

        final ResolvedSpan argument = Provenance.resolve(expanded.span(0, 3), sources);
        final ResolvedSpan mixed = Provenance.resolve(expanded.span(2, 4), sources);

        assertAll(
                () -> assertThat(argument.display()).isEqualTo(root.span(0, 3)),
                () -> assertThat(argument.frames()).containsExactly(
                        new OriginFrame(OriginKind.EXPANDED, call, definition, "M", true)),
                () -> assertThat(mixed.display()).isEqualTo(call),
                () -> assertThat(mixed.frames()).containsExactly(
                        new OriginFrame(OriginKind.EXPANDED, call, definition, "M", false)));
    }

    @Test
    @DisplayName("synthetic source follows an optional cause and otherwise remains locationless")
    void resolvesSyntheticSource() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "cause"));
        final SourceUnit caused = sources.addSynthetic(
                SourceText.of("generated", "x"), "generated", root.span(1, 2));
        final SourceUnit uncaused = sources.addSynthetic(
                SourceText.of("detached", "x"), "detached", null);

        final ResolvedSpan withCause = Provenance.resolve(caused.span(), sources);
        final ResolvedSpan withoutCause = Provenance.resolve(uncaused.span(), sources);

        assertAll(
                () -> assertThat(withCause.display()).isEqualTo(root.span(1, 2)),
                () -> assertThat(withCause.frames()).containsExactly(
                        new OriginFrame(OriginKind.SYNTHETIC, root.span(1, 2), null, "generated", false)),
                () -> assertThat(withoutCause.display()).isNull(),
                () -> assertThat(withoutCause.frames()).containsExactly(
                        new OriginFrame(OriginKind.SYNTHETIC, null, null, "detached", false)),
                () -> assertThat(withoutCause.truncated()).isFalse());
    }

    @Test
    @DisplayName("frameless text transforms preserve copied ranges and anchored synthesized joiners")
    void resolvesTextTransformAcrossCopiedSegments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "a\\\nb"));
        final SourceUnit transformed = sources.beginExpansion(
                        root.span(), "logical line", ExpansionKind.TEXT_TRANSFORM)
                .appendCopied(root.span(0, 1), SegmentRole.ARGUMENT)
                .appendSynthesized(" ", Span.empty(root.id(), 1))
                .appendCopied(root.span(3, 4), SegmentRole.ARGUMENT)
                .finish();

        final ResolvedSpan copied = Provenance.resolve(transformed.span(), sources);
        final ResolvedSpan joiner = Provenance.resolve(transformed.span(1, 2), sources);

        assertAll(
                () -> assertThat(copied.display()).isEqualTo(root.span(0, 4)),
                () -> assertThat(copied.frames()).isEmpty(),
                () -> assertThat(copied.relocated()).isTrue(),
                () -> assertThat(joiner.display()).isEqualTo(Span.empty(root.id(), 1)),
                () -> assertThat(joiner.frames()).isEmpty());
    }

    @Test
    @DisplayName("frameless preprocessing across units falls back to the first mapped start")
    void resolvesPreprocessedOutputAcrossUnits() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "ii"));
        final SourceUnit first = sources.addIncluded(
                root.span(0, 1), SourceText.of("first", "a"), ResourceId.virtual("first"));
        final SourceUnit second = sources.addIncluded(
                root.span(1, 2), SourceText.of("second", "b"), ResourceId.virtual("second"));
        final SourceUnit output = sources.beginExpansion(
                        root.span(), "preprocessed", ExpansionKind.PREPROCESSED_OUTPUT)
                .appendCopied(first.span(), SegmentRole.ARGUMENT)
                .appendCopied(second.span(), SegmentRole.ARGUMENT)
                .finish();

        final ResolvedSpan resolved = Provenance.resolve(output.span(), sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(Span.empty(first.id(), 0)),
                () -> assertThat(resolved.frames()).containsExactly(
                        new OriginFrame(OriginKind.INCLUDED, root.span(0, 1), null, "first", false)));
    }

    @Test
    @DisplayName("include directives produced by macros retain traversal frame order")
    void resolvesMacroProducedIncludeDirective() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "INC"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(), "INC", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit included = sources.addIncluded(
                expanded.span(), SourceText.of("hdr.h", "x"), ResourceId.virtual("hdr.h"));

        final ResolvedSpan resolved = Provenance.resolve(included.span(), sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(included.span()),
                () -> assertThat(resolved.frames()).containsExactly(
                        new OriginFrame(OriginKind.INCLUDED, expanded.span(), null, "hdr.h", false),
                        new OriginFrame(OriginKind.EXPANDED, root.span(), null, "INC", true)),
                () -> assertThat(resolved.includeFrames()).containsExactly(
                        new OriginFrame(OriginKind.INCLUDED, expanded.span(), null, "hdr.h", false)),
                () -> assertThat(resolved.expansionFrames()).containsExactly(
                        new OriginFrame(OriginKind.EXPANDED, root.span(), null, "INC", true)));
    }

    @Test
    @DisplayName("an exactly 256-level expansion lineage reaches its editable root")
    void preservesExactExpansionDepthLimit() {
        final SourceMap sources = SourceMap.create(
                SourceLimits.defaults().withMaxExpansionDepth(4096));
        final SourceUnit root = sources.addRoot(SourceText.of("root", "x"));
        SourceUnit current = root;
        for (int depth = 0; depth < 256; depth++) {
            current = sources.beginExpansion(current.span(), "M" + depth, ExpansionKind.OBJECT_MACRO)
                    .appendCopied(current.span(), SegmentRole.ARGUMENT)
                    .finish();
        }

        final ResolvedSpan resolved = Provenance.resolve(current.span(), sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(root.span()),
                () -> assertThat(resolved.frames()).hasSize(256),
                () -> assertThat(resolved.truncated()).isFalse());
    }

    @Test
    @DisplayName("an exactly 256-level include lineage is complete rather than truncated")
    void preservesExactIncludeDepthLimit() {
        final SourceMap sources = SourceMap.create(
                SourceLimits.defaults().withMaxIncludeDepth(4096));
        final SourceUnit root = sources.addRoot(SourceText.of("root", "x"));
        SourceUnit current = root;
        for (int depth = 0; depth < 256; depth++) {
            current = sources.addIncluded(current.span(), SourceText.of("i" + depth, "x"),
                    ResourceId.virtual("include-" + depth));
        }

        final Span anchor = current.span();
        final ResolvedSpan resolved = Provenance.resolve(anchor, sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(anchor),
                () -> assertThat(resolved.frames()).hasSize(256),
                () -> assertThat(resolved.truncated()).isFalse());
    }

    @Test
    @DisplayName("a 300-level expansion lineage stops at 256 frames without recursion")
    void truncatesDeepExpansionLineage() {
        final SourceMap sources = SourceMap.create(
                SourceLimits.defaults().withMaxExpansionDepth(4096));
        SourceUnit current = sources.addRoot(SourceText.of("root", "x"));
        for (int depth = 0; depth < 300; depth++) {
            current = sources.beginExpansion(current.span(), "M" + depth, ExpansionKind.OBJECT_MACRO)
                    .appendCopied(current.span(), SegmentRole.ARGUMENT)
                    .finish();
        }

        final ResolvedSpan resolved = Provenance.resolve(current.span(), sources);

        assertAll(
                () -> assertThat(resolved.display()).isNull(),
                () -> assertThat(resolved.frames()).hasSize(256),
                () -> assertThat(resolved.truncated()).isTrue());
    }

    @Test
    @DisplayName("a 300-level include lineage counts phase-two steps and retains its display span")
    void truncatesDeepIncludeLineage() {
        final SourceMap sources = SourceMap.create(
                SourceLimits.defaults().withMaxIncludeDepth(4096));
        SourceUnit current = sources.addRoot(SourceText.of("root", "x"));
        for (int depth = 0; depth < 300; depth++) {
            current = sources.addIncluded(current.span(), SourceText.of("i" + depth, "x"),
                    ResourceId.virtual("include-" + depth));
        }
        final Span anchor = current.span();

        final ResolvedSpan resolved = Provenance.resolve(anchor, sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(anchor),
                () -> assertThat(resolved.frames()).hasSize(256),
                () -> assertThat(resolved.truncated()).isTrue());
    }

    @Test
    @DisplayName("unknown removed invalid and empty-expansion spans degrade without exceptions")
    void degradesMalformedAndMissingSpans() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "abc"));
        final Span invalid = Span.of(root.id(), 1, 99);
        final SourceUnit emptyExpansion = sources.beginExpansion(
                root.span(0, 1), "empty", ExpansionKind.OTHER).finish();
        final ResolvedSpan empty = Provenance.resolve(emptyExpansion.span(), sources);
        final ResolvedSpan unknown = Provenance.resolve(Span.empty(SourceId.of(999), 0), sources);
        final SourceMap removedSources = SourceMap.create();
        final SourceUnit removed = removedSources.addRoot(SourceText.of("removed", "x"));
        removedSources.sweep((final SourceUnit ignored) -> false);
        final ResolvedSpan removedResult = Provenance.resolve(removed.span(), removedSources);

        assertAll(
                () -> assertThat(Provenance.resolve(invalid, sources).display()).isEqualTo(invalid),
                () -> assertThat(empty.display()).isEqualTo(root.span(0, 1)),
                () -> assertThat(unknown.display()).isNull(),
                () -> assertThat(unknown.frames()).isEmpty(),
                () -> assertThat(unknown.truncated()).isFalse(),
                () -> assertThat(removedResult.display()).isNull(),
                () -> assertThat(Provenance.isEditable(removed.id(), removedSources)).isFalse());
    }

    @Test
    @DisplayName("malformed expanded spans clamp to their mapped editable range")
    void resolvesMalformedExpandedSpan() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "abc"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(), "M", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        final ResolvedSpan resolved = Provenance.resolve(Span.of(expanded.id(), 0, 999), sources);

        assertThat(resolved.display()).isEqualTo(root.span());
    }

    @Test
    @DisplayName("one-to-one synthesized segments use the call site while anchored joins use the anchor")
    void distinguishesOneToOneAndAnchoredSynthesizedSegments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "xy"));
        final SourceUnit oneToOne = sources.beginExpansion(
                        root.span(1, 2), "equal", ExpansionKind.OTHER)
                .appendSynthesized("x", root.span(0, 1))
                .finish();
        final SourceUnit anchored = sources.beginExpansion(
                        root.span(1, 2), "join", ExpansionKind.OTHER)
                .appendSynthesized("_", Span.empty(root.id(), 0))
                .finish();

        final ResolvedSpan equal = Provenance.resolve(oneToOne.span(), sources);
        final ResolvedSpan joined = Provenance.resolve(anchored.span(), sources);

        assertAll(
                () -> assertThat(equal.display()).isEqualTo(root.span(1, 2)),
                () -> assertThat(equal.frames()).containsExactly(
                        new OriginFrame(OriginKind.EXPANDED, root.span(1, 2), null, "equal", false)),
                () -> assertThat(joined.display()).isEqualTo(Span.empty(root.id(), 0)),
                () -> assertThat(joined.frames()).containsExactly(
                        new OriginFrame(OriginKind.EXPANDED, root.span(1, 2), null, "join", true)));
    }

    @Test
    @DisplayName("suggestions map only exact argument spellings and preserve metadata")
    void mapsArgumentSuggestions() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "argBODY"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(0, 3), "M", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(0, 3), SegmentRole.ARGUMENT)
                .appendCopied(root.span(3, 7), SegmentRole.DEFINITION)
                .finish();
        final Suggestion argument = Suggestion.of(
                        Message.text("replace"), Applicability.MACHINE_APPLICABLE,
                        List.of(TextEdit.replace(expanded.span(1, 2), "X")))
                .withStyle(SuggestionStyle.DIFF);
        final Suggestion definition = Suggestion.of(
                Message.text("replace body"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(expanded.span(4, 5), "X")));

        final Suggestion mapped = Provenance.mapToEditable(argument, sources);

        assertAll(
                () -> assertThat(mapped).isNotNull(),
                () -> assertThat(mapped.edits()).containsExactly(TextEdit.replace(root.span(1, 2), "X")),
                () -> assertThat(mapped.message()).isSameAs(argument.message()),
                () -> assertThat(mapped.applicability()).isEqualTo(Applicability.MACHINE_APPLICABLE),
                () -> assertThat(mapped.style()).isEqualTo(SuggestionStyle.DIFF),
                () -> assertThat(Provenance.mapToEditable(definition, sources)).isNull());
    }

    @Test
    @DisplayName("mapping rejects synthetic steps and edit overlap introduced by relocation")
    void rejectsUnsafeSuggestionMappings() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "abc"));
        final SourceUnit first = sources.beginExpansion(
                        root.span(), "first", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit second = sources.beginExpansion(
                        root.span(), "second", ExpansionKind.FUNCTION_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit synthetic = sources.addSynthetic(
                SourceText.of("synthetic", "x"), "synthetic", root.span(0, 1));
        final Suggestion overlap = Suggestion.of(
                Message.text("both"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(first.span(0, 2), "x"),
                        TextEdit.replace(second.span(1, 3), "y")));
        final Suggestion syntheticEdit = Suggestion.of(
                Message.text("synthetic"), Applicability.MAYBE_INCORRECT,
                List.of(TextEdit.replace(synthetic.span(), "y")));

        assertAll(
                () -> assertThat(Provenance.mapToEditable(overlap, sources)).isNull(),
                () -> assertThat(Provenance.mapToEditable(syntheticEdit, sources)).isNull());
    }

    @Test
    @DisplayName("editability distinguishes roots includes derived text unknown ids and removed ids")
    void reportsEditabilityWithoutThrowing() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "x"));
        final SourceUnit included = sources.addIncluded(
                root.span(), SourceText.of("included", "x"), ResourceId.virtual("included"));
        final SourceUnit expanded = sources.beginExpansion(
                        root.span(), "M", ExpansionKind.OBJECT_MACRO)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();
        final SourceUnit synthetic = sources.addSynthetic(
                SourceText.of("synthetic", "x"), "synthetic", root.span());

        assertAll(
                () -> assertThat(Provenance.isEditable(root.id(), sources)).isTrue(),
                () -> assertThat(Provenance.isEditable(included.id(), sources)).isTrue(),
                () -> assertThat(Provenance.isEditable(expanded.id(), sources)).isFalse(),
                () -> assertThat(Provenance.isEditable(synthetic.id(), sources)).isFalse(),
                () -> assertThat(Provenance.isEditable(SourceId.of(99), sources)).isFalse());
    }

    @Test
    @DisplayName("resolution does not materialize virtual expansion text")
    void doesNotMaterializeVirtualText() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "x"));
        final SourceUnit virtual = sources.beginExpansion(
                        root.span(), "virtual", ExpansionKind.OBJECT_MACRO)
                .layout(ExpansionLayout.VIRTUAL)
                .appendCopied(root.span(), SegmentRole.ARGUMENT)
                .finish();

        final ResolvedSpan resolved = Provenance.resolve(virtual.span(), sources);

        assertAll(
                () -> assertThat(resolved.display()).isEqualTo(root.span()),
                () -> assertThat(virtual.isMaterialized()).isFalse());
    }

    @Test
    @DisplayName("all public methods reject null arguments with parameter names")
    void rejectsNullArguments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("root", "x"));
        final Suggestion suggestion = Suggestion.replace(root.span(), "y", "replace");

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Provenance.resolve(null, sources)).withMessage("span"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Provenance.resolve(root.span(), null)).withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Provenance.mapToEditable(null, sources)).withMessage("suggestion"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Provenance.mapToEditable(suggestion, null)).withMessage("sources"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> Provenance.isEditable(null, sources)).withMessage("unit"));
    }
}

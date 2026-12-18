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

import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.token.ExpandedTokens;
import de.splatgames.aether.nodes.preprocess.token.MiniCpp;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SegmentRole;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies hard walk limits, downward depth limits, and large output scans without recursive traversal.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExpansionNavigatorDeepTest {

    @Test
    @DisplayName("strict editable walks accept 65536 links and reject the next link")
    void enforcesStrictWalkStepBound() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        Span previous = root.span();
        Span atLimit = null;
        Span overLimit = null;
        for (int link = 1; link <= 65_537; link++) {
            final SourceUnit expanded = sources.beginExpansion(
                            root.span(), "F" + link, ExpansionKind.FUNCTION_MACRO)
                    .appendCopied(previous, SegmentRole.ARGUMENT)
                    .finish();
            previous = expanded.span();
            if (link == 65_536) {
                atLimit = previous;
            } else if (link == 65_537) {
                overLimit = previous;
            }
        }
        final Span accepted = atLimit;
        final Span rejected = overLimit;
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(accepted)).isEqualTo(root.span()),
                () -> assertThat(navigator.editableOrigin(rejected)).isNull(),
                () -> assertThat(navigator.renameFeasibility(List.of(rejected)))
                        .isEqualTo(new RenameFeasibility.Rejected(
                                rejected, null, RejectReason.NOT_EDITABLE)));
    }

    @Test
    @DisplayName("downward mapping stops at the configured depth while upward mapping continues")
    void separatesDownwardLevelAndUpwardStepBounds() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(SourceText.of("main.c", "x"));
        Span previous = root.span();
        for (int link = 1; link <= 300; link++) {
            previous = sources.beginExpansion(root.span(), "F" + link, ExpansionKind.FUNCTION_MACRO)
                    .appendCopied(previous, SegmentRole.ARGUMENT)
                    .finish()
                    .span();
        }
        final Span last = previous;
        final ExpansionNavigator navigator = ExpansionNavigator.of(sources);

        assertAll(
                () -> assertThat(navigator.editableOrigin(last)).isEqualTo(root.span()),
                () -> assertThat(navigator.expandedOccurrences(root.span())).hasSize(256));
    }

    @Test
    @DisplayName("large token output filtering and rename preserve all 5000 ordered edits")
    void scansLargeTokenOutput() {
        final StringBuilder source = new StringBuilder("#define ID(x) x\n");
        source.append("ID(v)\n".repeat(5_000));
        final MiniCpp.Run run = MiniCpp.run(
                MiniCpp.directiveBuilder().detail(ProvenanceDetail.FULL), source.toString(), Map.of());
        final ExpandedTokens output = run.output();
        final TokenBuffer assembly = output.toTokenBuffer(MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE));
        final List<Span> occurrences = tokenSpans(assembly, "v");
        final ExpansionNavigator navigator = ExpansionNavigator.of(output.sources());
        final Span middleSpelling = run.root().span(15_019, 15_020);
        final RenameFeasibility feasibility = navigator.renameFeasibility(occurrences);

        assertThat(feasibility).isInstanceOfSatisfying(
                RenameFeasibility.Allowed.class,
                allowed -> assertAll(
                        () -> assertThat(occurrences).hasSize(5_000),
                        () -> assertThat(navigator.expandedOccurrences(middleSpelling, output))
                                .containsExactly(output.location(2_500)),
                        () -> assertThat(allowed.edits()).hasSize(5_000),
                        () -> assertThat(allowed.edits().getFirst()).isEqualTo(run.root().span(19, 20)),
                        () -> assertThat(allowed.edits().get(2_500)).isEqualTo(middleSpelling),
                        () -> assertThat(allowed.edits().getLast()).isEqualTo(run.root().span(30_013, 30_014)),
                        () -> assertThat(allowed.edits())
                                .isSortedAccordingTo(ExpansionNavigatorDeepTest::compareSpans)));
    }

    /**
     * Collects exact matching token spans from one parser-input buffer.
     *
     * @param buffer parser input
     * @param symbol exact token spelling
     * @return matching spans in token order
     */
    @NotNull
    private static List<Span> tokenSpans(@NotNull final TokenBuffer buffer, @NotNull final String symbol) {
        final ArrayList<Span> result = new ArrayList<>();
        for (int index = 0; index < buffer.size() - 1; index++) {
            if (buffer.text(index).equals(symbol)) {
                result.add(buffer.span(index));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Compares spans by source-unit index, start, and end.
     *
     * @param left first span
     * @param right second span
     * @return deterministic ordering result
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
}

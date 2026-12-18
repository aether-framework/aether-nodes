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

package de.splatgames.aether.nodes.preprocess.pattern;

import de.splatgames.aether.nodes.preprocess.OverflowAction;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.source.ExpansionKind;
import de.splatgames.aether.nodes.source.ProvenanceDetail;
import de.splatgames.aether.nodes.source.SourceOrigin;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies pattern-macro detail metamorphism, provenance kinds, and mixed-site hygiene roles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PatternDetailTest {

    @Test
    @DisplayName("all provenance detail modes preserve pattern expansion kinds and spellings")
    void preservesTokensAcrossDetailModes() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", "definition $x"));
        final MiniRules.Run full = run(macro, ProvenanceDetail.FULL);
        final MiniRules.Run flattened = run(macro, ProvenanceDetail.FLATTENED);
        final MiniRules.Run none = run(macro, ProvenanceDetail.NONE);

        assertAll(
                () -> assertThat(tokenKinds(flattened)).isEqualTo(tokenKinds(full)),
                () -> assertThat(tokenKinds(none)).isEqualTo(tokenKinds(full)),
                () -> assertThat(tokenTexts(flattened)).isEqualTo(tokenTexts(full)),
                () -> assertThat(tokenTexts(none)).isEqualTo(tokenTexts(full)),
                () -> assertThat(expansionKinds(full)).contains(ExpansionKind.PATTERN_MACRO),
                () -> assertThat(expansionKinds(flattened)).contains(ExpansionKind.PATTERN_MACRO),
                () -> assertThat(expansionKinds(none)).isEmpty(),
                () -> assertThat(MiniRules.codes(full.diagnostics())).isEmpty(),
                () -> assertThat(MiniRules.codes(flattened.diagnostics())).containsExactly("AN0471"),
                () -> assertThat(MiniRules.codes(none.diagnostics())).containsExactly("AN0471"));
    }

    @Test
    @DisplayName("recursive pattern rescanning preserves spellings across provenance detail modes")
    void preservesRecursiveTokensAcrossDetailModes() {
        final PatternMacro macro = MiniRules.macro(
                "m",
                MiniRules.rule("", "zero"),
                MiniRules.rule("$x:tt $($rest:tt)*", "one m ( $($rest)* )"));
        final MiniRules.Run full = run(macro, ProvenanceDetail.FULL, "m(a b)");
        final MiniRules.Run flattened = run(macro, ProvenanceDetail.FLATTENED, "m(a b)");
        final MiniRules.Run none = run(macro, ProvenanceDetail.NONE, "m(a b)");

        assertAll(
                () -> assertThat(tokenKinds(flattened)).isEqualTo(tokenKinds(full)),
                () -> assertThat(tokenKinds(none)).isEqualTo(tokenKinds(full)),
                () -> assertThat(tokenTexts(full)).containsExactly("one", "one", "zero"),
                () -> assertThat(tokenTexts(flattened)).isEqualTo(tokenTexts(full)),
                () -> assertThat(tokenTexts(none)).isEqualTo(tokenTexts(full)));
    }

    @Test
    @DisplayName("mixed-site definition tokens are marked while argument tokens retain root context")
    void derivesHygieneFromSegmentRoles() {
        final PatternMacro macro = MiniRules.macro("m", MiniRules.rule("$x:tt", "definition $x"));
        final MiniRules.Run run = run(macro, ProvenanceDetail.FULL);
        final HygieneTable hygiene = HygieneTable.create(run.output().sources());

        assertAll(
                () -> assertThat(hygiene.contextOf(run.output(), 0)).isNotEqualTo(SyntaxContext.ROOT),
                () -> assertThat(hygiene.contextOf(run.output(), 1)).isEqualTo(SyntaxContext.ROOT));
    }

    /**
     * Runs one macro under an explicit provenance detail mode.
     *
     * @param macro pattern macro
     * @param detail provenance detail
     * @return completed fixture run
     */
    @NotNull
    private static MiniRules.Run run(@NotNull final PatternMacro macro,
            @NotNull final ProvenanceDetail detail) {
        return run(macro, detail, "m(argument)");
    }

    /**
     * Runs one macro under an explicit provenance detail mode and source text.
     *
     * @param macro pattern macro
     * @param detail provenance detail
     * @param source complete invocation source
     * @return completed fixture run
     */
    @NotNull
    private static MiniRules.Run run(@NotNull final PatternMacro macro,
            @NotNull final ProvenanceDetail detail,
            @NotNull final String source) {
        return MiniRules.run(MiniRules.engine(
                PreprocessLimits.defaults(), OverflowAction.ABORT, detail, macro), source);
    }

    /**
     * Collects non-EOF output kind names.
     *
     * @param run completed run
     * @return kind names in output order
     */
    @NotNull
    private static List<String> tokenKinds(@NotNull final MiniRules.Run run) {
        return IntStream.range(0, run.output().size() - 1)
                .mapToObj(index -> run.output().kind(index).name())
                .toList();
    }

    /**
     * Collects non-EOF output spellings.
     *
     * @param run completed run
     * @return spellings in output order
     */
    @NotNull
    private static List<String> tokenTexts(@NotNull final MiniRules.Run run) {
        return IntStream.range(0, run.output().size() - 1)
                .mapToObj(run.output()::text)
                .toList();
    }

    /**
     * Collects all expansion kinds in source-unit order.
     *
     * @param run completed run
     * @return expansion kinds
     */
    @NotNull
    private static List<ExpansionKind> expansionKinds(@NotNull final MiniRules.Run run) {
        return run.output().sources().units().stream()
                .map(SourceUnit::origin)
                .filter(SourceOrigin.Expanded.class::isInstance)
                .map(SourceOrigin.Expanded.class::cast)
                .map(SourceOrigin.Expanded::kind)
                .toList();
    }
}

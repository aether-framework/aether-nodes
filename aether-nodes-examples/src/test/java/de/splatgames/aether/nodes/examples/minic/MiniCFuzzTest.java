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

package de.splatgames.aether.nodes.examples.minic;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.preprocess.PreprocessLimits;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Fuzzes bounded preprocessing, lossless parsing, hygiene, analysis and rendering as one total pipeline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniCFuzzTest {

    /**
     * Maximum UTF-16 input length admitted by replay and fuzzing.
     */
    private static final int MAX_INPUT_LENGTH = 2_048;

    @FuzzTest
    @DisplayName("all bounded MiniC strings survive the complete lossless front-end pipeline")
    void frontEndIsTotalAndLossless(@NotNull final FuzzedDataProvider data) {
        final String text = data.consumeRemainingAsString();
        if (text.length() > MAX_INPUT_LENGTH) {
            return;
        }

        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("fuzz.c", text), ResourceId.parse("mem:/fuzz.c"));
        final Diagnostics diagnostics = Diagnostics.create();
        final PreprocessRequest request = PreprocessRequest.of(root, diagnostics)
                .withResolver(ResourceResolvers.denyAll());
        final MiniCFrontEnd frontEnd = MiniCFrontEnd.hygienic()
                .withMacros(PatternMacros.table())
                .withLimits(PreprocessLimits.defaults()
                        .withMaxSteps(100_000)
                        .withMaxOutputTokens(100_000)
                        .withMaxExpansionDepth(64));
        final MiniCFrontEnd.Parsed parsed = frontEnd.parse(request);
        final TokenBuffer tokens = parsed.tokens();
        final HygieneTable table = HygieneTable.create(sources);

        assertEquals(tokens.unit().text().asString(), parsed.tree().text());
        for (int index = 0; index < tokens.size(); index++) {
            if (tokens.kind(index).equals(MiniCKind.KINDS.kind(MiniCKind.IDENT))) {
                table.contextOf(tokens.span(index));
            }
        }
        final MiniScopeGraph scopes = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
        final DiagnosticList completed = diagnostics.finish();

        assertNotNull(scopes);
        assertNotNull(MiniCFrontEnd.LANGUAGE.render(completed, sources));
        assertEquals(0L, completed.all().stream()
                .filter(diagnostic -> diagnostic.severity() == Severity.BUG)
                .count());
        assertEquals(0L, completed.all().stream()
                .filter(diagnostic -> diagnostic.code().id().equals("AN0290"))
                .count());
    }
}

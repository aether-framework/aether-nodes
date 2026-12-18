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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.preprocess.hygiene.HygieneTable;
import de.splatgames.aether.nodes.preprocess.ide.ExpansionNavigator;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.dump.Dumps;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Runs the committed MiniC corpus against tree, navigation and human-diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MiniCGoldenTest {

    /**
     * Root of the committed source corpus and its adjacent snapshots.
     */
    @NotNull
    private static final Path CORPUS = Path.of("src/test/resources/examples/minic");

    @TestFactory
    @DisplayName("MiniC corpus inputs match lossless, navigation and diagnostic snapshots")
    @NotNull
    Stream<DynamicNode> golden() throws IOException {
        final Map<String, String> headers = MiniCTesting.headers();
        final GoldenDirectory directory = GoldenDirectory.of(CORPUS, ".c")
                .snapshot("tree", input -> Dumps.tree(run(input, headers).parsed().tree()))
                .snapshot("expanded", input -> run(input, headers).parsed().tokens().unit().text().asString())
                .snapshot("names", input -> names(run(input, headers)))
                .snapshot("human", input -> run(input, headers).rendered())
                .check((name, input) -> assertLossless(run(input, headers)))
                .errorPredicate(input -> run(input, headers).diagnostics().hasErrors());
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Executes preprocessing, parsing and one-module name resolution.
     *
     * @param input complete root input
     * @param headers committed include fixtures
     * @return finished run including rendered diagnostics
     */
    @NotNull
    private static Run run(@NotNull final String input,
            @NotNull final Map<String, String> headers) {
        final Diagnostics diagnostics = Diagnostics.create();
        final MiniCFrontEnd.Parsed parsed = MiniCTesting.parse(
                MiniCFrontEnd.hygienic().withMacros(PatternMacros.table()),
                "main.c", input, headers, diagnostics);
        final HygieneTable table = HygieneTable.create(parsed.sources());
        final MiniScopeGraph scopes = MiniScopeGraph.build(
                List.of(new MiniScopeGraph.Module("main", parsed.tree())),
                table, MiniCFrontEnd.hygiene(table), diagnostics, Cancellation.NONE);
        final DiagnosticList completed = diagnostics.finish();
        return new Run(
                parsed,
                scopes,
                completed,
                MiniCFrontEnd.LANGUAGE.render(completed, parsed.sources()));
    }

    /**
     * Formats resolved bindings after navigation through preprocessing provenance.
     *
     * @param run finished MiniC run
     * @return one stable line per source-ordered binding
     */
    @NotNull
    private static String names(@NotNull final Run run) {
        final ExpansionNavigator navigator = ExpansionNavigator.of(run.parsed().sources());
        final StringBuilder result = new StringBuilder();
        for (final MiniScopeGraph.Binding binding : run.scopes().bindings()) {
            result.append(binding.name().text())
                    .append(' ')
                    .append(format(run.parsed().sources(), navigator.navigationTarget(binding.reference())))
                    .append(" -> ");
            if (binding.target() == null) {
                result.append("unresolved");
            } else {
                result.append(format(
                        run.parsed().sources(),
                        navigator.navigationTarget(binding.target().span())));
            }
            result.append('\n');
        }
        return result.toString();
    }

    /**
     * Formats one navigated source span with its source-unit display name.
     *
     * @param sources source-map lineage
     * @param span navigated span
     * @return stable unit-name and range text
     */
    @NotNull
    private static String format(@NotNull final SourceMap sources,
            @NotNull final Span span) {
        final SourceUnit unit = sources.unit(span.unit());
        return unit.name() + '@' + span.start() + ".." + span.end();
    }

    /**
     * Verifies that the tree reproduces its exact preprocessed assembly.
     *
     * @param run finished MiniC run
     */
    private static void assertLossless(@NotNull final Run run) {
        assertEquals(run.parsed().tokens().unit().text().asString(), run.parsed().tree().text());
    }

    /**
     * Holds one finished corpus execution.
     *
     * @param parsed preprocessing and syntax result
     * @param scopes completed one-module resolution
     * @param diagnostics finished immutable diagnostics
     * @param rendered human diagnostic rendering
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Run(@NotNull MiniCFrontEnd.Parsed parsed,
            @NotNull MiniScopeGraph scopes,
            @NotNull DiagnosticList diagnostics,
            @NotNull String rendered) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Run {
            Objects.requireNonNull(parsed, "parsed");
            Objects.requireNonNull(scopes, "scopes");
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(rendered, "rendered");
        }
    }
}

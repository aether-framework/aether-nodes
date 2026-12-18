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

package de.splatgames.aether.nodes.examples.conf.script;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.runtime.EvaluationResult;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.capability.CapabilitySet;
import de.splatgames.aether.nodes.runtime.capability.GuestOutput;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.testkit.corpus.GoldenDirectory;
import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.TestFactory;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Runs committed computed-script examples against their value, output and diagnostic snapshots.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfScriptsGoldenTest {

    /**
     * Corpus execution limits selected to distinguish depth and step failures.
     */
    @NotNull
    private static final ExecutionLimits LIMITS = ExecutionLimits.RESTRICTIVE
            .withMaxSteps(100_000)
            .withMaxCallDepth(200)
            .withDeadline(null);

    @TestFactory
    @DisplayName("computed-script golden inputs match their committed output")
    @NotNull
    Stream<DynamicNode> golden() {
        final GoldenDirectory directory = GoldenDirectory.of(
                        Path.of("src/test/resources/examples/confscript"), ".script")
                .snapshot("out", ConfScriptsGoldenTest::render)
                .errorPredicate(input -> execute(input).diagnostics().hasErrors());
        return AetherDynamicTests.golden(directory);
    }

    /**
     * Renders guest output, completed values and diagnostics in their deterministic order.
     *
     * @param input complete script text
     * @return stable golden snapshot text
     */
    @NotNull
    private static String render(@NotNull final String input) {
        final Execution execution = execute(input);
        final String values = execution.result() instanceof final EvaluationResult.Completed<Map<String, Object>> done
                ? ConfScripts.format(done.value())
                : "";
        return execution.output() + values
                + ConfScripts.LANGUAGE.render(execution.diagnostics(), execution.sources());
    }

    /**
     * Executes one corpus script with deterministic bindings and output capture.
     *
     * @param input complete script text
     * @return complete execution observations
     */
    @NotNull
    private static Execution execute(@NotNull final String input) {
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(
                SourceText.of("golden.script", input), ResourceId.parse("mem:/golden.script"));
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final StringBuilder output = new StringBuilder();
        final ConfScripts.Program program = ConfScripts.compile(
                unit, bindings(), diagnostics, Cancellation.NONE);
        EvaluationResult<Map<String, Object>> result = null;
        if (program != null) {
            final CapabilitySet capabilities = CapabilitySet.builder()
                    .grant(GuestOutput.class, GuestOutput.to(output))
                    .build();
            result = ConfScripts.run(program, LIMITS, capabilities, Cancellation.NONE);
            ConfScripts.report(result, diagnostics);
        }
        return new Execution(sources, result, diagnostics.finish(), output.toString());
    }

    /**
     * Returns the ordinary host bindings used by every corpus case.
     *
     * @return stable scalar bindings
     */
    @NotNull
    private static Map<String, Object> bindings() {
        final LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        result.put("server.host", "example.org");
        result.put("server.port", 8080L);
        result.put("debug", false);
        return Map.copyOf(result);
    }

    /**
     * Retains deterministic corpus observations.
     *
     * @param sources script source lineage
     * @param result optional evaluator result
     * @param diagnostics finished diagnostics
     * @param output guest output text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Execution(@NotNull SourceMap sources,
            @Nullable EvaluationResult<Map<String, Object>> result,
            @NotNull DiagnosticList diagnostics,
            @NotNull String output) {
    }
}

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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Fuzzes bounded script compilation, evaluation, reporting and diagnostic rendering as one total pipeline.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ConfScriptsFuzzTest {

    /**
     * Maximum UTF-16 script length admitted by replay and fuzzing.
     */
    private static final int MAX_INPUT_LENGTH = 4_096;

    /**
     * Host bindings that let the committed configuration script reach evaluation.
     */
    @NotNull
    private static final Map<String, Object> BINDINGS = Map.of(
            "server.host", "example.org",
            "server.port", 8080L,
            "debug", false);

    /**
     * Bounded deterministic limits for potentially recursive generated scripts.
     */
    @NotNull
    private static final ExecutionLimits LIMITS = ExecutionLimits.RESTRICTIVE
            .withMaxSteps(20_000)
            .withMaxCallDepth(64)
            .withDeadline(null);

    /**
     * Resource directory populated by Jazzer and the explicit regression replay.
     */
    @NotNull
    private static final String SEED_DIRECTORY =
            "de/splatgames/aether/nodes/examples/conf/script/"
                    + "ConfScriptsFuzzTestInputs/compileAndRunNeverThrow/";

    @FuzzTest
    @DisplayName("bounded script bytes compile and run without throwing")
    void compileAndRunNeverThrow(@NotNull final FuzzedDataProvider data) {
        runOracle(data.consumeRemainingAsBytes());
    }

    @Test
    @DisplayName("the six committed raw seeds pass the same oracle without Jazzer internals")
    void committedSeedsPassTheOracle() throws IOException {
        for (int index = 1; index <= 6; index++) {
            runOracle(readSeed("seed-" + index));
        }
    }

    /**
     * Decodes one raw byte sequence and checks the complete bounded script pipeline.
     *
     * @param input raw fuzz bytes
     */
    private static void runOracle(@NotNull final byte[] input) {
        final String text = new String(input, StandardCharsets.UTF_8);
        if (text.length() > MAX_INPUT_LENGTH) {
            return;
        }
        final SourceMap sources = SourceMap.create(ConfScripts.LANGUAGE.sourceLimits());
        final SourceUnit unit = sources.addRoot(
                SourceText.of("fuzz.script", text), ResourceId.parse("mem:/fuzz.script"));
        final Diagnostics diagnostics = ConfScripts.LANGUAGE.newDiagnostics();
        final ConfScripts.Program program = ConfScripts.compile(
                unit, BINDINGS, diagnostics, Cancellation.NONE);
        assertEquals(program == null, diagnostics.hasErrors());
        if (program != null) {
            final CapabilitySet capabilities = CapabilitySet.builder()
                    .grant(GuestOutput.class, GuestOutput.discarding())
                    .build();
            final EvaluationResult<Map<String, Object>> result = ConfScripts.run(
                    program, LIMITS, capabilities, Cancellation.NONE);
            assertEquals(result instanceof EvaluationResult.Completed<?>,
                    ConfScripts.report(result, diagnostics));
            if (result instanceof final EvaluationResult.Completed<Map<String, Object>> completed) {
                assertEquals(program.names(), List.copyOf(completed.value().keySet()));
                assertTrue(completed.value().values().stream().allMatch(
                        value -> value instanceof Long || value instanceof String || value instanceof Boolean));
            }
        }
        final DiagnosticList finished = diagnostics.finish();
        ConfScripts.LANGUAGE.render(finished, sources);
    }

    /**
     * Reads one committed seed as raw bytes without loading the Jazzer driver implementation.
     *
     * @param name seed resource name
     * @return exact resource bytes
     * @throws IOException if the resource cannot be read
     */
    private static byte @NotNull [] readSeed(@NotNull final String name) throws IOException {
        try (InputStream input = ConfScriptsFuzzTest.class.getClassLoader()
                .getResourceAsStream(SEED_DIRECTORY + name)) {
            return Objects.requireNonNull(input, "missing fuzz seed " + name).readAllBytes();
        }
    }
}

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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.ErrorPolicy;
import de.splatgames.aether.nodes.pipeline.Phase;
import de.splatgames.aether.nodes.pipeline.Pipeline;
import de.splatgames.aether.nodes.pipeline.PipelineException;
import de.splatgames.aether.nodes.pipeline.PipelineListener;
import de.splatgames.aether.nodes.pipeline.PipelineResult;
import de.splatgames.aether.nodes.pipeline.RunOptions;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Supplies complete linear-pipeline examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PipelineSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private PipelineSnippets() {
    }

    /**
     * Runs a two-phase typed chain.
     *
     * @return {@code 6}
     */
    public static int pipelineRun() {
        // @formatter:off
        // @start region="pipelineRun"
        final Pipeline<String, Integer> pipeline = Pipeline
                .<String, String>start("trim", (context, input) -> input.trim())
                .then("length", (context, input) -> input.length());
        final PipelineResult<Integer> result = pipeline.run("  source  ");
        return result.isCompleted() ? result.output() : -1;
        // @end
        // @formatter:on
    }

    /**
     * Runs one per-unit phase through a caller-owned virtual-thread executor.
     *
     * @return {@code "COMPLETED:[1, 3, 2]"}
     */
    @NotNull
    public static String pipelineForEach() {
        // @formatter:off
        // @start region="pipelineForEach"
        final Phase<List<String>, List<Integer>> measure =
                Phase.forEach("measure", (context, input) -> input.length());
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final PipelineResult<List<Integer>> result = Pipeline.start(measure).run(
                    List.of("a", "bbb", "cc"), RunOptions.defaults().withExecutor(executor));
            return result.status() + ":" + result.output();
        }
        // @end
        // @formatter:on
    }

    /**
     * Builds a reusable descriptor with explicit error and dump settings.
     *
     * @return {@code "parse"}
     */
    @NotNull
    public static String phaseDescriptor() {
        // @formatter:off
        // @start region="phaseDescriptor"
        final Phase<String, Integer> parse = Phase
                .<String, Integer>of("parse", (context, input) -> Integer.parseInt(input))
                .withErrorPolicy(ErrorPolicy.CONTINUE)
                .withDumper((artifact, out) -> out.append(Integer.toString(artifact)));
        final Pipeline<String, Integer> pipeline = Pipeline.start(parse);
        return pipeline.phaseNames().get(0);
        // @end
        // @formatter:on
    }

    /**
     * Completes after a recoverable error and retains that diagnostic.
     *
     * @return {@code "COMPLETED:true"}
     */
    @NotNull
    public static String pipelineContinue() {
        // @formatter:off
        // @start region="pipelineContinue"
        final Phase<String, String> validate = Phase.<String, String>of("validate", (context, input) -> {
            context.diagnostics().error("invalid but recoverable input");
            return input.trim();
        }).withErrorPolicy(ErrorPolicy.CONTINUE);
        final PipelineResult<Integer> result = Pipeline.start(validate)
                .then("measure", (context, input) -> input.length())
                .run("  value  ");
        return result.status() + ":" + result.diagnostics().hasErrors();
        // @end
        // @formatter:on
    }

    /**
     * Selects diagnostics, one dump and one listener for a run.
     *
     * @return {@code "source"}
     */
    @NotNull
    public static String pipelineDump() {
        // @formatter:off
        // @start region="pipelineDump"
        final StringBuilder dumped = new StringBuilder();
        final PipelineListener listener = new PipelineListener() { };
        final RunOptions options = RunOptions.defaults()
                .withDiagnosticPolicy(DiagnosticPolicy.TESTING)
                .withDumpAfter("parse", dumped)
                .withListener(listener);
        final Phase<String, String> parse = Phase.<String, String>of("parse", (context, input) -> input.trim())
                .withDumper((artifact, out) -> out.append(artifact));
        Pipeline.start(parse).run(" source ", options);
        return dumped.toString();
        // @end
        // @formatter:on
    }

    /**
     * Dumps exactly one phase artifact selected through run options.
     *
     * @return {@code parsed=42}
     */
    @NotNull
    public static String dumpAfterPhase() {
        // @formatter:off
        // @start region="dumpAfterPhase"
        final StringBuilder dump = new StringBuilder();
        final Phase<String, Integer> parse = Phase
                .<String, Integer>of("parse", (context, input) -> Integer.parseInt(input))
                .withDumper((artifact, out) -> out.append("parsed=").append(Integer.toString(artifact)));
        final RunOptions options = RunOptions.defaults().withDumpAfter("parse", dump);
        final PipelineResult<Integer> _ = Pipeline.start(parse).run("42", options);
        return dump.toString();
        // @end
        // @formatter:on
    }

    /**
     * Branches on terminal status and retains the fail-fast result.
     *
     * @return {@code "value=42"}
     */
    @NotNull
    public static String pipelineFailure() {
        // @formatter:off
        // @start region="pipelineFailure"
        final PipelineResult<Integer> result = Pipeline
                .<String, Integer>start("parse", (context, input) -> Integer.parseInt(input))
                .run("42");
        final String summary = switch (result.status()) {
            case COMPLETED -> "value=" + result.output();
            case STOPPED_ON_ERRORS, ABORTED, FAILED -> "stopped=" + result.stoppedAt();
            case CANCELLED -> "cancelled=" + result.stoppedAt();
        };
        try {
            result.outputOrThrow();
        } catch (final PipelineException exception) {
            return summary + ":" + exception.result().status();
        }
        return summary;
        // @end
        // @formatter:on
    }
}

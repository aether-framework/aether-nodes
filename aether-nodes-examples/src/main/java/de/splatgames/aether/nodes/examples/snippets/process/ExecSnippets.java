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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ExecOutcome;
import de.splatgames.aether.nodes.process.exec.ExecResult;
import de.splatgames.aether.nodes.process.exec.RunningProcess;
import de.splatgames.aether.nodes.process.exec.StartFailure;
import de.splatgames.aether.nodes.process.exec.Streams;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;

/**
 * Supplies complete process execution, bounded outcome, and owning-handle examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExecSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private ExecSnippets() {
    }

    /**
     * Runs a version command and handles a failed execution before reading output.
     *
     * @param program absolute executable path
     * @return first version line or rendered failure message
     */
    @NotNull
    public static String runTool(@NotNull final String program) {
        // @formatter:off
        // @start region="runTool"
        final ExecResult result = Exec.run(Command.of(program, "-version"));
        if (!result.succeeded()) {
            return result.diagnostics().getFirst().message().toPlainString();
        }
        return result.stderr().utf8().lines().findFirst().orElse("");
        // @end
        // @formatter:on
    }

    /**
     * Runs with explicit time and output bounds and exhaustively handles every result category.
     *
     * @param program absolute executable path
     * @return literal outcome category
     */
    @NotNull
    public static String boundedRun(@NotNull final String program) {
        // @formatter:off
        // @start region="boundedRun"
        final Command command = Command.of(program, "-version");
        final ExecLimits limits = ExecLimits.defaults()
                .withTimeout(Duration.ofSeconds(10))
                .withMaxOutputBytes(1_048_576);
        try (CancellationSource source = CancellationSource.create()) {
            final ExecResult result = Exec.run(command, limits, source.token());
            return switch (result.outcome()) {
                case ExecOutcome.Exited(final int code) -> "exited " + code;
                case ExecOutcome.TimedOut _ -> "timed out";
                case ExecOutcome.Cancelled _ -> "cancelled";
                case ExecOutcome.OutputLimitExceeded _ -> "too much output";
                case ExecOutcome.FailedToStart(final StartFailure reason, _) -> "not started: " + reason;
            };
        }
        // @end
        // @formatter:on
    }

    /**
     * Starts an owning handle and observes it for a bounded duration.
     *
     * @param program absolute executable path
     * @return settled result text or an observation-timeout marker
     */
    @NotNull
    public static String startAndAwait(@NotNull final String program) {
        // @formatter:off
        // @start region="startAndAwait"
        try (RunningProcess process =
                     Exec.start(Command.of(program, "-version"), ExecLimits.defaults(), Streams.capture())) {
            final ExecResult result = process.await(Duration.ofSeconds(10));
            if (result == null) {
                return "still running";
            }
            return "exit " + result.outcome();
        }
        // @end
        // @formatter:on
    }

    /**
     * Builds a command carrying the explicit trusted-script opt-in without launching it.
     *
     * @param script absolute trusted batch-script path
     * @return command that permits trusted Windows batch-script launch
     */
    @NotNull
    public static Command allowWindowsShellScript(@NotNull final String script) {
        // @formatter:off
        // @start region="allowWindowsShellScript"
        final Command command = Command.of(script, "hello world")
                .allowWindowsShellScript();
        return command;
        // @end
        // @formatter:on
    }
}

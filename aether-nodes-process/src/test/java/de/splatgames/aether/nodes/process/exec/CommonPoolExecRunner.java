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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Runs synchronous executions from every worker in an isolated common pool.
 *
 * <p>The launcher configures the common-pool parallelism before runner initialization. A separate JVM keeps a failed
 * regression from leaving blocked common-pool workers in the Surefire process.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CommonPoolExecRunner {

    /**
     * Number of workers configured by the regression launcher.
     */
    private static final int TASK_COUNT = 2;

    /**
     * Prevents construction of the command-line runner.
     */
    private CommonPoolExecRunner() {
    }

    /**
     * Runs one sleeping command from each common-pool worker and verifies the results.
     *
     * @param arguments ignored command-line arguments
     * @throws Exception if a run does not settle promptly or exits unsuccessfully
     */
    public static void main(@NotNull final String @NotNull [] arguments) throws Exception {
        final ExecLimits limits = ExecLimits.defaults().withTimeout(Duration.ofSeconds(3));
        final String executable = OsFamily.current().isWindows() ? "java.exe" : "java";
        final Command command = Command.of(Path.of(System.getProperty("java.home"), "bin", executable).toString(),
                "-version");
        final List<CompletableFuture<ExecResult>> runs = new ArrayList<>(TASK_COUNT);
        for (int index = 0; index < TASK_COUNT; index++) {
            runs.add(CompletableFuture.supplyAsync(() -> Exec.run(command, limits, Cancellation.NONE)));
        }
        for (final CompletableFuture<ExecResult> run : runs) {
            final ExecResult result = run.get(60L, TimeUnit.SECONDS);
            if (!result.outcome().equals(new ExecOutcome.Exited(0))) {
                throw new AssertionError("expected an exited result but was " + result.outcome());
            }
        }
    }
}

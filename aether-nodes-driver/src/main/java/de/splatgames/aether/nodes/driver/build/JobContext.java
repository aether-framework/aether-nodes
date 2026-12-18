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

package de.splatgames.aether.nodes.driver.build;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.output.OutputSink;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;

/**
 * Gives a package or external job its diagnostics, outputs, options, cancellation, and working directory.
 *
 * <p>The collector and output buffer are private to the job. Outputs commit only after the call returns successfully
 * without a reported error. The working directory is absolute and normalized.
 *
 * <p>The context is confined to the job thread and valid only during the callback. Every method fails with
 * {@link IllegalStateException} after the callback returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JobExecutor
 * @see PackageStep
 */
@ApiStatus.NonExtendable
public interface JobContext {

    /**
     * Returns the private collector for this job.
     *
     * @return active diagnostics collector
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    Diagnostics diagnostics();

    /**
     * Returns the job-local output buffer.
     *
     * @return active output sink
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    OutputSink outputs();

    /**
     * Returns the build cancellation token.
     *
     * @return cancellation token
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    Cancellation cancellation();

    /**
     * Returns parsed invocation options.
     *
     * @return immutable option values
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    ParsedOptions options();

    /**
     * Returns the build's absolute normalized working directory.
     *
     * @return working directory
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    Path workingDirectory();
}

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

package de.splatgames.aether.nodes.driver.build.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.driver.build.JobContext;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.output.OutputSink;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Implements a lifecycle-confined context for package and external callbacks.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("RequireJavadocComplete")
final class SimpleJobContext implements JobContext, AutoCloseable {

    /**
     * Job collector.
     */
    @NotNull
    private final Diagnostics diagnostics;

    /**
     * Job output buffer.
     */
    @NotNull
    private final JobOutputs outputs;

    /**
     * Build cancellation token.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Parsed options.
     */
    @NotNull
    private final ParsedOptions options;

    /**
     * Absolute normalized working directory.
     */
    @NotNull
    private final Path workingDirectory;

    /**
     * Whether the callback ended.
     */
    private boolean closed;

    /**
     * Creates an active callback context.
     *
     * @param diagnostics job collector
     * @param outputs job output buffer
     * @param cancellation build token
     * @param options parsed options
     * @param workingDirectory absolute normalized working directory
     * @throws NullPointerException if an argument is {@code null}
     */
    SimpleJobContext(@NotNull final Diagnostics diagnostics,
            @NotNull final JobOutputs outputs,
            @NotNull final Cancellation cancellation,
            @NotNull final ParsedOptions options,
            @NotNull final Path workingDirectory) {
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.outputs = Objects.requireNonNull(outputs, "outputs");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
        this.options = Objects.requireNonNull(options, "options");
        this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory");
    }

    /**
     * Returns the private collector for this job.
     *
     * @return active diagnostics collector
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    @Override
    public Diagnostics diagnostics() {
        this.ensureOpen();
        return this.diagnostics;
    }

    /**
     * Returns the job-local output buffer.
     *
     * @return active output sink
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    @Override
    public OutputSink outputs() {
        this.ensureOpen();
        return this.outputs;
    }

    /**
     * Returns the build cancellation token.
     *
     * @return cancellation token
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    @Override
    public Cancellation cancellation() {
        this.ensureOpen();
        return this.cancellation;
    }

    /**
     * Returns parsed invocation options.
     *
     * @return immutable option values
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    @Override
    public ParsedOptions options() {
        this.ensureOpen();
        return this.options;
    }

    /**
     * Returns the build's absolute normalized working directory.
     *
     * @return working directory
     * @throws IllegalStateException if the callback ended
     */
    @NotNull
    @Override
    public Path workingDirectory() {
        this.ensureOpen();
        return this.workingDirectory;
    }

    /**
     * Ends the callback lifecycle.
     */
    @Override
    public void close() {
        this.closed = true;
    }

    /**
     * Rejects use after callback completion.
     *
     * @throws IllegalStateException if the context is closed
     */
    private void ensureOpen() {
        if (this.closed) {
            throw new IllegalStateException("job context is closed");
        }
    }
}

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

package de.splatgames.aether.nodes.driver;

import de.splatgames.aether.nodes.control.Cancellation;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Describes one embedded compiler-driver invocation and its process-like environment.
 *
 * <p>The argument list is raw: the driver expands argument files and an optional configured environment variable before
 * parsing. Relative inputs, output paths and diagnostic destinations resolve against {@link #workingDirectory()}.
 * Standard and error appendables are caller-owned and are never closed by the driver. Internal-error reports are
 * written below {@link #iceReportDirectory()} and may contain expanded arguments verbatim.
 *
 * <p>Instances are immutable and thread-safe. Appendables and cancellation tokens retain their own thread-safety
 * contracts; a driver uses them only from the thread calling {@link CompilerDriver#run(DriverInvocation)}. Builders are
 * mutable, reusable and confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CompilerDriver#run(DriverInvocation)
 */
public final class DriverInvocation {

    /**
     * Stores raw arguments before argument-file and environment expansion.
     */
    @NotNull
    private final List<String> arguments;

    /**
     * Stores the absolute normalized base directory for relative paths.
     */
    @NotNull
    private final Path workingDirectory;

    /**
     * Stores a sorted immutable environment snapshot.
     */
    @NotNull
    private final SortedMap<String, String> environment;

    /**
     * Stores the caller-owned requested-output destination.
     */
    @NotNull
    private final Appendable stdout;

    /**
     * Stores the caller-owned diagnostics destination.
     */
    @NotNull
    private final Appendable stderr;

    /**
     * Stores cooperative cancellation for the whole invocation.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Stores the absolute normalized directory for internal-error reports.
     */
    @NotNull
    private final Path iceReportDirectory;

    /**
     * Freezes one reusable builder snapshot.
     *
     * @param builder validated source builder
     */
    private DriverInvocation(@NotNull final Builder builder) {
        this.arguments = List.copyOf(builder.arguments);
        this.workingDirectory = builder.workingDirectory.toAbsolutePath().normalize();
        this.environment = Collections.unmodifiableSortedMap(new TreeMap<>(builder.environment));
        this.stdout = builder.stdout;
        this.stderr = builder.stderr;
        this.cancellation = builder.cancellation;
        this.iceReportDirectory = builder.iceReportDirectory.toAbsolutePath().normalize();
    }

    /**
     * Creates a reusable builder and captures process defaults at the time of the call.
     *
     * <p>The defaults are {@code user.dir}, a sorted snapshot of {@link System#getenv()}, {@link System#out},
     * {@link System#err}, {@link Cancellation#NONE}, and {@code java.io.tmpdir} for internal-error reports.
     *
     * @param arguments raw command-line arguments before any expansion
     * @return new invocation builder
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public static Builder builder(@NotNull final List<String> arguments) {
        return new Builder(arguments);
    }

    /**
     * Returns raw arguments before environment and argument-file expansion.
     *
     * @return immutable argument list in caller order
     */
    @NotNull
    public @Unmodifiable List<String> arguments() {
        return this.arguments;
    }

    /**
     * Returns the base directory used to resolve every relative invocation path.
     *
     * @return absolute normalized working directory
     */
    @NotNull
    public Path workingDirectory() {
        return this.workingDirectory;
    }

    /**
     * Returns the environment used for option expansion and default cache configuration.
     *
     * @return immutable sorted environment snapshot
     */
    @NotNull
    public @Unmodifiable SortedMap<String, String> environment() {
        return this.environment;
    }

    /**
     * Returns the destination for requested output such as help, plans and cache explanations.
     *
     * @return caller-owned standard-output appendable
     */
    @NotNull
    public Appendable stdout() {
        return this.stdout;
    }

    /**
     * Returns the fallback destination for diagnostics.
     *
     * @return caller-owned standard-error appendable
     */
    @NotNull
    public Appendable stderr() {
        return this.stderr;
    }

    /**
     * Returns the token that cooperatively cancels expansion, scanning and compilation.
     *
     * @return caller-owned cancellation token
     */
    @NotNull
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns the directory in which internal-error reports are created.
     *
     * @return absolute normalized report directory
     */
    @NotNull
    public Path iceReportDirectory() {
        return this.iceReportDirectory;
    }

    /**
     * Creates a builder initialized with all values of this invocation.
     *
     * @return independent reusable builder
     */
    @NotNull
    @CheckReturnValue
    @Contract("-> new")
    public Builder toBuilder() {
        final Builder builder = new Builder(this.arguments);
        builder.workingDirectory = this.workingDirectory;
        builder.environment = new TreeMap<>(this.environment);
        builder.stdout = this.stdout;
        builder.stderr = this.stderr;
        builder.cancellation = this.cancellation;
        builder.iceReportDirectory = this.iceReportDirectory;
        return builder;
    }

    /**
     * Returns a bounded summary that does not disclose argument or environment values.
     *
     * @return argument count and working directory
     */
    @NotNull
    @Override
    public String toString() {
        return "DriverInvocation[arguments=" + this.arguments.size()
                + ", workingDirectory=" + this.workingDirectory + ']';
    }

    /**
     * Builds immutable invocation snapshots from process-like inputs.
     *
     * <p>A builder is mutable, reusable and confined to one thread. Each call to {@link #build()} copies the argument
     * and environment state and normalizes configured paths.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     * @see DriverInvocation#builder(List)
     */
    public static final class Builder {

        /**
         * Stores an immutable copy of raw arguments.
         */
        @NotNull
        private final List<String> arguments;

        /**
         * Stores the working directory before build-time normalization.
         */
        @NotNull
        private Path workingDirectory;

        /**
         * Stores a sorted owned environment copy.
         */
        @NotNull
        private SortedMap<String, String> environment;

        /**
         * Stores the requested-output appendable.
         */
        @NotNull
        private Appendable stdout;

        /**
         * Stores the diagnostics appendable.
         */
        @NotNull
        private Appendable stderr;

        /**
         * Stores the invocation cancellation token.
         */
        @NotNull
        private Cancellation cancellation;

        /**
         * Stores the report directory before build-time normalization.
         */
        @NotNull
        private Path iceReportDirectory;

        /**
         * Captures process defaults and copies raw arguments.
         *
         * @param arguments raw arguments
         * @throws NullPointerException if {@code arguments} or an element is {@code null}
         */
        private Builder(@NotNull final List<String> arguments) {
            this.arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
            this.workingDirectory = Path.of(System.getProperty("user.dir"));
            this.environment = copyEnvironment(System.getenv());
            this.stdout = System.out;
            this.stderr = System.err;
            this.cancellation = Cancellation.NONE;
            this.iceReportDirectory = Path.of(System.getProperty("java.io.tmpdir"));
        }

        /**
         * Selects the base directory for relative invocation paths.
         *
         * @param directory working directory, normalized when built
         * @return this builder
         * @throws NullPointerException if {@code directory} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder workingDirectory(@NotNull final Path directory) {
            this.workingDirectory = Objects.requireNonNull(directory, "directory");
            return this;
        }

        /**
         * Replaces the environment with a sorted defensive copy.
         *
         * @param environment environment entries; names must be non-empty
         * @return this builder
         * @throws NullPointerException if the map, a name or a value is {@code null}
         * @throws IllegalArgumentException if an environment name is empty
         */
        @NotNull
        @Contract("_ -> this")
        public Builder environment(@NotNull final Map<String, String> environment) {
            this.environment = copyEnvironment(environment);
            return this;
        }

        /**
         * Selects the appendable for requested standard output.
         *
         * @param out caller-owned appendable
         * @return this builder
         * @throws NullPointerException if {@code out} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder stdout(@NotNull final Appendable out) {
            this.stdout = Objects.requireNonNull(out, "out");
            return this;
        }

        /**
         * Selects the appendable for diagnostics and fallback errors.
         *
         * @param err caller-owned appendable
         * @return this builder
         * @throws NullPointerException if {@code err} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder stderr(@NotNull final Appendable err) {
            this.stderr = Objects.requireNonNull(err, "err");
            return this;
        }

        /**
         * Selects cooperative cancellation for the invocation.
         *
         * @param cancellation cancellation token
         * @return this builder
         * @throws NullPointerException if {@code cancellation} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder cancellation(@NotNull final Cancellation cancellation) {
            this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
            return this;
        }

        /**
         * Selects the directory for internal-error report files.
         *
         * @param directory report directory, normalized when built
         * @return this builder
         * @throws NullPointerException if {@code directory} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder iceReportDirectory(@NotNull final Path directory) {
            this.iceReportDirectory = Objects.requireNonNull(directory, "directory");
            return this;
        }

        /**
         * Creates an immutable snapshot without consuming the builder.
         *
         * @return new invocation snapshot
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public DriverInvocation build() {
            return new DriverInvocation(this);
        }

        /**
         * Validates names while taking a sorted environment copy.
         *
         * @param source environment map
         * @return owned sorted copy
         * @throws NullPointerException if the map, a name or a value is {@code null}
         * @throws IllegalArgumentException if a name is empty
         */
        @NotNull
        private static SortedMap<String, String> copyEnvironment(@NotNull final Map<String, String> source) {
            Objects.requireNonNull(source, "environment");
            final SortedMap<String, String> copy = new TreeMap<>();
            for (final Map.Entry<String, String> entry : source.entrySet()) {
                final String name = Objects.requireNonNull(entry.getKey(), "environment key");
                final String value = Objects.requireNonNull(entry.getValue(), "environment[" + name + "]");
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("environment name must not be empty");
                }
                copy.put(name, value);
            }
            return copy;
        }
    }
}

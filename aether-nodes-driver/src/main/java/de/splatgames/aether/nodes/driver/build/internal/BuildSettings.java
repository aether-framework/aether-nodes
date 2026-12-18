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

import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.driver.build.InterfaceCodec;
import de.splatgames.aether.nodes.driver.build.JobExecutor;
import de.splatgames.aether.nodes.driver.build.UnitCompiler;
import de.splatgames.aether.nodes.driver.build.UnitScanner;
import de.splatgames.aether.nodes.driver.cache.BuildCache;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.report.BuildEventWriter;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Holds immutable configuration for one internal build session.
 *
 * <p>The builder performs no I/O. It normalizes the working directory, snapshots every collection, and supplies strict
 * source loading, one worker, a 32 MiB worker stack, a disabled cache, and a two-second cancellation grace by default.
 * The configured cache is caller-owned and is never closed by a session.
 *
 * <p>Instances are immutable and thread-safe when configured callbacks and collaborators satisfy their own
 * thread-safety
 * contracts. A {@link BuildSession} itself remains confined to its joiner thread.
 *
 * @param <I> language-specific interface type
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BuildSession
 */
@ApiStatus.Internal
public final class BuildSettings<I> {

    /**
     * Minimum worker stack accepted by the platform-thread factory.
     */
    private static final long MIN_STACK_SIZE = 1_048_576L;

    /**
     * Maximum worker stack setting, 16 GiB.
     */
    private static final long MAX_STACK_SIZE = 17_179_869_184L;

    /**
     * Unit compiler.
     */
    @NotNull
    private final UnitCompiler<I> compiler;

    /**
     * Parsed options.
     */
    @NotNull
    private final ParsedOptions options;

    /**
     * Absolute normalized build working directory.
     */
    @NotNull
    private final Path workingDirectory;

    /**
     * Build-wide action-key identity.
     */
    @NotNull
    private final KeySalt salt;

    /**
     * Optional interface codec.
     */
    @Nullable
    private final InterfaceCodec<I> codec;

    /**
     * Optional dependency scanner.
     */
    @Nullable
    private final UnitScanner scanner;

    /**
     * Caller-owned build cache.
     */
    @NotNull
    private final BuildCache cache;

    /**
     * Display path used by cache warnings.
     */
    @NotNull
    private final String cacheDisplayPath;

    /**
     * Environment values in name order.
     */
    @NotNull
    private final SortedMap<String, String> environment;

    /**
     * Registry used to preserve diagnostic code identity during replay.
     */
    @NotNull
    private final CodeRegistry codes;

    /**
     * Source loader used for roots and recorded resources.
     */
    @NotNull
    private final SourceLoader loader;

    /**
     * Maximum concurrently running jobs.
     */
    private final int jobs;

    /**
     * Requested platform-thread stack size.
     */
    private final long stackSize;

    /**
     * Optional package request.
     */
    @Nullable
    private final PackageRequest packaging;

    /**
     * External requests in registration order.
     */
    @NotNull
    private final List<ExternalJobRequest> external;

    /**
     * Executors by unique name in registration order.
     */
    @NotNull
    private final Map<String, JobExecutor> executors;

    /**
     * Optional event destination.
     */
    @Nullable
    private final BuildEventWriter events;

    /**
     * Optional internal-error report callback.
     */
    @Nullable
    private final IceReporter iceReporter;

    /**
     * Whether cache hits are freshly rebuilt and compared.
     */
    private final boolean verifyCache;

    /**
     * Whether action-key explanations are retained.
     */
    private final boolean explainCache;

    /**
     * Maximum cancellation wait for running jobs.
     */
    @NotNull
    private final Duration cancelGrace;

    /**
     * Snapshots one consumed builder.
     *
     * @param builder consumed builder
     */
    private BuildSettings(@NotNull final Builder<I> builder) {
        this.compiler = builder.compiler;
        this.options = builder.options;
        this.workingDirectory = builder.workingDirectory;
        this.salt = builder.salt;
        this.codec = builder.codec;
        this.scanner = builder.scanner;
        this.cache = builder.cache;
        this.cacheDisplayPath = builder.cacheDisplayPath;
        this.environment = Collections.unmodifiableSortedMap(new TreeMap<>(builder.environment));
        this.codes = builder.codes;
        this.loader = builder.loader;
        this.jobs = builder.jobs;
        this.stackSize = builder.stackSize;
        this.packaging = builder.packaging;
        this.external = List.copyOf(builder.external);
        this.executors = Collections.unmodifiableMap(new LinkedHashMap<>(builder.executors));
        this.events = builder.events;
        this.iceReporter = builder.iceReporter;
        this.verifyCache = builder.verifyCache;
        this.explainCache = builder.explainCache;
        this.cancelGrace = builder.cancelGrace;
    }

    /**
     * Starts configuration with required build identity and compiler inputs.
     *
     * @param <I> language-specific interface type
     * @param compiler unit compiler
     * @param options parsed invocation options
     * @param workingDirectory working directory normalized without file-system access
     * @param salt build-wide action-key identity
     * @return new single-use builder
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public static <I> Builder<I> builder(@NotNull final UnitCompiler<I> compiler,
            @NotNull final ParsedOptions options,
            @NotNull final Path workingDirectory,
            @NotNull final KeySalt salt) {
        return new Builder<>(compiler, options, workingDirectory, salt);
    }

    /**
     * Returns the configured unit compiler.
     *
     * @return thread-safe compiler callback
     */
    @NotNull
    public UnitCompiler<I> compiler() {
        return this.compiler;
    }

    /**
     * Returns parsed invocation options.
     *
     * @return immutable parsed options
     */
    @NotNull
    public ParsedOptions options() {
        return this.options;
    }

    /**
     * Returns the absolute normalized working directory.
     *
     * @return working directory
     */
    @NotNull
    public Path workingDirectory() {
        return this.workingDirectory;
    }

    /**
     * Returns build-wide action-key identity.
     *
     * @return immutable key salt
     */
    @NotNull
    public KeySalt salt() {
        return this.salt;
    }

    /**
     * Returns the optional interface codec.
     *
     * @return codec, or {@code null} when interfaces are disabled
     */
    @Nullable
    public InterfaceCodec<I> codec() {
        return this.codec;
    }

    /**
     * Returns the optional dependency scanner.
     *
     * @return scanner, or {@code null} for independent units
     */
    @Nullable
    public UnitScanner scanner() {
        return this.scanner;
    }

    /**
     * Returns the caller-owned cache.
     *
     * @return cache that the session must not close
     */
    @NotNull
    public BuildCache cache() {
        return this.cache;
    }

    /**
     * Returns the display path used by {@code AN0853}.
     *
     * @return non-empty cache description
     */
    @NotNull
    public String cacheDisplayPath() {
        return this.cacheDisplayPath;
    }

    /**
     * Returns configured environment values in name order.
     *
     * @return immutable sorted environment map
     */
    @NotNull
    @Unmodifiable
    public SortedMap<String, String> environment() {
        return this.environment;
    }

    /**
     * Returns the diagnostic code registry used during cache replay.
     *
     * @return immutable code registry
     */
    @NotNull
    public CodeRegistry codes() {
        return this.codes;
    }

    /**
     * Returns the source loader.
     *
     * @return configured source loader
     */
    @NotNull
    public SourceLoader loader() {
        return this.loader;
    }

    /**
     * Returns maximum concurrent worker jobs.
     *
     * @return value from 1 through 4,096
     */
    @Range(from = 1, to = 4096)
    public int jobs() {
        return this.jobs;
    }

    /**
     * Returns the requested worker-thread stack size.
     *
     * @return bytes from 1 MiB through 16 GiB
     */
    @Range(from = MIN_STACK_SIZE, to = MAX_STACK_SIZE)
    public long stackSize() {
        return this.stackSize;
    }

    /**
     * Returns the optional package request.
     *
     * @return package request, or {@code null}
     */
    @Nullable
    public PackageRequest packaging() {
        return this.packaging;
    }

    /**
     * Returns external jobs in registration order.
     *
     * @return immutable requests
     */
    @NotNull
    @Unmodifiable
    public List<ExternalJobRequest> external() {
        return this.external;
    }

    /**
     * Returns configured executors by unique name.
     *
     * @return immutable insertion-ordered map
     */
    @NotNull
    @Unmodifiable
    public Map<String, JobExecutor> executors() {
        return this.executors;
    }

    /**
     * Returns the optional build-event writer.
     *
     * <p>The scheduler disables this writer after its first {@link java.io.UncheckedIOException}, reports that failure
     * as a root internal-error diagnostic, and completes remaining joins and commits without further event attempts.
     *
     * @return event writer, or {@code null}
     */
    @Nullable
    public BuildEventWriter events() {
        return this.events;
    }

    /**
     * Returns the optional internal-error reporter.
     *
     * @return reporter, or {@code null}
     */
    @Nullable
    public IceReporter iceReporter() {
        return this.iceReporter;
    }

    /**
     * Indicates whether verified hits are freshly rebuilt and compared.
     *
     * @return cache-verification setting
     */
    public boolean verifyCache() {
        return this.verifyCache;
    }

    /**
     * Indicates whether action-key explanation text is retained.
     *
     * @return explanation setting
     */
    public boolean explainCache() {
        return this.explainCache;
    }

    /**
     * Returns the bounded wait after cancellation.
     *
     * @return positive cancellation grace
     */
    @NotNull
    public Duration cancelGrace() {
        return this.cancelGrace;
    }

    /**
     * Returns a bounded configuration summary without callbacks, paths, or environment values.
     *
     * @return worker and feature counts
     */
    @NotNull
    @Override
    public String toString() {
        return "BuildSettings[jobs=" + this.jobs + ", stackSize=" + this.stackSize + ", external="
                + this.external.size() + ", codec=" + (this.codec != null) + ", scanner=" + (this.scanner != null)
                + ']';
    }

    /**
     * Configures optional build services and limits before producing one immutable settings object.
     *
     * <p>Every setter returns the same builder. The builder is single-use; setters and a second build fail after
     * {@link #build()}.
     *
     * @param <I> language-specific interface type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder<I> {

        /**
         * Required compiler.
         */
        @NotNull
        private final UnitCompiler<I> compiler;

        /**
         * Required parsed options.
         */
        @NotNull
        private final ParsedOptions options;

        /**
         * Normalized working directory.
         */
        @NotNull
        private final Path workingDirectory;

        /**
         * Required key salt.
         */
        @NotNull
        private final KeySalt salt;

        /**
         * Optional interface codec.
         */
        @Nullable
        private InterfaceCodec<I> codec;

        /**
         * Optional dependency scanner.
         */
        @Nullable
        private UnitScanner scanner;

        /**
         * Caller-owned cache; disabled by default.
         */
        @NotNull
        private BuildCache cache = BuildCache.disabled();

        /**
         * Cache display path.
         */
        @NotNull
        private String cacheDisplayPath = "build cache";

        /**
         * Copied environment.
         */
        @NotNull
        private SortedMap<String, String> environment = Collections.unmodifiableSortedMap(new TreeMap<>());

        /**
         * Replay code registry.
         */
        @NotNull
        private CodeRegistry codes = CodeRegistry.empty();

        /**
         * Strict source loader.
         */
        @NotNull
        private SourceLoader loader = SourceLoader.strict();

        /**
         * Worker count.
         */
        private int jobs = 1;

        /**
         * Worker stack size.
         */
        private long stackSize = 33_554_432L;

        /**
         * Optional package request.
         */
        @Nullable
        private PackageRequest packaging;

        /**
         * External requests.
         */
        @NotNull
        private final List<ExternalJobRequest> external = new ArrayList<>();

        /**
         * Executors by registration name.
         */
        @NotNull
        private final Map<String, JobExecutor> executors = new LinkedHashMap<>();

        /**
         * Optional build events.
         */
        @Nullable
        private BuildEventWriter events;

        /**
         * Optional internal-error reporter.
         */
        @Nullable
        private IceReporter iceReporter;

        /**
         * Cache verification flag.
         */
        private boolean verifyCache;

        /**
         * Cache explanation flag.
         */
        private boolean explainCache;

        /**
         * Cancellation grace.
         */
        @NotNull
        private Duration cancelGrace = Duration.ofSeconds(2L);

        /**
         * Whether build consumed the builder.
         */
        private boolean built;

        /**
         * Stores required values and normalizes the working directory without I/O.
         *
         * @param compiler unit compiler
         * @param options parsed options
         * @param workingDirectory build working directory
         * @param salt action-key identity
         * @throws NullPointerException if an argument is {@code null}
         */
        private Builder(@NotNull final UnitCompiler<I> compiler,
                @NotNull final ParsedOptions options,
                @NotNull final Path workingDirectory,
                @NotNull final KeySalt salt) {
            this.compiler = Objects.requireNonNull(compiler, "compiler");
            this.options = Objects.requireNonNull(options, "options");
            this.workingDirectory = Objects.requireNonNull(workingDirectory, "workingDirectory")
                    .toAbsolutePath().normalize();
            this.salt = Objects.requireNonNull(salt, "salt");
        }

        /**
         * Configures an optional interface codec.
         *
         * @param codec codec, or {@code null} to disable interfaces
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> codec(@Nullable final InterfaceCodec<I> codec) {
            this.ensureOpen();
            this.codec = codec;
            return this;
        }

        /**
         * Configures an optional dependency scanner.
         *
         * @param scanner scanner, or {@code null} for no dependencies
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> scanner(@Nullable final UnitScanner scanner) {
            this.ensureOpen();
            this.scanner = scanner;
            return this;
        }

        /**
         * Configures a caller-owned cache.
         *
         * @param cache cache the session never closes
         * @return this builder
         * @throws NullPointerException if {@code cache} is {@code null}
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> cache(@NotNull final BuildCache cache) {
            this.ensureOpen();
            this.cache = Objects.requireNonNull(cache, "cache");
            return this;
        }

        /**
         * Configures the cache display path used in diagnostics.
         *
         * @param path non-empty display text
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         * @throws IllegalArgumentException if {@code path} is empty
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> cacheDisplayPath(@NotNull final String path) {
            this.ensureOpen();
            Objects.requireNonNull(path, "path");
            if (path.isEmpty()) {
                throw new IllegalArgumentException("path must not be empty");
            }
            this.cacheDisplayPath = path;
            return this;
        }

        /**
         * Replaces the environment snapshot.
         *
         * @param environment non-null names and values
         * @return this builder
         * @throws NullPointerException if the map, a name, or a value is {@code null}
         * @throws IllegalArgumentException if a name is empty
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> environment(@NotNull final Map<String, String> environment) {
            this.ensureOpen();
            Objects.requireNonNull(environment, "environment");
            final SortedMap<String, String> copy = new TreeMap<>();
            for (final Map.Entry<String, String> entry : environment.entrySet()) {
                final String name = Objects.requireNonNull(entry.getKey(), "environment name");
                final String value = Objects.requireNonNull(entry.getValue(), "environment value");
                if (name.isEmpty()) {
                    throw new IllegalArgumentException("environment name must not be empty");
                }
                copy.put(name, value);
            }
            this.environment = Collections.unmodifiableSortedMap(copy);
            return this;
        }

        /**
         * Configures the replay code registry.
         *
         * @param codes code registry
         * @return this builder
         * @throws NullPointerException if {@code codes} is {@code null}
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> codes(@NotNull final CodeRegistry codes) {
            this.ensureOpen();
            this.codes = Objects.requireNonNull(codes, "codes");
            return this;
        }

        /**
         * Configures source loading for roots and recorded resources.
         *
         * @param loader source loader
         * @return this builder
         * @throws NullPointerException if {@code loader} is {@code null}
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> loader(@NotNull final SourceLoader loader) {
            this.ensureOpen();
            this.loader = Objects.requireNonNull(loader, "loader");
            return this;
        }

        /**
         * Configures maximum concurrent worker jobs.
         *
         * @param jobs value from 1 through 4,096
         * @return this builder
         * @throws IllegalArgumentException if outside the documented range
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> jobs(@Range(from = 1, to = 4096) final int jobs) {
            this.ensureOpen();
            if (jobs < 1 || jobs > 4096) {
                throw new IllegalArgumentException("jobs must be between 1 and 4096: " + jobs);
            }
            this.jobs = jobs;
            return this;
        }

        /**
         * Configures the requested platform-worker stack size.
         *
         * @param bytes value from 1 MiB through 16 GiB
         * @return this builder
         * @throws IllegalArgumentException if outside the documented range
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> stackSize(
                @Range(from = MIN_STACK_SIZE, to = MAX_STACK_SIZE) final long bytes) {
            this.ensureOpen();
            if (bytes < MIN_STACK_SIZE || bytes > MAX_STACK_SIZE) {
                throw new IllegalArgumentException("stackSize must be between " + MIN_STACK_SIZE + " and "
                        + MAX_STACK_SIZE + ": " + bytes);
            }
            this.stackSize = bytes;
            return this;
        }

        /**
         * Configures an optional package step.
         *
         * @param request package request, or {@code null}
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> packaging(@Nullable final PackageRequest request) {
            this.ensureOpen();
            this.packaging = request;
            return this;
        }

        /**
         * Appends one external job request.
         *
         * @param request external request
         * @return this builder
         * @throws NullPointerException if {@code request} is {@code null}
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> external(@NotNull final ExternalJobRequest request) {
            this.ensureOpen();
            this.external.add(Objects.requireNonNull(request, "request"));
            return this;
        }

        /**
         * Registers one uniquely named executor.
         *
         * @param executor executor with a non-empty name
         * @return this builder
         * @throws NullPointerException if {@code executor} or its name is {@code null}
         * @throws IllegalArgumentException if the name is empty or duplicated
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> executor(@NotNull final JobExecutor executor) {
            this.ensureOpen();
            Objects.requireNonNull(executor, "executor");
            final String name = Objects.requireNonNull(executor.name(), "executor name");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("executor name must not be empty");
            }
            if (this.executors.putIfAbsent(name, executor) != null) {
                throw new IllegalArgumentException("duplicate executor name " + name);
            }
            return this;
        }

        /**
         * Configures optional deterministic build events.
         *
         * @param events writer, or {@code null}
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> events(@Nullable final BuildEventWriter events) {
            this.ensureOpen();
            this.events = events;
            return this;
        }

        /**
         * Configures optional internal-error reporting.
         *
         * @param reporter callback, or {@code null}
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> iceReporter(@Nullable final IceReporter reporter) {
            this.ensureOpen();
            this.iceReporter = reporter;
            return this;
        }

        /**
         * Configures fresh compilation and comparison of cache hits.
         *
         * @param enabled whether to verify hits
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> verifyCache(final boolean enabled) {
            this.ensureOpen();
            this.verifyCache = enabled;
            return this;
        }

        /**
         * Configures action-key explanation text.
         *
         * @param enabled whether to retain explanation text
         * @return this builder
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> explainCache(final boolean enabled) {
            this.ensureOpen();
            this.explainCache = enabled;
            return this;
        }

        /**
         * Configures the positive wait for running jobs after cancellation.
         *
         * @param grace positive duration
         * @return this builder
         * @throws NullPointerException if {@code grace} is {@code null}
         * @throws IllegalArgumentException if {@code grace} is zero or negative
         * @throws IllegalStateException if the builder was consumed
         */
        @NotNull
        @Contract("_ -> this")
        public Builder<I> cancelGrace(@NotNull final Duration grace) {
            this.ensureOpen();
            Objects.requireNonNull(grace, "grace");
            if (grace.isZero() || grace.isNegative()) {
                throw new IllegalArgumentException("cancelGrace must be positive: " + grace);
            }
            this.cancelGrace = grace;
            return this;
        }

        /**
         * Consumes the builder and returns immutable settings.
         *
         * @return new immutable settings
         * @throws IllegalStateException if the builder was already consumed
         */
        @NotNull
        @CheckReturnValue
        public BuildSettings<I> build() {
            this.ensureOpen();
            this.built = true;
            return new BuildSettings<>(this);
        }

        /**
         * Rejects use after a successful build.
         *
         * @throws IllegalStateException if consumed
         */
        private void ensureOpen() {
            if (this.built) {
                throw new IllegalStateException("builder was already used");
            }
        }
    }
}

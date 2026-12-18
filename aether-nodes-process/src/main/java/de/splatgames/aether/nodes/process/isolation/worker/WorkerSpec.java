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

package de.splatgames.aether.nodes.process.isolation.worker;

import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import de.splatgames.aether.nodes.process.isolation.internal.host.WorkerCommand;
import de.splatgames.aether.nodes.process.isolation.limit.IsolationLimits;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Describes one immutable isolated-worker JVM launch.
 *
 * <h2>Configuration</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=workerSpec :
 * return WorkerSpec.java()
 *         .classPath(ClassPath.current())
 *         .limits(IsolationLimits.defaults().withHeapBytes(512L << 20))
 *         .jvmFlags("-XX:+UseSerialGC")
 *         .build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A spec fixes the class path, JVM hard limits, allow-listed caller flags, Java home, worker main, optional launch
 * wrapper, environment policy, and optional debugger port. The logical {@link #command()} is assembled at build time
 * and is later written to a private Java-launcher argument file. JVM output is directed to standard error so hard-limit
 * evidence remains separate from the protocol stream. Environment variables that can inject JVM options and the
 * inherited {@code CLASSPATH} are removed by the launcher regardless of the selected environment policy.
 *
 * <p>Caller flags may select Serial GC, Parallel GC, compact object headers, tiered compilation levels one through
 * four, or non-reserved {@code -Dkey=value} properties. Host-owned Java, JDK, operating-system, user, separator, and
 * encoding properties cannot be replaced. Debugging binds only to {@code 127.0.0.1} and uses {@code quiet=y} so JDWP
 * never writes into the worker protocol stream. A debugger cannot be combined with a launch wrapper.
 *
 * <p>Instances are immutable and thread-safe but compare by identity because a {@link LaunchWrapper} may be a lambda.
 * The mutable {@link Builder} is confined to one thread and remains reusable after {@link Builder#build()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassPath
 * @see IsolationLimits
 */
public final class WorkerSpec {

    /**
     * Worker class path.
     */
    @NotNull
    private final ClassPath classPath;

    /**
     * Hard and supervision limits.
     */
    @NotNull
    private final IsolationLimits limits;

    /**
     * Caller-supplied allow-listed flags.
     */
    @NotNull
    private final List<String> jvmFlags;

    /**
     * Java installation directory.
     */
    @NotNull
    private final Path javaHome;

    /**
     * Java launcher path derived from the home.
     */
    @NotNull
    private final Path javaExecutable;

    /**
     * Worker main binary name.
     */
    @NotNull
    private final String mainClass;

    /**
     * Optional launch-command wrapper.
     */
    @NotNull
    private final LaunchWrapper launchWrapper;

    /**
     * Worker environment derivation policy.
     */
    @NotNull
    private final ProcessEnvironment environment;

    /**
     * JDWP port, or zero when debugging is disabled.
     */
    private final int debugPort;

    /**
     * Optional managed AOT-cache configuration.
     */
    @NotNull
    private final AotCache aotCache;

    /**
     * Complete unwrapped logical command.
     */
    @NotNull
    private final List<String> command;

    /**
     * Creates one immutable built spec.
     *
     * @param classPath worker class path
     * @param limits hard and supervision limits
     * @param jvmFlags validated caller flags
     * @param javaHome normalized Java home
     * @param mainClass worker main class
     * @param launchWrapper launch wrapper
     * @param environment environment policy
     * @param debugPort debugger port or zero
     * @param aotCache managed AOT-cache configuration
     */
    private WorkerSpec(@NotNull final ClassPath classPath,
            @NotNull final IsolationLimits limits,
            @NotNull final List<String> jvmFlags,
            @NotNull final Path javaHome,
            @NotNull final String mainClass,
            @NotNull final LaunchWrapper launchWrapper,
            @NotNull final ProcessEnvironment environment,
            final int debugPort,
            @NotNull final AotCache aotCache) {
        this.classPath = classPath;
        this.limits = limits;
        this.jvmFlags = List.copyOf(jvmFlags);
        this.javaHome = javaHome;
        this.javaExecutable = javaHome.resolve("bin").resolve(OsFamily.current().isWindows() ? "java.exe" : "java");
        this.mainClass = mainClass;
        this.launchWrapper = launchWrapper;
        this.environment = environment;
        this.debugPort = debugPort;
        this.aotCache = aotCache;
        this.command = WorkerCommand.command(
                this.javaExecutable,
                classPath,
                limits,
                this.jvmFlags,
                debugPort,
                mainClass);
    }

    /**
     * Starts a new Java-worker builder with defaults except for the required class path.
     *
     * @return a new mutable builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static Builder java() {
        return new Builder();
    }

    /**
     * Returns the ordered worker class path.
     *
     * @return immutable configured class path
     */
    @NotNull
    public ClassPath classPath() {
        return this.classPath;
    }

    /**
     * Returns hard JVM and supervision limits.
     *
     * @return immutable configured limits
     */
    @NotNull
    public IsolationLimits limits() {
        return this.limits;
    }

    /**
     * Returns caller-supplied allow-listed flags in command order.
     *
     * @return immutable ordered flag list
     */
    @NotNull
    public @Unmodifiable List<String> jvmFlags() {
        return this.jvmFlags;
    }

    /**
     * Returns the normalized absolute Java installation directory.
     *
     * @return Java home path
     */
    @NotNull
    public Path javaHome() {
        return this.javaHome;
    }

    /**
     * Returns the platform Java launcher below {@link #javaHome()}.
     *
     * @return {@code bin/java} or {@code bin/java.exe}; existence is checked at launch
     */
    @NotNull
    public Path javaExecutable() {
        return this.javaExecutable;
    }

    /**
     * Returns the worker main binary name.
     *
     * @return dot-separated Java binary name
     */
    @NotNull
    public String mainClass() {
        return this.mainClass;
    }

    /**
     * Returns the launch wrapper called once by the worker launcher.
     *
     * @return configured wrapper, defaulting to {@link LaunchWrapper#none()}
     */
    @NotNull
    public LaunchWrapper launchWrapper() {
        return this.launchWrapper;
    }

    /**
     * Returns the environment policy resolved immediately before launch.
     *
     * @return immutable environment policy
     */
    @NotNull
    public ProcessEnvironment environment() {
        return this.environment;
    }

    /**
     * Returns the loopback JDWP port.
     *
     * @return zero when debugging is disabled, otherwise 1 through 65,535
     */
    @Range(from = 0, to = 65_535)
    public int debugPort() {
        return this.debugPort;
    }

    /**
     * Returns the optional managed AOT-cache configuration.
     *
     * @return configured cache, defaulting to {@link AotCache#none()}
     */
    @NotNull
    public AotCache aotCache() {
        return this.aotCache;
    }

    /**
     * Returns the complete unwrapped logical command.
     *
     * <p>The worker launcher places every element after the executable in a private UTF-8 argument file. AOT options
     * chosen for an individual launch are inserted before the main class and are not part of this list. The returned
     * list is immutable and stable for the lifetime of the spec.
     *
     * @return immutable command in exact launcher order
     */
    @NotNull
    public @Unmodifiable List<String> command() {
        return this.command;
    }

    /**
     * Returns a bounded summary without environment values or caller JVM-flag contents.
     *
     * @return stable worker configuration summary
     */
    @NotNull
    @Override
    public String toString() {
        final String wrapper = this.launchWrapper == LaunchWrapper.none() ? "none" : "configured";
        final String debug = this.debugPort == 0 ? "off" : Integer.toString(this.debugPort);
        return "WorkerSpec[main=" + this.mainClass
                + ", classPath=" + this.classPath.entries().size() + " entries"
                + ", heap=" + this.limits.heapBytes()
                + ", wrapper=" + wrapper
                + ", debug=" + debug + ']';
    }

    /**
     * Builds immutable worker specs from eagerly validated options.
     *
     * <p>The builder is mutable, confined to one thread, and reusable. Setter calls replace their corresponding value;
     * {@link #jvmFlags(String...)} replaces the complete flag list rather than appending.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Required worker class path, null until supplied.
         */
        @org.jetbrains.annotations.Nullable
        private ClassPath classPath;

        /**
         * Hard and supervision limits.
         */
        @NotNull
        private IsolationLimits limits = IsolationLimits.defaults();

        /**
         * Mutable validated caller-flag snapshot.
         */
        @NotNull
        private List<String> jvmFlags = List.of();

        /**
         * Normalized Java installation directory.
         */
        @NotNull
        private Path javaHome = Path.of(System.getProperty("java.home")).toAbsolutePath().normalize();

        /**
         * Worker main binary name.
         */
        @NotNull
        private String mainClass = WorkerMain.class.getName();

        /**
         * Launch wrapper.
         */
        @NotNull
        private LaunchWrapper launchWrapper = LaunchWrapper.none();

        /**
         * Environment policy.
         */
        @NotNull
        private ProcessEnvironment environment = defaultEnvironment();

        /**
         * JDWP port, or zero when disabled.
         */
        private int debugPort;

        /**
         * Managed AOT cache, disabled by default.
         */
        @NotNull
        private AotCache aotCache = AotCache.none();

        /**
         * Creates a builder with the documented Java-worker defaults.
         */
        private Builder() {
        }

        /**
         * Sets the required worker class path.
         *
         * @param classPath worker class path
         * @return this builder
         * @throws NullPointerException if {@code classPath} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder classPath(@NotNull final ClassPath classPath) {
            this.classPath = Objects.requireNonNull(classPath, "classPath");
            return this;
        }

        /**
         * Replaces hard JVM and supervision limits.
         *
         * @param limits replacement limits
         * @return this builder
         * @throws NullPointerException if {@code limits} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder limits(@NotNull final IsolationLimits limits) {
            this.limits = Objects.requireNonNull(limits, "limits");
            return this;
        }

        /**
         * Replaces the complete caller JVM-flag list.
         *
         * @param flags allow-listed flags in command order
         * @return this builder
         * @throws NullPointerException if {@code flags} or an element is {@code null}
         * @throws IllegalArgumentException if a flag is not allow-listed or both supported collector flags are present
         */
        @NotNull
        @Contract("_ -> this")
        public Builder jvmFlags(@NotNull final String @NotNull ... flags) {
            Objects.requireNonNull(flags, "flags");
            final List<String> validated = new ArrayList<>(flags.length);
            for (final String flag : flags) {
                final String checked = Objects.requireNonNull(flag, "flags contains null");
                WorkerCommand.validateFlag(checked);
                validated.add(checked);
            }
            rejectMultipleCollectors(validated);
            this.jvmFlags = List.copyOf(validated);
            return this;
        }

        /**
         * Sets the Java installation directory without requiring it to exist yet.
         *
         * @param javaHome replacement directory
         * @return this builder
         * @throws NullPointerException if {@code javaHome} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder javaHome(@NotNull final Path javaHome) {
            this.javaHome = Objects.requireNonNull(javaHome, "javaHome").toAbsolutePath().normalize();
            return this;
        }

        /**
         * Sets the worker main binary name.
         *
         * <p>The class must provide a public static {@code void main(String[])} method that eventually serves a worker
         * protocol endpoint. The host validates only the binary-name grammar and class-path presence.
         *
         * @param mainClass dot-separated Java binary name
         * @return this builder
         * @throws NullPointerException if {@code mainClass} is {@code null}
         * @throws IllegalArgumentException if {@code mainClass} is not dot-separated Java identifiers
         */
        @NotNull
        @Contract("_ -> this")
        public Builder mainClass(@NotNull final String mainClass) {
            ClassPath.validateBinaryName(mainClass);
            this.mainClass = mainClass;
            return this;
        }

        /**
         * Sets the optional process launch wrapper.
         *
         * @param launchWrapper replacement wrapper
         * @return this builder
         * @throws NullPointerException if {@code launchWrapper} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder launchWrapper(@NotNull final LaunchWrapper launchWrapper) {
            this.launchWrapper = Objects.requireNonNull(launchWrapper, "launchWrapper");
            return this;
        }

        /**
         * Sets the worker environment derivation policy.
         *
         * <p>A custom policy using {@code LC_ALL=C} can prevent a Java child from loading non-ASCII class-path entries.
         * The launcher always removes {@code JAVA_TOOL_OPTIONS}, {@code JDK_JAVA_OPTIONS}, {@code _JAVA_OPTIONS}, and
         * {@code CLASSPATH} from the resolved map.
         *
         * @param environment replacement policy
         * @return this builder
         * @throws NullPointerException if {@code environment} is {@code null}
         */
        @NotNull
        @Contract("_ -> this")
        public Builder environment(@NotNull final ProcessEnvironment environment) {
            this.environment = Objects.requireNonNull(environment, "environment");
            return this;
        }

        /**
         * Sets the optional content-keyed JDK AOT cache used by worker launches.
         *
         * <p>The first launch of a content key trains on its real task, and later launches use the stable cache file.
         * Training can extend graceful worker exit to 30 seconds. Setting a debug port disables cache training and use
         * because HotSpot does not combine an AOT cache with JDWP.
         * <!-- @formatter:off -->
         * {@snippet lang=java id=aotCacheSpec :
         * return WorkerSpec.java().classPath(ClassPath.current())
         *         .aotCache(AotCache.managed(cacheDirectory)).build();
         * }
         * <!-- @formatter:on -->
         *
         * @param aotCache replacement cache configuration
         * @return this builder
         * @throws NullPointerException if {@code aotCache} is {@code null}
         * @see AotCache#managed(Path)
         */
        @NotNull
        @Contract("_ -> this")
        public Builder aotCache(@NotNull final AotCache aotCache) {
            this.aotCache = Objects.requireNonNull(aotCache, "aotCache");
            return this;
        }

        /**
         * Enables quiet loopback JDWP on the given port.
         *
         * <p>A debug worker launches without managed AOT-cache training or use.
         *
         * @param debugPort port from one through 65,535
         * @return this builder
         * @throws IllegalArgumentException if {@code debugPort} is outside one through 65,535
         */
        @NotNull
        @Contract("_ -> this")
        public Builder debugPort(@Range(from = 1, to = 65_535) final int debugPort) {
            if (debugPort < 1 || debugPort > 65_535) {
                throw new IllegalArgumentException("debugPort must be between 1 and 65535, but was " + debugPort);
            }
            this.debugPort = debugPort;
            return this;
        }

        /**
         * Validates cross-option constraints and creates an immutable worker spec.
         *
         * @return a new immutable spec
         * @throws IllegalArgumentException if no class path was set, two collector flags are present, or debugging is
         *         combined with a launch wrapper
         */
        @NotNull
        @CheckReturnValue
        public WorkerSpec build() {
            if (this.classPath == null) {
                throw new IllegalArgumentException("classPath must be set before build");
            }
            rejectMultipleCollectors(this.jvmFlags);
            if (this.debugPort != 0 && this.launchWrapper != LaunchWrapper.none()) {
                throw new IllegalArgumentException("debugPort cannot be combined with a launchWrapper");
            }
            return new WorkerSpec(
                    this.classPath,
                    this.limits,
                    this.jvmFlags,
                    this.javaHome,
                    this.mainClass,
                    this.launchWrapper,
                    this.environment,
                    this.debugPort,
                    this.aotCache);
        }

        /**
         * Returns the Unicode-capable minimal worker environment for the current platform.
         *
         * @return minimal policy, with {@code LC_ALL=C.UTF-8} on non-Windows hosts
         */
        @NotNull
        private static ProcessEnvironment defaultEnvironment() {
            final ProcessEnvironment minimal = ProcessEnvironment.minimal();
            return OsFamily.current().isWindows() ? minimal : minimal.with("LC_ALL", "C.UTF-8");
        }

        /**
         * Rejects the collector combination that the JVM itself refuses at startup.
         *
         * @param flags validated flag list
         * @throws IllegalArgumentException if Serial GC and Parallel GC are both present
         */
        private static void rejectMultipleCollectors(@NotNull final List<String> flags) {
            boolean serial = false;
            boolean parallel = false;
            for (final String flag : flags) {
                serial |= WorkerCommand.isSerialGc(flag);
                parallel |= WorkerCommand.isParallelGc(flag);
            }
            if (serial && parallel) {
                throw new IllegalArgumentException("UseSerialGC and UseParallelGC cannot be combined");
            }
        }
    }
}

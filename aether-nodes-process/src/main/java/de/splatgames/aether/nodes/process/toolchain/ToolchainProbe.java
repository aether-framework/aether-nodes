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

package de.splatgames.aether.nodes.process.toolchain;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.exec.CapturePolicy;
import de.splatgames.aether.nodes.process.exec.Command;
import de.splatgames.aether.nodes.process.exec.Exec;
import de.splatgames.aether.nodes.process.exec.ExecLimits;
import de.splatgames.aether.nodes.process.exec.ProcessEnvironment;
import de.splatgames.aether.nodes.process.exec.Stdin;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Discovers, identifies and feature-probes external compiler tools.
 *
 * <p>Discovery considers an exclusive configured path first, then applicable command and installation environment
 * variables, {@code llvm-config --bindir}, each absolute directory on {@code PATH}, and platform known locations.
 * Version-suffixed names sort by numeric major inside a directory; directory order always takes precedence.
 *
 * <h2>Usage</h2>
 * The system probe snapshots the process environment at its first use:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=findClang :
 * final ToolInstallation clang = ToolchainProbe.system().find(ToolKind.CLANG);
 * if (clang == null) {
 *     return "no clang installation";
 * }
 * return clang.version().number() + " " + clang.executable();
 * }
 * <!-- @formatter:on -->
 *
 * Candidate reports retain stable source and rejection phrases for configuration feedback:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configuredReport :
 * final List<ProbeCandidate> candidates = ToolchainProbe.system()
 *         .withConfigured(ToolKind.GCC, executable)
 *         .report(ToolKind.GCC);
 * return candidates.stream()
 *         .map(candidate -> candidate.source() + ": " + candidate.reason())
 *         .toList();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Execution and bounds</h2>
 * Probe children receive only the platform's minimal environment variables present in the discovery snapshot, plus
 * {@code LC_ALL=C} and {@code LANG=C}. A hung child costs one probe timeout, 30 seconds by default. One operation runs
 * version commands for at most {@link #MAX_CANDIDATES} candidates; accepting a tool can add up to four feature runs.
 * The supplied cancellation token is checked before every run and while waiting on a concurrent memo owner.
 *
 * <h2>Memoization and thread safety</h2>
 * Configuration is immutable. Copies share a content-keyed, thread-safe in-memory memo; concurrent calls for the same
 * file identity, child environment and limits coalesce into one process. Transient start failures, timeouts and
 * cancellations are not retained. A missing directory reported by {@code llvm-config --bindir} is also retried, so a
 * directory created later can contribute candidates. No result is cached on disk. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolInstallation
 */
public final class ToolchainProbe {

    /**
     * Default timeout for each version, bindir or feature run.
     */
    @NotNull
    public static final Duration DEFAULT_PROBE_TIMEOUT = Duration.ofSeconds(30);

    /**
     * Maximum candidates whose version commands one find or report operation starts.
     */
    public static final int MAX_CANDIDATES = 64;

    /**
     * Default probe limits with a 64 KiB capture head and 1 MiB combined-output cap.
     */
    @NotNull
    private static final ExecLimits DEFAULT_LIMITS = ExecLimits.defaults()
            .withTimeout(DEFAULT_PROBE_TIMEOUT)
            .withCapture(new CapturePolicy(65_536, 0))
            .withMaxOutputBytes(1_048_576L);

    /**
     * Maximum bounded debug text length.
     */
    private static final int MAX_TO_STRING = 512;

    /**
     * Cancellation view that observes but never clears the calling thread's interrupt status.
     */
    @NotNull
    private static final Cancellation INTERRUPTION = () -> Thread.currentThread().isInterrupted();

    /**
     * Operating-system discovery semantics.
     */
    @NotNull
    private final OsFamily os;

    /**
     * Sorted immutable discovery environment.
     */
    @NotNull
    private final SortedMap<String, String> environment;

    /**
     * Configured paths in replacement-stable insertion order.
     */
    @NotNull
    private final Map<ToolKind, Path> configured;

    /**
     * Per-run execution limits.
     */
    @NotNull
    private final ExecLimits limits;

    /**
     * Known-location provider, possibly injected by tests.
     */
    @NotNull
    private final KnownLocations knownLocations;

    /**
     * Whether environment copies rebuild standard known locations.
     */
    private final boolean standardKnownLocations;

    /**
     * Process execution seam.
     */
    @NotNull
    private final ProbeRunner runner;

    /**
     * Shared content-keyed memo.
     */
    @NotNull
    private final ProbeMemo memo;

    /**
     * Explicit minimal child environment policy.
     */
    @NotNull
    private final ProcessEnvironment probeEnvironment;

    /**
     * Sorted values forming part of version and bindir keys.
     */
    @NotNull
    private final SortedMap<String, String> probeEnvironmentValues;

    /**
     * Creates one immutable probe configuration.
     *
     * @param os operating-system semantics
     * @param environment validated sorted environment
     * @param configured configured paths
     * @param limits execution limits
     * @param knownLocations location provider
     * @param standardKnownLocations whether environment copies rebuild standard locations
     * @param runner execution seam
     * @param memo shared memo
     */
    private ToolchainProbe(@NotNull final OsFamily os,
            @NotNull final SortedMap<String, String> environment,
            @NotNull final Map<ToolKind, Path> configured,
            @NotNull final ExecLimits limits,
            @NotNull final KnownLocations knownLocations,
            final boolean standardKnownLocations,
            @NotNull final ProbeRunner runner,
            @NotNull final ProbeMemo memo) {
        this.os = os;
        this.environment = environment;
        this.configured = configured;
        this.limits = limits;
        this.knownLocations = knownLocations;
        this.standardKnownLocations = standardKnownLocations;
        this.runner = runner;
        this.memo = memo;
        final ProbeEnvironment child = probeEnvironment(os, environment);
        this.probeEnvironment = child.policy();
        this.probeEnvironmentValues = child.values();
    }

    /**
     * Returns the default process limits used independently for every probe run.
     *
     * <p>The capture head must contain the identifying version line. A zero-byte head makes successful commands
     * unrecognisable.
     *
     * @return immutable limits with a 30-second timeout, 65,536-byte head and 1,048,576-byte output cap
     */
    @NotNull
    @Contract(pure = true)
    public static ExecLimits defaultLimits() {
        return DEFAULT_LIMITS;
    }

    /**
     * Returns the JVM-wide probe that snapshots {@link System#getenv()} once at holder initialization.
     *
     * @return shared system probe
     */
    @NotNull
    public static ToolchainProbe system() {
        return SystemHolder.INSTANCE;
    }

    /**
     * Returns a copy for which one kind considers only the supplied executable path.
     *
     * <p>A later call for the same kind replaces the earlier path. A missing or invalid configured path does not fall
     * back to environment variables or directories; {@link #report(ToolKind)} exposes its reason.
     *
     * @param kind configured tool kind
     * @param executable executable path in the default file system
     * @return a new configuration sharing this probe's memo
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code executable} belongs to a non-default file system
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public ToolchainProbe withConfigured(@NotNull final ToolKind kind,
            @NotNull final Path executable) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(executable, "executable");
        if (executable.getFileSystem() != FileSystems.getDefault()) {
            throw new IllegalArgumentException("executable must use the default file system");
        }
        final Map<ToolKind, Path> copied = new LinkedHashMap<>(this.configured);
        copied.remove(kind);
        copied.put(kind, executable.toAbsolutePath().normalize());
        return new ToolchainProbe(
                this.os,
                this.environment,
                Collections.unmodifiableMap(copied),
                this.limits,
                this.knownLocations,
                this.standardKnownLocations,
                this.runner,
                this.memo);
    }

    /**
     * Returns a copy using exactly the supplied discovery and probe-child environment.
     *
     * <p>The map is copied and sorted naturally on POSIX and case-insensitively on Windows. A Windows source map that
     * contains spellings differing only by case retains whichever entry appears later in that map's unspecified
     * iteration order. No later operation reads {@link System#getenv()}.
     *
     * @param environment complete environment snapshot
     * @return a new configuration sharing this probe's memo
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ToolchainProbe withEnvironment(@NotNull final Map<String, String> environment) {
        final SortedMap<String, String> copied = copyEnvironment(this.os, environment);
        final KnownLocations locations = this.standardKnownLocations
                ? KnownLocations.create(this.os, copied)
                : this.knownLocations;
        return new ToolchainProbe(
                this.os,
                copied,
                this.configured,
                this.limits,
                locations,
                this.standardKnownLocations,
                this.runner,
                this.memo);
    }

    /**
     * Returns a copy replacing all per-run timeout, capture, output and kill limits.
     *
     * @param limits complete immutable probe limits
     * @return a new configuration sharing this probe's memo
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ToolchainProbe withLimits(@NotNull final ExecLimits limits) {
        return new ToolchainProbe(
                this.os,
                this.environment,
                this.configured,
                Objects.requireNonNull(limits, "limits"),
                this.knownLocations,
                this.standardKnownLocations,
                this.runner,
                this.memo);
    }

    /**
     * Finds the first accepted installation without cancellation.
     *
     * @param kind requested kind
     * @return first installation in discovery order, or {@code null} when none is accepted
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws CancelledException if the calling thread is interrupted
     */
    @Blocking
    @Nullable
    public ToolInstallation find(@NotNull final ToolKind kind) {
        return this.find(kind, Cancellation.NONE);
    }

    /**
     * Finds the first accepted installation and eagerly probes all applicable features.
     *
     * @param kind requested kind
     * @param cancellation cooperative cancellation token
     * @return first installation in discovery order, or {@code null} when none is accepted
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is requested or the calling thread is interrupted
     */
    @Blocking
    @Nullable
    public ToolInstallation find(@NotNull final ToolKind kind,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.scan(kind, cancellationWithInterruption(cancellation), true).installation();
    }

    /**
     * Reports every ordered candidate and stable acceptance or rejection reason without probing features.
     *
     * @param kind requested kind
     * @return immutable complete report
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws CancelledException if the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public @Unmodifiable List<ProbeCandidate> report(@NotNull final ToolKind kind) {
        return this.report(kind, Cancellation.NONE);
    }

    /**
     * Reports every ordered candidate and stable acceptance or rejection reason without probing features.
     *
     * <p>Cancellation throws rather than returning a list that could be mistaken for a complete report.
     *
     * @param kind requested kind
     * @param cancellation cooperative cancellation token
     * @return immutable complete report
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is requested or the calling thread is interrupted
     */
    @Blocking
    @NotNull
    public @Unmodifiable List<ProbeCandidate> report(@NotNull final ToolKind kind,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(cancellation, "cancellation");
        return this.scan(kind, cancellationWithInterruption(cancellation), false).report();
    }

    /**
     * Probes one applicable feature or returns false without a process for an inapplicable pair.
     *
     * @param tool installation whose executable and prefix are used
     * @param feature requested feature
     * @return whether the feature command succeeds or a parsed constant is true
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if the calling thread is interrupted
     */
    @Blocking
    public boolean supports(@NotNull final ToolInstallation tool,
            @NotNull final ToolFeature feature) {
        return this.supports(tool, feature, Cancellation.NONE);
    }

    /**
     * Probes one applicable feature with cooperative cancellation.
     *
     * <p>Exited and output-limit answers are memoized. Start failures and timeouts return false but remain retryable.
     *
     * @param tool installation whose executable and prefix are used
     * @param feature requested feature
     * @param cancellation cooperative cancellation token
     * @return whether the feature command succeeds or a parsed constant is true
     * @throws NullPointerException if an argument is {@code null}
     * @throws CancelledException if cancellation is requested or the calling thread is interrupted
     */
    @Blocking
    public boolean supports(@NotNull final ToolInstallation tool,
            @NotNull final ToolFeature feature,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(tool, "tool");
        Objects.requireNonNull(feature, "feature");
        Objects.requireNonNull(cancellation, "cancellation");
        final Cancellation effectiveCancellation = cancellationWithInterruption(cancellation);
        effectiveCancellation.checkCancelled();
        final VersionOutput.Identity identity = identityOf(tool);
        final FeatureProbes.Plan plan = FeatureProbes.plan(
                tool.kind(), identity, feature, tool.has(ToolFeature.WASM32_TARGET));
        if (plan == null) {
            return false;
        }
        if (!plan.requiresRun()) {
            return Boolean.TRUE.equals(plan.constant());
        }
        return this.probeFeature(tool, feature, plan, effectiveCancellation);
    }

    /**
     * Creates a package-visible probe with injected platform, locations and runner.
     *
     * @param os operating-system semantics
     * @param environment discovery environment
     * @param knownLocations known-location provider
     * @param runner process seam
     * @return a new probe with a fresh memo and default limits
     * @throws NullPointerException if an argument, environment key or value is {@code null}
     */
    @NotNull
    static ToolchainProbe create(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            @NotNull final KnownLocations knownLocations,
            @NotNull final ProbeRunner runner) {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(knownLocations, "knownLocations");
        Objects.requireNonNull(runner, "runner");
        return new ToolchainProbe(
                os,
                copyEnvironment(os, environment),
                Map.of(),
                DEFAULT_LIMITS,
                knownLocations,
                false,
                runner,
                new ProbeMemo());
    }

    /**
     * Returns a bounded configuration description without environment values.
     *
     * @return text of at most 512 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("ToolchainProbe[configured=");
        text.append(this.configured.keySet()).append(", environment of ")
                .append(this.environment.size()).append(" variables]");
        if (text.length() <= MAX_TO_STRING) {
            return text.toString();
        }
        text.setLength(MAX_TO_STRING - 3);
        return text.append("...").toString();
    }

    /**
     * Enumerates and version-probes candidates for find or report.
     *
     * @param kind requested kind
     * @param cancellation cancellation token
     * @param stopAtFirst whether to build the first installation
     * @return scan result
     */
    @NotNull
    private Scan scan(@NotNull final ToolKind kind,
            @NotNull final Cancellation cancellation,
            final boolean stopAtFirst) {
        cancellation.checkCancelled();
        final Discovery discovery = new Discovery(
                this.os,
                this.environment,
                this.knownLocations,
                (final Path executable, final Cancellation token) -> this.bindir(executable, token));
        final List<Discovery.Candidate> candidates = discovery.candidates(kind, this.configured, cancellation);
        final List<ProbeCandidate> report = new ArrayList<>(candidates.size());
        final Map<FileKey, Path> seen = new LinkedHashMap<>();
        int probed = 0;

        for (final Discovery.Candidate candidate : candidates) {
            cancellation.checkCancelled();
            if (candidate.reason() != null) {
                report.add(new ProbeCandidate(candidate.path(), candidate.source(), false, candidate.reason()));
                continue;
            }
            final FileData file = fileData(candidate.path());
            if (file == null) {
                report.add(new ProbeCandidate(
                        candidate.path(), candidate.source(), false, "file attributes cannot be read"));
                continue;
            }
            final FileKey fileKey = new FileKey(
                    file.realPath(), candidate.path().getFileName().toString(), candidate.prefix());
            final Path first = seen.putIfAbsent(fileKey, candidate.path());
            if (first != null) {
                report.add(new ProbeCandidate(
                        candidate.path(), candidate.source(), false, "same file as " + first));
                continue;
            }
            if (probed++ >= MAX_CANDIDATES) {
                report.add(new ProbeCandidate(
                        candidate.path(),
                        candidate.source(),
                        false,
                        "not probed: candidate limit 64 reached"));
                continue;
            }
            final VersionProbeResult versionResult = this.version(kind, candidate, file, cancellation);
            final String rejection = versionRejection(kind, versionResult);
            if (rejection != null) {
                report.add(new ProbeCandidate(candidate.path(), candidate.source(), false, rejection));
                continue;
            }
            final ToolVersion version = Objects.requireNonNull(versionResult.output().version(), "parsed version");
            report.add(new ProbeCandidate(
                    candidate.path(), candidate.source(), true, "version " + version.number()));
            if (stopAtFirst) {
                final String fingerprint = Fingerprints.of(
                        kind,
                        candidate.path(),
                        file.realPath(),
                        file.size(),
                        file.mtime(),
                        candidate.prefix(),
                        versionResult.run().stdout(),
                        versionResult.run().stderr());
                final Set<ToolFeature> features = this.features(
                        kind, candidate, versionResult.output(), fingerprint, cancellation);
                final ToolInstallation installation = new ToolInstallation(
                        kind,
                        candidate.path(),
                        file.realPath(),
                        candidate.source(),
                        version,
                        versionResult.output().defaultTarget(),
                        candidate.prefix(),
                        features,
                        fingerprint);
                return new Scan(List.copyOf(report), installation);
            }
        }
        return new Scan(List.copyOf(report), null);
    }

    /**
     * Reads real path, size and modification time as one candidate identity step.
     *
     * @param executable as-found path
     * @return file data, or {@code null} when attributes cannot be read
     */
    @Nullable
    private static FileData fileData(@NotNull final Path executable) {
        try {
            final Path realPath = executable.toRealPath();
            return new FileData(realPath, Files.size(realPath), Files.getLastModifiedTime(realPath));
        } catch (final IOException | SecurityException exception) {
            return null;
        }
    }

    /**
     * Returns a memoized version command result for one complete file identity.
     *
     * @param kind requested kind
     * @param candidate executable and prefix
     * @param file real file identity
     * @param cancellation cancellation token
     * @return settled version result
     */
    @NotNull
    private VersionProbeResult version(@NotNull final ToolKind kind,
            @NotNull final Discovery.Candidate candidate,
            @NotNull final FileData file,
            @NotNull final Cancellation cancellation) {
        final ProbeMemo.VersionKey key = new ProbeMemo.VersionKey(
                kind.name(),
                candidate.path(),
                candidate.prefix(),
                file.realPath(),
                file.size(),
                file.mtime(),
                this.probeEnvironmentValues,
                this.limits);
        return this.memo.get(key, cancellation, () -> {
            cancellation.checkCancelled();
            final List<String> arguments = new ArrayList<>(candidate.prefix());
            arguments.addAll(kind.versionArguments());
            final Command command = Command.of(candidate.path().toString(), arguments)
                    .withEnvironment(this.probeEnvironment);
            final ProbeRun run = this.runner.run(command, this.limits, cancellation);
            if (run.status() == ProbeRun.Status.CANCELLED) {
                throwCancellation(cancellation);
            }
            final VersionOutput output = run.status() == ProbeRun.Status.EXITED && run.exitCode() == 0
                    ? VersionOutput.parse(kind, run.stdout() + '\n' + run.stderr())
                    : VersionOutput.parse(kind, "");
            final VersionProbeResult result = new VersionProbeResult(run, output);
            return new ProbeMemo.Attempt<>(result, memoizable(run.status()));
        });
    }

    /**
     * Maps a settled version result to its stable rejection phrase.
     *
     * @param kind requested kind
     * @param result probe result
     * @return rejection phrase, or {@code null} for an accepted version
     * @throws IllegalStateException if a cancelled result escapes the probe boundary
     */
    @Nullable
    private static String versionRejection(@NotNull final ToolKind kind,
            @NotNull final VersionProbeResult result) {
        final ProbeRun run = result.run();
        return switch (run.status()) {
            case FAILED_TO_START -> "cannot start: " + run.detail();
            case TIMED_OUT -> "version command timed out";
            case OUTPUT_LIMIT -> "version command produced too much output";
            case CANCELLED -> throw new IllegalStateException("cancelled version result escaped boundary");
            case EXITED -> {
                if (run.exitCode() != 0) {
                    yield "version command exited with code " + run.exitCode();
                }
                if (result.output().version() != null) {
                    yield null;
                }
                if (kind == ToolKind.GCC && result.output().identity() == VersionOutput.Identity.CLANG) {
                    yield "reports clang, not gcc";
                }
                if ((kind == ToolKind.CLANG || kind == ToolKind.CLANG_CL)
                        && result.output().identity() == VersionOutput.Identity.GNU) {
                    yield "reports gcc, not clang";
                }
                yield "unrecognised version output";
            }
        };
    }

    /**
     * Eagerly evaluates every applicable feature in enum declaration order.
     *
     * @param kind installed kind
     * @param candidate executable and prefix
     * @param output parsed version output
     * @param fingerprint installation fingerprint
     * @param cancellation cancellation token
     * @return immutable enum-ordered successful set
     */
    @NotNull
    private Set<ToolFeature> features(@NotNull final ToolKind kind,
            @NotNull final Discovery.Candidate candidate,
            @NotNull final VersionOutput output,
            @NotNull final String fingerprint,
            @NotNull final Cancellation cancellation) {
        final EnumSet<ToolFeature> features = EnumSet.noneOf(ToolFeature.class);
        for (final ToolFeature feature : ToolFeature.values()) {
            cancellation.checkCancelled();
            final FeatureProbes.Plan plan = FeatureProbes.plan(kind, output.identity(), feature, output.wasm32());
            if (plan == null) {
                continue;
            }
            final boolean supported;
            if (plan.requiresRun()) {
                supported = this.probeFeature(
                        candidate.path(), candidate.prefix(), fingerprint, feature, plan, cancellation);
            } else {
                supported = Boolean.TRUE.equals(plan.constant());
            }
            if (supported) {
                features.add(feature);
            }
        }
        return Collections.unmodifiableSet(features);
    }

    /**
     * Executes or reuses one installation's active feature probe.
     *
     * @param tool public installation
     * @param feature requested feature
     * @param plan executable plan
     * @param cancellation cancellation token
     * @return whether the command exited zero
     */
    private boolean probeFeature(@NotNull final ToolInstallation tool,
            @NotNull final ToolFeature feature,
            @NotNull final FeatureProbes.Plan plan,
            @NotNull final Cancellation cancellation) {
        return this.probeFeature(
                tool.executable(), tool.prefixArguments(), tool.fingerprint(), feature, plan, cancellation);
    }

    /**
     * Executes or reuses one active feature probe by fingerprint.
     *
     * @param executable as-found executable
     * @param prefix prefix arguments
     * @param fingerprint installation fingerprint
     * @param feature requested feature
     * @param plan executable plan
     * @param cancellation cancellation token
     * @return whether the command exited zero
     */
    private boolean probeFeature(@NotNull final Path executable,
            @NotNull final List<String> prefix,
            @NotNull final String fingerprint,
            @NotNull final ToolFeature feature,
            @NotNull final FeatureProbes.Plan plan,
            @NotNull final Cancellation cancellation) {
        final ProbeMemo.FeatureKey key = new ProbeMemo.FeatureKey(
                fingerprint, feature, this.probeEnvironmentValues, this.limits);
        return this.memo.get(key, cancellation, () -> {
            cancellation.checkCancelled();
            final List<String> arguments = new ArrayList<>(prefix);
            arguments.addAll(plan.arguments());
            final Command baseCommand = Command.of(executable.toString(), arguments)
                    .withEnvironment(this.probeEnvironment);
            final Command command = plan.stdin() == null
                    ? baseCommand
                    : baseCommand.withStdin(Stdin.utf8(plan.stdin()));
            final ProbeRun run = this.runner.run(command, this.limits, cancellation);
            if (run.status() == ProbeRun.Status.CANCELLED) {
                throwCancellation(cancellation);
            }
            final boolean supported = run.status() == ProbeRun.Status.EXITED && run.exitCode() == 0;
            return new ProbeMemo.Attempt<>(supported, memoizable(run.status()));
        });
    }

    /**
     * Resolves one llvm-config bindir command and memoizes only a validated directory.
     *
     * @param executable as-found llvm-config path
     * @param cancellation cancellation token
     * @return directory or stable failure reason
     */
    @NotNull
    private Discovery.BindirResult bindir(@NotNull final Path executable,
            @NotNull final Cancellation cancellation) {
        final FileData file = fileData(executable);
        if (file == null) {
            return new Discovery.BindirResult(null, "file attributes cannot be read");
        }
        final ProbeMemo.BindirKey key = new ProbeMemo.BindirKey(
                executable,
                file.realPath(),
                file.size(),
                file.mtime(),
                this.probeEnvironmentValues,
                this.limits);
        return this.memo.get(key, cancellation, () -> {
            cancellation.checkCancelled();
            final Command command = Command.of(executable.toString(), "--bindir")
                    .withEnvironment(this.probeEnvironment);
            final ProbeRun run = this.runner.run(command, this.limits, cancellation);
            if (run.status() == ProbeRun.Status.CANCELLED) {
                throwCancellation(cancellation);
            }
            final Discovery.BindirResult result = bindirResult(run);
            return new ProbeMemo.Attempt<>(result, memoizable(run.status()) && result.directory() != null);
        });
    }

    /**
     * Converts one llvm-config run to a directory or stable lower-case reason.
     *
     * @param run settled process result
     * @return bindir result
     * @throws IllegalStateException if a cancelled result escapes the probe boundary
     */
    @NotNull
    private static Discovery.BindirResult bindirResult(@NotNull final ProbeRun run) {
        return switch (run.status()) {
            case FAILED_TO_START -> new Discovery.BindirResult(null, "cannot start: " + run.detail());
            case TIMED_OUT -> new Discovery.BindirResult(null, "timed out");
            case OUTPUT_LIMIT -> new Discovery.BindirResult(null, "produced too much output");
            case CANCELLED -> throw new IllegalStateException("cancelled bindir result escaped boundary");
            case EXITED -> {
                if (run.exitCode() != 0) {
                    yield new Discovery.BindirResult(null, "exited with code " + run.exitCode());
                }
                final String first = firstNonBlankLine(run.stdout());
                if (first == null) {
                    yield new Discovery.BindirResult(null, "printed no absolute directory");
                }
                final Path directory;
                try {
                    directory = Path.of(first);
                } catch (final InvalidPathException exception) {
                    yield new Discovery.BindirResult(null, "printed no absolute directory");
                }
                if (!directory.isAbsolute()) {
                    yield new Discovery.BindirResult(null, "printed no absolute directory");
                }
                if (!Files.isDirectory(directory)) {
                    yield new Discovery.BindirResult(null, "directory does not exist");
                }
                yield new Discovery.BindirResult(directory.normalize(), "");
            }
        };
    }

    /**
     * Returns the first non-blank LF, CRLF or CR-delimited line.
     *
     * @param text command output
     * @return trimmed line or {@code null}
     */
    @Nullable
    private static String firstNonBlankLine(@NotNull final String text) {
        int start = 0;
        for (int index = 0; index <= text.length(); index++) {
            final boolean end = index == text.length();
            final char character = end ? '\0' : text.charAt(index);
            if (end || character == '\n' || character == '\r') {
                final String line = text.substring(start, index).trim();
                if (!line.isEmpty()) {
                    return line;
                }
                if (!end && character == '\r' && index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                start = index + 1;
            }
        }
        return null;
    }

    /**
     * Reports whether one process status is safe to retain.
     *
     * @param status probe status
     * @return {@code true} for exited and output-limit outcomes
     */
    private static boolean memoizable(@NotNull final ProbeRun.Status status) {
        return status == ProbeRun.Status.EXITED || status == ProbeRun.Status.OUTPUT_LIMIT;
    }

    /**
     * Converts a process cancellation to the caller's token exception or the shared interruption exception.
     *
     * @param cancellation caller token
     * @throws CancelledException always
     */
    private static void throwCancellation(@NotNull final Cancellation cancellation) {
        cancellation.checkCancelled();
        throw CancelledException.shared();
    }

    /**
     * Infers the compiler identity needed for an installation supplied to {@link #supports}.
     *
     * @param tool installation
     * @return compiler or non-compiler identity
     */
    @NotNull
    private static VersionOutput.Identity identityOf(@NotNull final ToolInstallation tool) {
        if (tool.kind() == ToolKind.GCC) {
            return VersionOutput.Identity.GNU;
        }
        if (tool.kind() == ToolKind.CLANG) {
            return VersionOutput.Identity.CLANG;
        }
        if (tool.kind() == ToolKind.CC) {
            return tool.version().vendor() == ToolVendor.GNU
                    ? VersionOutput.Identity.GNU
                    : VersionOutput.Identity.CLANG;
        }
        return VersionOutput.Identity.OTHER;
    }

    /**
     * Combines cooperative cancellation with the calling thread's interrupt status.
     *
     * <p>The interruption component reads {@link Thread#isInterrupted()} and therefore leaves the status set for the
     * thread owner. The caller's token stays first so a more specific cancellation exception retains precedence.
     *
     * @param cancellation caller-supplied cancellation token
     * @return cancellation that also observes interruption
     */
    @NotNull
    private static Cancellation cancellationWithInterruption(@NotNull final Cancellation cancellation) {
        return Cancellation.anyOf(cancellation, INTERRUPTION);
    }

    /**
     * Copies and validates an environment with platform name ordering.
     *
     * @param os operating-system semantics
     * @param environment source map
     * @return unmodifiable sorted copy
     * @throws NullPointerException if the map, a key or a value is {@code null}
     */
    @NotNull
    private static SortedMap<String, String> copyEnvironment(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment) {
        Objects.requireNonNull(os, "os");
        Objects.requireNonNull(environment, "environment");
        final Comparator<String> comparator = os.isWindows()
                ? String.CASE_INSENSITIVE_ORDER
                : Comparator.naturalOrder();
        final TreeMap<String, String> copy = new TreeMap<>(comparator);
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "environment contains null key");
            final String value = Objects.requireNonNull(
                    entry.getValue(), "environment contains null value for " + name);
            copy.remove(name);
            copy.put(name, value);
        }
        return Collections.unmodifiableSortedMap(copy);
    }

    /**
     * Builds the explicit minimal child policy and its sorted key representation.
     *
     * @param os operating-system semantics
     * @param environment discovery environment
     * @return child policy and resolved values
     */
    @NotNull
    private static ProbeEnvironment probeEnvironment(@NotNull final OsFamily os,
            @NotNull final SortedMap<String, String> environment) {
        final List<String> names = os.isWindows()
                ? ProcessEnvironment.WINDOWS_MINIMAL_NAMES
                : ProcessEnvironment.POSIX_MINIMAL_NAMES;
        final Comparator<String> comparator = os.isWindows()
                ? String.CASE_INSENSITIVE_ORDER
                : Comparator.naturalOrder();
        final TreeMap<String, String> values = new TreeMap<>(comparator);
        ProcessEnvironment policy = ProcessEnvironment.empty();
        for (final String name : names) {
            final Map.Entry<String, String> entry = findEnvironment(environment, name, os.isWindows());
            if (entry != null) {
                values.put(entry.getKey(), entry.getValue());
                policy = policy.with(entry.getKey(), entry.getValue());
            }
        }
        values.put("LC_ALL", "C");
        values.put("LANG", "C");
        policy = policy.with("LC_ALL", "C").with("LANG", "C");
        return new ProbeEnvironment(policy, Collections.unmodifiableSortedMap(values));
    }

    /**
     * Finds an environment entry under selected name semantics.
     *
     * @param environment environment snapshot
     * @param name requested name
     * @param ignoreCase whether names compare case-insensitively
     * @return matching entry or {@code null}
     */
    @Nullable
    private static Map.Entry<String, String> findEnvironment(@NotNull final SortedMap<String, String> environment,
            @NotNull final String name,
            final boolean ignoreCase) {
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            if (ignoreCase ? entry.getKey().equalsIgnoreCase(name) : entry.getKey().equals(name)) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Lazily initializes the system environment exactly once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class SystemHolder {

        /**
         * Shared system probe.
         */
        @NotNull
        private static final ToolchainProbe INSTANCE = createSystem();

        /**
         * Prevents instantiation of the lazy holder.
         */
        private SystemHolder() {
        }

        /**
         * Snapshots the process environment and wires the real execution seam.
         *
         * @return shared configuration
         */
        @NotNull
        private static ToolchainProbe createSystem() {
            final OsFamily os = OsFamily.current();
            final SortedMap<String, String> environment = copyEnvironment(os, System.getenv());
            return new ToolchainProbe(
                    os,
                    environment,
                    Map.of(),
                    DEFAULT_LIMITS,
                    KnownLocations.create(os, environment),
                    true,
                    (final Command command, final ExecLimits limits, final Cancellation cancellation) ->
                            ProbeRun.from(Exec.run(command, limits, cancellation)),
                    new ProbeMemo());
        }
    }

    /**
     * Carries a candidate's resolved file identity.
     *
     * @param realPath resolved path
     * @param size file size
     * @param mtime modification time
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FileData(@NotNull Path realPath, long size, @NotNull FileTime mtime) {
    }

    /**
     * De-duplicates candidates by real path, invoked file name and prefix arguments.
     *
     * <p>Multi-call binaries can dispatch on {@code argv[0]}, so aliases with different invoked file names remain
     * independently probeable while repeated aliases with the same name coalesce.
     *
     * @param realPath resolved path
     * @param invokedName file name supplied as {@code argv[0]}
     * @param prefix prefix arguments
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FileKey(@NotNull Path realPath, @NotNull String invokedName, @NotNull List<String> prefix) {

        /**
         * Snapshots prefix arguments and rejects absent identity components.
         *
         * @throws NullPointerException if a component or prefix element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        FileKey {
            Objects.requireNonNull(realPath, "realPath");
            Objects.requireNonNull(invokedName, "invokedName");
            prefix = List.copyOf(Objects.requireNonNull(prefix, "prefix"));
        }
    }

    /**
     * Holds a settled version process and parsed output.
     *
     * @param run process result
     * @param output parsed output
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record VersionProbeResult(@NotNull ProbeRun run, @NotNull VersionOutput output) {
    }

    /**
     * Carries an immutable candidate report and optional first installation.
     *
     * @param report candidate report
     * @param installation accepted installation or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Scan(@NotNull List<ProbeCandidate> report, @Nullable ToolInstallation installation) {
    }

    /**
     * Carries the child environment policy and its content-key values.
     *
     * @param policy explicit environment policy
     * @param values sorted values
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ProbeEnvironment(@NotNull ProcessEnvironment policy,
            @NotNull SortedMap<String, String> values) {
    }
}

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

import de.splatgames.aether.nodes.process.exec.Command;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Describes one executable installation accepted by toolchain discovery.
 *
 * <p>{@link #executable()} is the absolute normalized path as found and is the path that commands execute. Symlinks are
 * retained because multi-call binaries select behaviour from the invoked name. {@link #realPath()} is the resolved path
 * used only for de-duplication and fingerprinting. Features are the immutable result of all applicable probes at
 * discovery time.
 *
 * <h2>Cache keys</h2>
 * {@link #fingerprint()} covers kind, both paths, file size and modification time, prefix arguments, and captured
 * version output. A rebuilt tool with identical size, modification time and version output therefore retains its
 * fingerprint.
 * Callers can contribute the value directly to their own content keys:
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=keyMaterial :
 * final ToolInstallation compiler = probe.find(ToolKind.CC);
 * return compiler == null ? "none" : compiler.fingerprint();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolchainProbe#find(ToolKind)
 */
public final class ToolInstallation {

    /**
     * Required lower-case SHA-256 representation.
     */
    @NotNull
    private static final Pattern FINGERPRINT = Pattern.compile("[0-9a-f]{64}");

    /**
     * Maximum bounded debug text length.
     */
    private static final int MAX_TO_STRING = 512;

    /**
     * Requested family identity.
     */
    @NotNull
    private final ToolKind kind;

    /**
     * Absolute normalized path invoked by commands.
     */
    @NotNull
    private final Path executable;

    /**
     * Real path captured before probing.
     */
    @NotNull
    private final Path realPath;

    /**
     * Discovery source label.
     */
    @NotNull
    private final String source;

    /**
     * Parsed identifying version.
     */
    @NotNull
    private final ToolVersion version;

    /**
     * Reported default target, when applicable.
     */
    @Nullable
    private final String defaultTarget;

    /**
     * Arguments placed before each caller-supplied argument.
     */
    @NotNull
    private final @Unmodifiable List<String> prefixArguments;

    /**
     * Features whose applicable probes succeeded.
     */
    @NotNull
    private final @Unmodifiable Set<ToolFeature> features;

    /**
     * Stable content-derived key.
     */
    @NotNull
    private final String fingerprint;

    /**
     * Creates one validated installation after successful probing.
     *
     * @param kind requested kind
     * @param executable absolute normalized as-found path
     * @param realPath real file path
     * @param source non-empty discovery source
     * @param version parsed version
     * @param defaultTarget reported target or {@code null}
     * @param prefixArguments arguments before caller arguments
     * @param features successful feature probes
     * @param fingerprint lower-case SHA-256 text
     * @throws NullPointerException if a required argument, prefix element or feature is {@code null}
     * @throws IllegalArgumentException if {@code source} is empty or {@code fingerprint} is not 64 lower-case
     *         hexadecimal digits
     */
    ToolInstallation(@NotNull final ToolKind kind,
            @NotNull final Path executable,
            @NotNull final Path realPath,
            @NotNull final String source,
            @NotNull final ToolVersion version,
            @Nullable final String defaultTarget,
            @NotNull final List<String> prefixArguments,
            @NotNull final Set<ToolFeature> features,
            @NotNull final String fingerprint) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.executable = Objects.requireNonNull(executable, "executable");
        this.realPath = Objects.requireNonNull(realPath, "realPath");
        this.source = Objects.requireNonNull(source, "source");
        this.version = Objects.requireNonNull(version, "version");
        this.defaultTarget = defaultTarget;
        this.prefixArguments = List.copyOf(Objects.requireNonNull(prefixArguments, "prefixArguments"));
        Objects.requireNonNull(features, "features");
        final EnumSet<ToolFeature> featureCopy = features.isEmpty()
                ? EnumSet.noneOf(ToolFeature.class)
                : EnumSet.copyOf(features);
        this.features = Collections.unmodifiableSet(featureCopy);
        this.fingerprint = Objects.requireNonNull(fingerprint, "fingerprint");
        if (source.isEmpty()) {
            throw new IllegalArgumentException("source must not be empty");
        }
        if (!FINGERPRINT.matcher(fingerprint).matches()) {
            throw new IllegalArgumentException("fingerprint must contain 64 lower-case hexadecimal digits");
        }
    }

    /**
     * Returns the requested tool family.
     *
     * @return stable kind identity
     */
    @NotNull
    @Contract(pure = true)
    public ToolKind kind() {
        return this.kind;
    }

    /**
     * Returns the absolute normalized path as found, retaining symlinks and the multi-call program name.
     *
     * @return path executed by {@link #command(List)}
     */
    @NotNull
    @Contract(pure = true)
    public Path executable() {
        return this.executable;
    }

    /**
     * Returns the executable's resolved real path at version-probe time.
     *
     * @return path used for de-duplication and fingerprinting
     */
    @NotNull
    @Contract(pure = true)
    public Path realPath() {
        return this.realPath;
    }

    /**
     * Returns the discovery source that first produced the accepted candidate.
     *
     * @return a stable source value such as {@code configured}, {@code PATH}, or {@code known location}
     */
    @NotNull
    @Contract(pure = true)
    public String source() {
        return this.source;
    }

    /**
     * Returns the parsed identifying version.
     *
     * @return immutable version value
     */
    @NotNull
    @Contract(pure = true)
    public ToolVersion version() {
        return this.version;
    }

    /**
     * Returns the compiler or LLVM backend target reported by its version command.
     *
     * @return a bounded target triple, or {@code null} when the kind reports none
     */
    @Nullable
    @Contract(pure = true)
    public String defaultTarget() {
        return this.defaultTarget;
    }

    /**
     * Returns arguments inserted after the executable and before every operation's arguments.
     *
     * @return immutable prefix in invocation order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> prefixArguments() {
        return this.prefixArguments;
    }

    /**
     * Returns all applicable features whose probes succeeded when discovery accepted the installation.
     *
     * @return immutable set iterating in {@link ToolFeature} declaration order
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<ToolFeature> features() {
        return this.features;
    }

    /**
     * Reports whether discovery established one feature.
     *
     * @param feature requested feature
     * @return {@code true} when {@link #features()} contains {@code feature}
     * @throws NullPointerException if {@code feature} is {@code null}
     */
    @Contract(pure = true)
    public boolean has(@NotNull final ToolFeature feature) {
        return this.features.contains(Objects.requireNonNull(feature, "feature"));
    }

    /**
     * Returns content-derived cache-key material for the probed installation.
     *
     * @return exactly 64 lower-case hexadecimal digits
     */
    @NotNull
    @Contract(pure = true)
    public String fingerprint() {
        return this.fingerprint;
    }

    /**
     * Creates a command by appending caller arguments after the installation prefix.
     *
     * <p>The result keeps {@link Command#of(String, String...)} defaults: minimal environment, empty input and a fresh
     * temporary directory. Discovery configuration does not leak into later invocations.
     *
     * @param arguments operation arguments after the prefix
     * @return a new immutable command
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument contains NUL
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command command(@NotNull final String @NotNull ... arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final List<String> combined = new ArrayList<>(this.prefixArguments.size() + arguments.length);
        combined.addAll(this.prefixArguments);
        Collections.addAll(combined, arguments);
        return Command.of(this.executable.toString(), combined);
    }

    /**
     * Creates a command by appending a list snapshot after the installation prefix.
     *
     * <p>The result keeps {@link Command#of(String, List)} defaults: minimal environment, empty input and a fresh
     * temporary directory. Discovery configuration does not leak into later invocations.
     *
     * @param arguments operation arguments after the prefix
     * @return a new immutable command
     * @throws NullPointerException if {@code arguments} or an element is {@code null}
     * @throws IllegalArgumentException if an argument contains NUL
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public Command command(@NotNull final List<String> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        final List<String> combined = new ArrayList<>(this.prefixArguments.size() + arguments.size());
        combined.addAll(this.prefixArguments);
        combined.addAll(arguments);
        return Command.of(this.executable.toString(), combined);
    }

    /**
     * Compares all observed installation fields.
     *
     * @param other candidate value
     * @return {@code true} when every installation field is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ToolInstallation installation
                && this.kind.equals(installation.kind)
                && this.executable.equals(installation.executable)
                && this.realPath.equals(installation.realPath)
                && this.source.equals(installation.source)
                && this.version.equals(installation.version)
                && Objects.equals(this.defaultTarget, installation.defaultTarget)
                && this.prefixArguments.equals(installation.prefixArguments)
                && this.features.equals(installation.features)
                && this.fingerprint.equals(installation.fingerprint);
    }

    /**
     * Hashes the high-entropy installation fingerprint.
     *
     * @return {@link #fingerprint()} hash
     */
    @Override
    public int hashCode() {
        return this.fingerprint.hashCode();
    }

    /**
     * Returns a bounded summary containing kind, version, executable and successful feature identifiers.
     *
     * @return text of at most 512 UTF-16 units
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("ToolInstallation[")
                .append(this.kind.name())
                .append(' ')
                .append(this.version.number())
                .append(' ')
                .append(this.executable)
                .append(" features=[");
        int index = 0;
        for (final ToolFeature feature : this.features) {
            if (index++ > 0) {
                text.append(", ");
            }
            text.append(feature.id());
        }
        text.append("]]");
        if (text.length() <= MAX_TO_STRING) {
            return text.toString();
        }
        text.setLength(MAX_TO_STRING - 3);
        return text.append("...").toString();
    }
}

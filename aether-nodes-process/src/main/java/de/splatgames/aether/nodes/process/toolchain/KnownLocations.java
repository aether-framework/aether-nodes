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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Supplies deterministic platform locations searched after the discovery path.
 *
 * <p>The dynamic Linux LLVM list is a flat scan of one {@code usr/lib} directory and never recurses. Missing standard
 * locations are retained in the list and silently skipped by discovery.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class KnownLocations {

    /**
     * Linux LLVM installation-directory grammar.
     */
    @NotNull
    private static final Pattern LLVM_DIRECTORY = Pattern.compile("llvm-([1-9][0-9]{0,2})");

    /**
     * Operating-system location rules.
     */
    @NotNull
    private final OsFamily os;

    /**
     * Discovery environment snapshot.
     */
    @NotNull
    private final Map<String, String> environment;

    /**
     * Injectable root corresponding to {@code /usr/lib}.
     */
    @NotNull
    private final Path usrLib;

    /**
     * Optional complete list override for tests.
     */
    @NotNull
    private final @Unmodifiable List<Path> llvmOverride;

    /**
     * Optional common-location override for tests.
     */
    @NotNull
    private final @Unmodifiable List<Path> commonOverride;

    /**
     * Whether override lists replace operating-system rules.
     */
    private final boolean overridden;

    /**
     * Creates platform-backed known-location rules.
     *
     * @param os operating-system family
     * @param environment discovery environment snapshot
     * @param usrLib Linux LLVM parent directory
     * @throws NullPointerException if an argument is {@code null}
     */
    private KnownLocations(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            @NotNull final Path usrLib) {
        this.os = Objects.requireNonNull(os, "os");
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        this.usrLib = Objects.requireNonNull(usrLib, "usrLib");
        this.llvmOverride = List.of();
        this.commonOverride = List.of();
        this.overridden = false;
    }

    /**
     * Creates explicit lists for deterministic discovery tests.
     *
     * @param llvmDirectories directories used only by LLVM-oriented kinds
     * @param commonDirectories directories used by every kind
     */
    private KnownLocations(@NotNull final List<Path> llvmDirectories,
            @NotNull final List<Path> commonDirectories) {
        this.os = OsFamily.OTHER_POSIX;
        this.environment = Map.of();
        this.usrLib = Path.of("/usr/lib");
        this.llvmOverride = List.copyOf(llvmDirectories);
        this.commonOverride = List.copyOf(commonDirectories);
        this.overridden = true;
    }

    /**
     * Creates the standard rules with an injectable Linux root.
     *
     * @param os operating-system family
     * @param environment discovery environment
     * @param usrLib directory corresponding to {@code /usr/lib}
     * @return immutable known-location provider
     */
    @NotNull
    static KnownLocations create(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            @NotNull final Path usrLib) {
        return new KnownLocations(os, environment, usrLib);
    }

    /**
     * Creates the standard rules for the real {@code /usr/lib} root.
     *
     * @param os operating-system family
     * @param environment discovery environment
     * @return immutable known-location provider
     */
    @NotNull
    static KnownLocations create(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment) {
        return new KnownLocations(os, environment, Path.of("/usr/lib"));
    }

    /**
     * Creates explicit LLVM-specific and common directory lists.
     *
     * @param llvmDirectories LLVM-only directories
     * @param commonDirectories directories for every kind
     * @return immutable provider
     */
    @NotNull
    static KnownLocations of(@NotNull final List<Path> llvmDirectories,
            @NotNull final List<Path> commonDirectories) {
        return new KnownLocations(llvmDirectories, commonDirectories);
    }

    /**
     * Returns the standard ordered locations for one operating-system family.
     *
     * @param os operating-system family
     * @param environment discovery environment
     * @param llvmDirectories whether LLVM-specific locations precede common locations
     * @return immutable ordered paths
     */
    @NotNull
    static @Unmodifiable List<Path> forOs(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            final boolean llvmDirectories) {
        return forOs(os, environment, llvmDirectories, Path.of("/usr/lib"));
    }

    /**
     * Returns standard locations with an injectable Linux LLVM parent.
     *
     * @param os operating-system family
     * @param environment discovery environment
     * @param llvmDirectories whether LLVM-specific locations precede common locations
     * @param usrLib directory corresponding to {@code /usr/lib}
     * @return immutable ordered paths
     */
    @NotNull
    static @Unmodifiable List<Path> forOs(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            final boolean llvmDirectories,
            @NotNull final Path usrLib) {
        return create(os, environment, usrLib).directories(llvmDirectories);
    }

    /**
     * Returns LLVM-specific locations, when requested, followed by common locations.
     *
     * @param includeLlvm whether LLVM-specific directories apply
     * @return immutable ordered paths
     */
    @NotNull
    @Unmodifiable
    List<Path> directories(final boolean includeLlvm) {
        return this.directories(includeLlvm, Cancellation.NONE);
    }

    /**
     * Returns known locations while polling cancellation during the dynamic Linux scan.
     *
     * @param includeLlvm whether LLVM-specific directories apply
     * @param cancellation cancellation token
     * @return immutable ordered paths
     * @throws NullPointerException if {@code cancellation} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    @Unmodifiable
    List<Path> directories(final boolean includeLlvm,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.overridden) {
            final List<Path> paths = new ArrayList<>();
            if (includeLlvm) {
                paths.addAll(this.llvmOverride);
            }
            paths.addAll(this.commonOverride);
            return List.copyOf(paths);
        }
        final List<Path> paths = new ArrayList<>();
        switch (this.os) {
            case LINUX, OTHER_POSIX -> {
                if (includeLlvm) {
                    paths.addAll(linuxLlvm(this.usrLib, cancellation));
                }
                paths.add(Path.of("/usr/local/bin"));
                paths.add(Path.of("/usr/bin"));
            }
            case MAC -> {
                if (includeLlvm) {
                    paths.add(Path.of("/opt/homebrew/opt/llvm/bin"));
                    paths.add(Path.of("/usr/local/opt/llvm/bin"));
                }
                paths.add(Path.of("/opt/homebrew/bin"));
                paths.add(Path.of("/usr/local/bin"));
                paths.add(Path.of("/usr/bin"));
            }
            case WINDOWS -> {
                if (includeLlvm) {
                    final String programFiles = findEnvironment(this.environment, "ProgramFiles", true);
                    if (programFiles != null) {
                        try {
                            final Path root = Path.of(programFiles);
                            if (root.isAbsolute()) {
                                paths.add(root.resolve("LLVM").resolve("bin"));
                            }
                        } catch (final InvalidPathException ignored) {
                            // An invalid optional known location contributes no candidate.
                        }
                    }
                }
            }
        }
        return List.copyOf(paths);
    }

    /**
     * Scans one Linux library directory for numeric LLVM installations.
     *
     * @param usrLib candidate parent
     * @param cancellation cancellation token
     * @return existing matching {@code bin} directories in descending numeric order
     */
    @NotNull
    private static List<Path> linuxLlvm(@NotNull final Path usrLib,
            @NotNull final Cancellation cancellation) {
        final List<NumberedPath> matches = new ArrayList<>();
        try (Stream<Path> entries = Files.list(usrLib)) {
            final Iterator<Path> iterator = entries.iterator();
            int count = 0;
            while (iterator.hasNext() && count < 65_536) {
                if ((count & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final Path entry = iterator.next();
                final Matcher matcher = LLVM_DIRECTORY.matcher(entry.getFileName().toString());
                if (matcher.matches() && Files.isDirectory(entry)) {
                    matches.add(new NumberedPath(Integer.parseInt(matcher.group(1)), entry.resolve("bin")));
                }
                count++;
            }
        } catch (final IOException | SecurityException | UncheckedIOException ignored) {
            return List.of();
        }
        matches.sort(Comparator.comparingInt(NumberedPath::number).reversed()
                .thenComparing(numbered -> numbered.path().toString()));
        return matches.stream().map(NumberedPath::path).toList();
    }

    /**
     * Finds one environment name under selected case semantics.
     *
     * @param environment environment map
     * @param name requested name
     * @param ignoreCase whether names compare case-insensitively
     * @return value or {@code null}
     */
    @Nullable
    private static String findEnvironment(@NotNull final Map<String, String> environment,
            @NotNull final String name,
            final boolean ignoreCase) {
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            if (ignoreCase ? entry.getKey().equalsIgnoreCase(name) : entry.getKey().equals(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Couples a parsed numeric suffix with its directory.
     *
     * @param number numeric LLVM suffix
     * @param path matching bin directory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NumberedPath(int number, @NotNull Path path) {
    }
}

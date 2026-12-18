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
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Enumerates discovery candidates in fixed source, directory and version order.
 *
 * <p>File-system scans are flat and bounded to 4,096 path directories and 65,536 entries per directory. Candidate
 * execution, real-path de-duplication and the 64-probe limit remain the responsibility of {@link ToolchainProbe}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Discovery {

    /**
     * Maximum path directories read from one environment snapshot.
     */
    private static final int MAX_PATH_DIRECTORIES = 4_096;

    /**
     * Maximum entries considered from one flat directory listing.
     */
    private static final int MAX_DIRECTORY_ENTRIES = 65_536;

    /**
     * Maximum llvm-config programs run while searching the ordinary path.
     */
    private static final int MAX_LLVM_CONFIG_RUNS = 4;

    /**
     * Maximum symbolic links followed while distinguishing a dangling path from a loop.
     */
    private static final int MAX_SYMBOLIC_LINKS = 40;

    /**
     * Default Windows executable extensions in operating-system order.
     */
    @NotNull
    private static final List<String> DEFAULT_WINDOWS_EXTENSIONS = List.of(".COM", ".EXE", ".BAT", ".CMD");

    /**
     * Operating-system path and environment semantics.
     */
    @NotNull
    private final OsFamily os;

    /**
     * Immutable discovery environment snapshot.
     */
    @NotNull
    private final Map<String, String> environment;

    /**
     * Parsed absolute discovery path.
     */
    @NotNull
    private final List<Path> pathDirectories;

    /**
     * Parsed Windows executable extensions, or an empty POSIX list.
     */
    @NotNull
    private final List<String> pathExtensions;

    /**
     * Platform known-location provider.
     */
    @NotNull
    private final KnownLocations knownLocations;

    /**
     * Memo-aware llvm-config runner supplied by the probe.
     */
    @NotNull
    private final BindirResolver bindirResolver;

    /**
     * Creates one deterministic enumerator.
     *
     * @param os operating-system semantics
     * @param environment discovery environment
     * @param knownLocations known-location provider
     * @param bindirResolver llvm-config execution seam
     * @throws NullPointerException if an argument is {@code null}
     */
    Discovery(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            @NotNull final KnownLocations knownLocations,
            @NotNull final BindirResolver bindirResolver) {
        this.os = Objects.requireNonNull(os, "os");
        this.environment = Map.copyOf(Objects.requireNonNull(environment, "environment"));
        this.pathDirectories = pathDirectories(os, environment);
        this.pathExtensions = pathExtensions(os, environment);
        this.knownLocations = Objects.requireNonNull(knownLocations, "knownLocations");
        this.bindirResolver = Objects.requireNonNull(bindirResolver, "bindirResolver");
    }

    /**
     * Builds all ordered candidates and pre-probe rejection values for one kind.
     *
     * @param kind requested kind
     * @param configured configured path by kind
     * @param cancellation cancellation checked throughout bounded scans
     * @return ordered internal candidates
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    List<Candidate> candidates(@NotNull final ToolKind kind,
            @NotNull final Map<ToolKind, Path> configured,
            @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(configured, "configured");
        Objects.requireNonNull(cancellation, "cancellation");
        final Path configuredPath = configured.get(kind);
        if (configuredPath != null) {
            return List.of(direct(configuredPath, "configured", List.of()));
        }

        final List<Candidate> result = new ArrayList<>();
        addCommandVariable(kind, result, cancellation);
        if (kind.llvmDirectories()) {
            addEnvironmentLlvmConfig(kind, result, cancellation);
            addRootVariable("LLVM_HOME", kind, result, cancellation);
            addRootVariable("LLVM_ROOT", kind, result, cancellation);
            addRootVariable("WASI_SDK_PATH", kind, result, cancellation);
            addPathLlvmConfig(kind, result, cancellation);
        }
        if (kind == ToolKind.WASM_OPT) {
            addRootVariable("BINARYEN_ROOT", kind, result, cancellation);
        }
        for (final Path directory : this.pathDirectories) {
            cancellation.checkCancelled();
            scanDirectory(directory, kind, "PATH", result, cancellation);
        }
        for (final Path directory : this.knownLocations.directories(kind.llvmDirectories(), cancellation)) {
            cancellation.checkCancelled();
            if (Files.isDirectory(directory)) {
                scanDirectory(directory, kind, "known location", result, cancellation);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Adds CC or AR command-variable candidates applicable to the kind.
     *
     * @param kind requested kind
     * @param result destination list
     * @param cancellation cancellation token
     */
    private void addCommandVariable(@NotNull final ToolKind kind,
            @NotNull final List<Candidate> result,
            @NotNull final Cancellation cancellation) {
        final String variable;
        if (kind == ToolKind.CC || kind == ToolKind.CLANG || kind == ToolKind.GCC) {
            variable = "CC";
        } else if (kind == ToolKind.AR || kind == ToolKind.LLVM_AR) {
            variable = "AR";
        } else {
            return;
        }
        final String value = this.environment(variable);
        if (value == null) {
            return;
        }
        if (value.isBlank()) {
            result.add(Candidate.rejected(Path.of(""), "env " + variable, variable + " is empty"));
            return;
        }
        final List<String> words = ShellWords.split(value, !this.os.isWindows());
        if (words == null) {
            result.add(Candidate.rejected(
                    Path.of(""), "env " + variable, variable + " has an unterminated quote"));
            return;
        }
        if (words.isEmpty() || words.getFirst().isEmpty()) {
            result.add(Candidate.rejected(Path.of(""), "env " + variable, variable + " is empty"));
            return;
        }
        final ResolvedProgram program = this.resolveProgram(words.getFirst(), cancellation);
        if (program.reason() != null) {
            result.add(Candidate.rejected(program.path(), "env " + variable, program.reason()));
            return;
        }
        final List<String> prefix = words.subList(1, words.size());
        if (containsNul(prefix)) {
            result.add(Candidate.rejected(
                    program.path(), "env " + variable, prefix, "invalid command argument"));
            return;
        }
        result.add(direct(program.path(), "env " + variable, prefix));
    }

    /**
     * Adds an explicit LLVM_CONFIG directory or its stable failure record.
     *
     * @param kind requested kind
     * @param result destination candidates
     * @param cancellation cancellation token
     */
    private void addEnvironmentLlvmConfig(@NotNull final ToolKind kind,
            @NotNull final List<Candidate> result,
            @NotNull final Cancellation cancellation) {
        final String value = this.environment("LLVM_CONFIG");
        if (value == null || value.isBlank()) {
            return;
        }
        final ResolvedProgram program = this.resolveProgram(value, cancellation);
        if (program.reason() != null) {
            result.add(Candidate.rejected(
                    program.path(), "env LLVM_CONFIG", "llvm-config --bindir failed: " + program.reason()));
            return;
        }
        addBindir(program.path(), kind, "env LLVM_CONFIG", result, cancellation);
    }

    /**
     * Converts one root environment variable to its bin directory and scans it.
     *
     * @param variable environment name
     * @param kind requested kind
     * @param result destination candidates
     * @param cancellation cancellation token
     */
    private void addRootVariable(@NotNull final String variable,
            @NotNull final ToolKind kind,
            @NotNull final List<Candidate> result,
            @NotNull final Cancellation cancellation) {
        final String value = this.environment(variable);
        if (value == null || value.isBlank()) {
            return;
        }
        final Path root;
        try {
            root = Path.of(value);
        } catch (final InvalidPathException exception) {
            result.add(Candidate.rejected(Path.of(""), "env " + variable, "invalid path"));
            return;
        }
        if (!root.isAbsolute()) {
            result.add(Candidate.rejected(root, "env " + variable, "not an absolute path"));
            return;
        }
        final Path bin = root.resolve("bin").normalize();
        if (!Files.isDirectory(bin)) {
            result.add(Candidate.rejected(bin, "env " + variable, "directory does not exist"));
            return;
        }
        scanDirectory(bin, kind, "env " + variable, result, cancellation);
    }

    /**
     * Runs at most four path-discovered llvm-config candidates until one bindir succeeds.
     *
     * @param kind requested kind
     * @param result destination candidates
     * @param cancellation cancellation token
     */
    private void addPathLlvmConfig(@NotNull final ToolKind kind,
            @NotNull final List<Candidate> result,
            @NotNull final Cancellation cancellation) {
        int runs = 0;
        for (final Path directory : this.pathDirectories) {
            cancellation.checkCancelled();
            final List<Path> programs = programPaths(directory, "llvm-config", true, cancellation);
            for (final Path program : programs) {
                if (runs++ >= MAX_LLVM_CONFIG_RUNS) {
                    return;
                }
                final BindirResult bindir = this.bindirResolver.resolve(program, cancellation);
                if (bindir.directory() != null) {
                    scanDirectory(bindir.directory(), kind, "llvm-config", result, cancellation);
                    return;
                }
                result.add(Candidate.rejected(
                        program, "llvm-config", "llvm-config --bindir failed: " + bindir.reason()));
            }
        }
    }

    /**
     * Runs one explicit llvm-config and scans the returned directory on success.
     *
     * @param program executable llvm-config path
     * @param kind requested kind
     * @param source source label for candidates and failures
     * @param result destination list
     * @param cancellation cancellation token
     */
    private void addBindir(@NotNull final Path program,
            @NotNull final ToolKind kind,
            @NotNull final String source,
            @NotNull final List<Candidate> result,
            @NotNull final Cancellation cancellation) {
        final BindirResult bindir = this.bindirResolver.resolve(program, cancellation);
        if (bindir.directory() == null) {
            result.add(Candidate.rejected(program, source, "llvm-config --bindir failed: " + bindir.reason()));
            return;
        }
        scanDirectory(bindir.directory(), kind, source, result, cancellation);
    }

    /**
     * Adds version-suffixed names in descending major order, followed by the unversioned name.
     *
     * @param directory existing directory
     * @param kind requested kind
     * @param source discovery source
     * @param result destination candidates
     * @param cancellation cancellation token
     */
    private void scanDirectory(@NotNull final Path directory,
            @NotNull final ToolKind kind,
            @NotNull final String source,
            @NotNull final List<Candidate> result,
            @NotNull final Cancellation cancellation) {
        for (final Path path : programPaths(directory, kind.programName(), kind.versionedNames(), cancellation)) {
            final Candidate candidate = scanned(path, source);
            if (candidate != null) {
                result.add(candidate);
            }
        }
    }

    /**
     * Returns candidate program paths in one directory without classifying file attributes.
     *
     * @param directory candidate directory
     * @param programName unversioned base name
     * @param versioned whether numeric suffixes precede the unversioned name
     * @param cancellation cancellation token
     * @return ordered existing names
     */
    @NotNull
    private List<Path> programPaths(@NotNull final Path directory,
            @NotNull final String programName,
            final boolean versioned,
            @NotNull final Cancellation cancellation) {
        if (!Files.isDirectory(directory)) {
            return List.of();
        }
        final List<NumberedProgram> numbered = new ArrayList<>();
        final List<Path> entries = versioned || this.os.isWindows()
                ? list(directory, cancellation)
                : List.of();
        if (versioned) {
            for (int index = 0; index < entries.size(); index++) {
                if ((index & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final NumberedProgram parsed = this.numbered(entries.get(index), programName);
                if (parsed != null) {
                    numbered.add(parsed);
                }
            }
            numbered.sort(Comparator.comparingInt(NumberedProgram::major).reversed()
                    .thenComparing(numberedProgram -> numberedProgram.path().getFileName().toString()));
        }
        final List<Path> result = new ArrayList<>(numbered.size() + 1);
        for (final NumberedProgram program : numbered) {
            result.add(program.path());
        }
        final Path unversioned = this.unversioned(directory, entries, programName, cancellation);
        if (unversioned != null) {
            result.add(unversioned);
        }
        return result;
    }

    /**
     * Lists one directory with the explicit flat-entry bound.
     *
     * @param directory existing directory
     * @param cancellation cancellation token
     * @return entries in file-system listing order
     */
    @NotNull
    private static List<Path> list(@NotNull final Path directory,
            @NotNull final Cancellation cancellation) {
        final List<Path> entries = new ArrayList<>();
        try (Stream<Path> stream = Files.list(directory)) {
            final Iterator<Path> iterator = stream.iterator();
            while (iterator.hasNext() && entries.size() < MAX_DIRECTORY_ENTRIES) {
                if ((entries.size() & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                entries.add(iterator.next());
            }
        } catch (final IOException | SecurityException | DirectoryIteratorException | UncheckedIOException ignored) {
            return List.of();
        }
        return entries;
    }

    /**
     * Parses one version-suffixed file name under platform extension rules.
     *
     * @param entry listed directory entry
     * @param programName required base name
     * @return parsed path and major or {@code null}
     */
    @Nullable
    private NumberedProgram numbered(@NotNull final Path entry, @NotNull final String programName) {
        String name = entry.getFileName().toString();
        if (this.os.isWindows()) {
            final String extension = matchingExtension(name);
            if (extension != null) {
                name = name.substring(0, name.length() - extension.length());
            } else if (hasAnyExtension(name)) {
                return null;
            }
        }
        final String prefix = programName + '-';
        final boolean starts = this.os.isWindows()
                ? name.regionMatches(true, 0, prefix, 0, prefix.length())
                : name.startsWith(prefix);
        if (!starts) {
            return null;
        }
        final String suffix = name.substring(prefix.length());
        if (suffix.length() > 3 || suffix.isEmpty() || suffix.charAt(0) == '0') {
            return null;
        }
        for (int index = 0; index < suffix.length(); index++) {
            if (suffix.charAt(index) < '0' || suffix.charAt(index) > '9') {
                return null;
            }
        }
        return new NumberedProgram(Integer.parseInt(suffix), entry);
    }

    /**
     * Finds the unversioned program under POSIX or PATHEXT naming.
     *
     * @param directory scanned directory
     * @param entries bounded listing used for case-insensitive Windows matching
     * @param programName base name
     * @param cancellation cancellation token checked during the Windows scan
     * @return existing path or {@code null}
     */
    @Nullable
    private Path unversioned(@NotNull final Path directory,
            @NotNull final List<Path> entries,
            @NotNull final String programName,
            @NotNull final Cancellation cancellation) {
        if (!this.os.isWindows()) {
            final Path path = directory.resolve(programName);
            return Files.exists(path) ? path : null;
        }
        final List<String> names;
        if (matchingExtension(programName) != null) {
            names = List.of(programName);
        } else {
            names = this.pathExtensions.stream().map(extension -> programName + extension).toList();
        }
        for (final String name : names) {
            cancellation.checkCancelled();
            for (int index = 0; index < entries.size(); index++) {
                if ((index & 0xff) == 0) {
                    cancellation.checkCancelled();
                }
                final Path entry = entries.get(index);
                if (entry.getFileName().toString().equalsIgnoreCase(name) && Files.isRegularFile(entry)) {
                    return entry;
                }
            }
        }
        return null;
    }

    /**
     * Classifies a path obtained from directory scanning, omitting non-files and dangling links.
     *
     * @param path listed path
     * @param source discovery source
     * @return a probeable or non-executable candidate, or {@code null} for a non-file
     */
    @Nullable
    private Candidate scanned(@NotNull final Path path, @NotNull final String source) {
        if (!Files.isRegularFile(path)) {
            return null;
        }
        final Path absolute = path.toAbsolutePath().normalize();
        return isExecutable(path)
                ? Candidate.probe(absolute, source, List.of())
                : Candidate.rejected(absolute, source, "not an executable file");
    }

    /**
     * Classifies an explicit configured or environment path, retaining missing-path rejections.
     *
     * @param path explicit path
     * @param source source label
     * @param prefix prefix arguments
     * @return one candidate
     */
    @NotNull
    private Candidate direct(@NotNull final Path path,
            @NotNull final String source,
            @NotNull final List<String> prefix) {
        final Path absolute = path.toAbsolutePath().normalize();
        if (!Files.exists(absolute)) {
            return Candidate.rejected(absolute, source, prefix, unresolvedLinkReason(absolute));
        }
        if (!Files.isRegularFile(absolute) || !isExecutable(absolute)) {
            return Candidate.rejected(absolute, source, prefix, "not an executable file");
        }
        return Candidate.probe(absolute, source, prefix);
    }

    /**
     * Distinguishes a dangling symbolic link from a loop without following more than forty links.
     *
     * @param path explicit path whose normal existence check failed
     * @return {@code not found} for a missing target, otherwise the unreadable-attributes reason
     */
    @NotNull
    private static String unresolvedLinkReason(@NotNull final Path path) {
        if (!Files.isSymbolicLink(path)) {
            return "not found";
        }
        final Set<Path> visited = new HashSet<>();
        Path current = path;
        try {
            for (int count = 0; count < MAX_SYMBOLIC_LINKS; count++) {
                final Path normalized = current.toAbsolutePath().normalize();
                if (!visited.add(normalized)) {
                    return "file attributes cannot be read";
                }
                if (!Files.isSymbolicLink(current)) {
                    return "not found";
                }
                final Path target = Files.readSymbolicLink(current);
                current = target.isAbsolute()
                        ? target.normalize()
                        : normalized.getParent().resolve(target).normalize();
                if (!Files.exists(current, LinkOption.NOFOLLOW_LINKS)) {
                    return "not found";
                }
            }
            return "file attributes cannot be read";
        } catch (final IOException | SecurityException exception) {
            return "file attributes cannot be read";
        }
    }

    /**
     * Resolves one explicit path spelling or bare program against the discovery path.
     *
     * @param program raw program spelling
     * @param cancellation cancellation token checked during path scans
     * @return resolved path or stable rejection reason
     */
    @NotNull
    private ResolvedProgram resolveProgram(@NotNull final String program,
            @NotNull final Cancellation cancellation) {
        try {
            if (containsSeparator(program)) {
                final Path path = Path.of(program).toAbsolutePath().normalize();
                final Candidate candidate = direct(path, "resolution", List.of());
                return new ResolvedProgram(path, candidate.reason());
            }
            ResolvedProgram firstRejection = null;
            for (final Path directory : this.pathDirectories) {
                cancellation.checkCancelled();
                final List<Path> entries = this.os.isWindows()
                        ? list(directory, cancellation)
                        : List.of();
                final Path path = this.unversioned(directory, entries, program, cancellation);
                if (path != null) {
                    final Candidate candidate = direct(path, "resolution", List.of());
                    final ResolvedProgram resolved = new ResolvedProgram(
                            path.toAbsolutePath().normalize(), candidate.reason());
                    if (candidate.reason() == null) {
                        return resolved;
                    }
                    if (firstRejection == null) {
                        firstRejection = resolved;
                    }
                }
            }
            return firstRejection == null
                    ? new ResolvedProgram(Path.of(program), "not found")
                    : firstRejection;
        } catch (final InvalidPathException exception) {
            return new ResolvedProgram(Path.of(""), "invalid path");
        }
    }

    /**
     * Reports whether a command-prefix list contains an argument that {@code Command} cannot represent.
     *
     * @param arguments parsed command-prefix arguments
     * @return {@code true} when an argument contains the NUL character
     */
    @Contract(pure = true)
    private static boolean containsNul(@NotNull final List<String> arguments) {
        for (final String argument : arguments) {
            if (argument.indexOf('\0') >= 0) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether a spelling is a direct path on the selected platform.
     *
     * @param program raw spelling
     * @return {@code true} for slash, and on Windows also backslash
     */
    private boolean containsSeparator(@NotNull final String program) {
        return program.indexOf('/') >= 0 || this.os.isWindows() && program.indexOf('\\') >= 0;
    }

    /**
     * Applies executable-bit rules while allowing Windows's extension-based executable model in simulated tests.
     *
     * @param path regular file
     * @return whether the candidate can be invoked
     */
    private boolean isExecutable(@NotNull final Path path) {
        return this.os.isWindows() || Files.isExecutable(path);
    }

    /**
     * Finds a configured extension at the end of one name.
     *
     * @param name file name
     * @return configured extension with original configured spelling, or {@code null}
     */
    @Nullable
    private String matchingExtension(@NotNull final String name) {
        for (final String extension : this.pathExtensions) {
            if (name.toLowerCase(Locale.ROOT).endsWith(extension.toLowerCase(Locale.ROOT))) {
                return name.substring(name.length() - extension.length());
            }
        }
        return null;
    }

    /**
     * Reports whether a name has an extension not admitted by PATHEXT.
     *
     * @param name candidate file name
     * @return {@code true} when a dot follows the final path-free base
     */
    private static boolean hasAnyExtension(@NotNull final String name) {
        return name.lastIndexOf('.') >= 0;
    }

    /**
     * Looks up one environment variable under platform name semantics.
     *
     * @param name requested canonical name
     * @return value or {@code null}
     */
    @Nullable
    private String environment(@NotNull final String name) {
        for (final Map.Entry<String, String> entry : this.environment.entrySet()) {
            final boolean matches = this.os.isWindows()
                    ? entry.getKey().equalsIgnoreCase(name)
                    : entry.getKey().equals(name);
            if (matches) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Parses bounded absolute path entries from the discovery environment.
     *
     * @param os operating-system semantics
     * @param environment environment snapshot
     * @return ordered absolute directories
     */
    @NotNull
    private static List<Path> pathDirectories(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment) {
        final String value = environmentValue(os, environment, "PATH");
        if (value == null) {
            return List.of();
        }
        final String separator = os.isWindows() ? ";" : ":";
        final String[] parts = value.split(java.util.regex.Pattern.quote(separator), -1);
        final List<Path> result = new ArrayList<>();
        for (final String part : parts) {
            if (result.size() >= MAX_PATH_DIRECTORIES) {
                break;
            }
            if (part.isEmpty()) {
                continue;
            }
            try {
                final Path path = Path.of(part);
                if (path.isAbsolute()) {
                    result.add(path.normalize());
                }
            } catch (final InvalidPathException ignored) {
                // Invalid path entries never denote the current directory.
            }
        }
        return List.copyOf(result);
    }

    /**
     * Parses valid Windows executable extensions or returns the platform defaults.
     *
     * @param os operating-system semantics
     * @param environment environment snapshot
     * @return immutable extension list
     */
    @NotNull
    private static List<String> pathExtensions(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment) {
        if (!os.isWindows()) {
            return List.of();
        }
        final String value = environmentValue(os, environment, "PATHEXT");
        if (value == null || value.isBlank()) {
            return DEFAULT_WINDOWS_EXTENSIONS;
        }
        final List<String> result = new ArrayList<>();
        for (final String extension : value.split(";", -1)) {
            if (extension.startsWith(".") && extension.length() > 1) {
                result.add(extension);
            }
        }
        return result.isEmpty() ? DEFAULT_WINDOWS_EXTENSIONS : List.copyOf(result);
    }

    /**
     * Finds an environment value without requiring the map's comparator to encode platform semantics.
     *
     * @param os operating-system semantics
     * @param environment environment snapshot
     * @param name requested name
     * @return value or {@code null}
     */
    @Nullable
    private static String environmentValue(@NotNull final OsFamily os,
            @NotNull final Map<String, String> environment,
            @NotNull final String name) {
        for (final Map.Entry<String, String> entry : environment.entrySet()) {
            if (os.isWindows() ? entry.getKey().equalsIgnoreCase(name) : entry.getKey().equals(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Carries a raw ordered candidate plus a possible pre-probe rejection.
     *
     * @param path absolute path where available
     * @param source stable discovery source
     * @param prefix immutable prefix arguments
     * @param reason pre-probe rejection or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Candidate(@NotNull Path path,
            @NotNull String source,
            @NotNull List<String> prefix,
            @Nullable String reason) {

        /**
         * Validates and snapshots one internal candidate.
         *
         * @throws NullPointerException if a required component or prefix element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Candidate {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(source, "source");
            prefix = List.copyOf(Objects.requireNonNull(prefix, "prefix"));
        }

        /**
         * Creates a candidate that still needs file identity and version probing.
         *
         * @param path executable path
         * @param source discovery source
         * @param prefix prefix arguments
         * @return probeable candidate
         */
        @NotNull
        private static Candidate probe(@NotNull final Path path,
                @NotNull final String source,
                @NotNull final List<String> prefix) {
            return new Candidate(path, source, prefix, null);
        }

        /**
         * Creates a rejected candidate without prefix arguments.
         *
         * @param path candidate path
         * @param source discovery source
         * @param reason stable reason
         * @return rejected candidate
         */
        @NotNull
        private static Candidate rejected(@NotNull final Path path,
                @NotNull final String source,
                @NotNull final String reason) {
            return rejected(path, source, List.of(), reason);
        }

        /**
         * Creates a rejected candidate retaining parsed prefix arguments.
         *
         * @param path candidate path
         * @param source discovery source
         * @param prefix prefix arguments
         * @param reason stable reason
         * @return rejected candidate
         */
        @NotNull
        private static Candidate rejected(@NotNull final Path path,
                @NotNull final String source,
                @NotNull final List<String> prefix,
                @NotNull final String reason) {
            return new Candidate(path, source, prefix, reason);
        }
    }

    /**
     * Resolves one llvm-config invocation to a directory or a stable lower-case reason.
     *
     * @param directory absolute existing bindir or {@code null}
     * @param reason empty on success, stable reason on failure
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BindirResult(@Nullable Path directory, @NotNull String reason) {
    }

    /**
     * Runs and memoizes {@code llvm-config --bindir} outside candidate enumeration.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface BindirResolver {

        /**
         * Resolves one executable's bindir.
         *
         * @param executable absolute llvm-config path
         * @param cancellation cancellation token
         * @return directory or stable failure
         */
        @NotNull
        BindirResult resolve(@NotNull final Path executable, @NotNull final Cancellation cancellation);
    }

    /**
     * Couples a numeric program suffix with its path.
     *
     * @param major numeric suffix
     * @param path listed path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NumberedProgram(int major, @NotNull Path path) {
    }

    /**
     * Carries bare-name resolution with a stable rejection reason.
     *
     * @param path resolved or representational path
     * @param reason rejection reason or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ResolvedProgram(@NotNull Path path, @Nullable String reason) {
    }
}

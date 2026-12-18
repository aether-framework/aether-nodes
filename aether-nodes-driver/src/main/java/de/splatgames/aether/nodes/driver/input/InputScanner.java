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

package de.splatgames.aether.nodes.driver.input;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.driver.internal.IoReasons;
import de.splatgames.aether.nodes.driver.internal.RelativePathRule;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.io.IOException;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Discovers compiler input units from explicit files and deterministic directory walks.
 *
 * <h2>Selection and identities</h2>
 * Directory operands become roots {@code r0}, {@code r1}, and so on in directory-operand order. Explicit files belong
 * to a synthetic {@code .} root at the position of the first file operand and bypass include and exclude globs. A
 * directory file is selected when an include matches, or includes are empty, and no exclude matches. Paths are anchored
 * at each root and use forward slashes in {@link UnitId}.
 *
 * <p>Walks never follow directory symbolic links and report {@code AN0825}; file links retain the link path. Duplicate
 * lexical absolute paths across roots report {@code AN0823}, with the first declared root winning. Lexical identity
 * does not resolve symbolic links. Missing and unsupported operands report {@code AN0820} and {@code AN0821};
 * unreadable entries report {@code AN0826}; explicit files outside the working directory report {@code AN0824}; host
 * names outside the portable unit grammar report {@code AN0828}. Finding a unit beyond the configured limit reports
 * {@code AN0829} once and ends the scan. The limit retains candidates in deterministic depth-first walk order before
 * sorting the retained units within each root.
 *
 * <h2>Ordering, cancellation, and thread safety</h2>
 * Directory entries are sorted by file-name {@link String#compareTo(String)} before processing. Result units are
 * grouped by root declaration order and sorted by unit path within each root. Walks are iterative, poll cancellation
 * once per root and at most every 256 entries, and never return partial results after cancellation. Instances are
 * immutable and thread-safe; concurrent scans share no mutable state.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scanSources :
 * final ScanResult result = InputScanner.extensions(".calc")
 *         .scan(List.of(Path.of("src")), workingDirectory);
 * if (result.hasErrors()) {
 *     return List.of(result.diagnostics().all().stream()
 *             .filter(diagnostic -> diagnostic.severity().isError())
 *             .findFirst()
 *             .orElseThrow()
 *             .message().toPlainString());
 * }
 * return result.units().stream()
 *         .map(ScannedUnit::id)
 *         .map(id -> id.toWire())
 *         .toList();
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SourceRoot
 * @see ScanResult
 */
public final class InputScanner {

    /**
     * Default maximum accepted input unit count.
     */
    public static final int DEFAULT_MAX_UNITS = 1_048_576;

    /**
     * Number of examined directory entries between cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 256;

    /**
     * Configured include pattern texts in declaration order.
     */
    @NotNull
    private final List<String> includes;

    /**
     * Configured exclude pattern texts in declaration order.
     */
    @NotNull
    private final List<String> excludes;

    /**
     * Options applied when configured pattern texts are compiled.
     */
    @NotNull
    private final GlobOptions globOptions;

    /**
     * Maximum units accepted before scanning stops.
     */
    private final int maxUnits;

    /**
     * Stores one immutable scanner configuration.
     *
     * @param includes copied include texts
     * @param excludes copied exclude texts
     * @param globOptions matching options
     * @param maxUnits positive unit limit
     */
    private InputScanner(@NotNull final List<String> includes,
            @NotNull final List<String> excludes,
            @NotNull final GlobOptions globOptions,
            final int maxUnits) {
        this.includes = List.copyOf(includes);
        this.excludes = List.copyOf(excludes);
        this.globOptions = globOptions;
        this.maxUnits = maxUnits;
    }

    /**
     * Creates a scanner selecting one or more literal file extensions at any depth.
     *
     * @param extensions dot-prefixed extensions such as {@code .calc}
     * @return immutable scanner with one include per extension
     * @throws NullPointerException if the array or an element is {@code null}
     * @throws IllegalArgumentException if no extension is given or an extension is not dot-prefixed non-empty text
     */
    @NotNull
    public static InputScanner extensions(@NotNull final String @NotNull ... extensions) {
        Objects.requireNonNull(extensions, "extensions");
        if (extensions.length == 0) {
            throw new IllegalArgumentException("at least one extension is required");
        }
        final List<String> patterns = new ArrayList<>(extensions.length);
        for (int index = 0; index < extensions.length; index++) {
            final String extension = Objects.requireNonNull(extensions[index], "extensions[" + index + "]");
            requireExtension(extension);
            patterns.add("**/*" + escapeExtension(extension));
        }
        return new InputScanner(patterns, List.of(), GlobOptions.defaults(), DEFAULT_MAX_UNITS);
    }

    /**
     * Creates a scanner from deferred include and exclude pattern texts.
     *
     * <p>Patterns are compiled by each scan so malformed configuration is returned as ordered diagnostics without any
     * file-system access. Empty includes select every regular file.
     *
     * @param includes include pattern texts
     * @param excludes exclude pattern texts
     * @return immutable scanner using standard glob options
     * @throws NullPointerException if a list or element is {@code null}
     */
    @NotNull
    public static InputScanner globs(@NotNull final List<String> includes,
            @NotNull final List<String> excludes) {
        return new InputScanner(
                List.copyOf(Objects.requireNonNull(includes, "includes")),
                List.copyOf(Objects.requireNonNull(excludes, "excludes")),
                GlobOptions.defaults(),
                DEFAULT_MAX_UNITS);
    }

    /**
     * Returns a copy with additional include alternatives.
     *
     * @param patterns include texts appended in order
     * @return independent scanner copy
     * @throws NullPointerException if {@code patterns} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public InputScanner withIncludes(@NotNull final List<String> patterns) {
        final List<String> combined = new ArrayList<>(this.includes);
        combined.addAll(List.copyOf(Objects.requireNonNull(patterns, "patterns")));
        return new InputScanner(combined, this.excludes, this.globOptions, this.maxUnits);
    }

    /**
     * Returns a copy with additional exclusions.
     *
     * @param patterns exclude texts appended in order
     * @return independent scanner copy
     * @throws NullPointerException if {@code patterns} or an element is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public InputScanner withExcludes(@NotNull final List<String> patterns) {
        final List<String> combined = new ArrayList<>(this.excludes);
        combined.addAll(List.copyOf(Objects.requireNonNull(patterns, "patterns")));
        return new InputScanner(this.includes, combined, this.globOptions, this.maxUnits);
    }

    /**
     * Returns a copy using explicit glob matching options.
     *
     * @param options matching options
     * @return independent scanner copy
     * @throws NullPointerException if {@code options} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public InputScanner withGlobOptions(@NotNull final GlobOptions options) {
        return new InputScanner(
                this.includes,
                this.excludes,
                Objects.requireNonNull(options, "options"),
                this.maxUnits);
    }

    /**
     * Returns a copy with a positive unit safety limit.
     *
     * @param max maximum accepted units
     * @return independent scanner copy
     * @throws IllegalArgumentException if {@code max} is less than one
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public InputScanner withMaxUnits(@Range(from = 1, to = Integer.MAX_VALUE) final int max) {
        if (max < 1) {
            throw new IllegalArgumentException("max must be at least 1, found " + max);
        }
        return new InputScanner(this.includes, this.excludes, this.globOptions, max);
    }

    /**
     * Returns configured include pattern texts.
     *
     * @return immutable texts in declaration order
     */
    @NotNull
    public @Unmodifiable List<String> includes() {
        return this.includes;
    }

    /**
     * Returns configured exclude pattern texts.
     *
     * @return immutable texts in declaration order
     */
    @NotNull
    public @Unmodifiable List<String> excludes() {
        return this.excludes;
    }

    /**
     * Returns options used to compile configured patterns.
     *
     * @return immutable glob options
     */
    @NotNull
    public GlobOptions globOptions() {
        return this.globOptions;
    }

    /**
     * Returns the maximum accepted unit count.
     *
     * @return positive unit limit
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int maxUnits() {
        return this.maxUnits;
    }

    /**
     * Scans command-line operands without cancellation.
     *
     * @param operands explicit files and directories in declaration order
     * @param workingDirectory base for relative operands and the synthetic file root
     * @return deterministic roots, units, and diagnostics
     * @throws NullPointerException if an argument or list element is {@code null}
     */
    @Blocking
    @NotNull
    public ScanResult scan(@NotNull final List<Path> operands,
            @NotNull final Path workingDirectory) {
        return this.scan(operands, workingDirectory, Cancellation.NONE);
    }

    /**
     * Scans command-line operands with bounded cooperative cancellation.
     *
     * <p>Invalid configured patterns produce diagnostics and return no roots or units before any file-system access.
     * Relative operands resolve against the absolute normalized working directory. Explicit regular files bypass globs.
     *
     * @param operands explicit files and directories in declaration order
     * @param workingDirectory base for relative operands and the synthetic file root
     * @param cancellation cancellation token checked before work and throughout walks
     * @return deterministic roots, units, and diagnostics
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Blocking
    @NotNull
    public ScanResult scan(@NotNull final List<Path> operands,
            @NotNull final Path workingDirectory,
            @NotNull final Cancellation cancellation) {
        final List<Path> copiedOperands = List.copyOf(Objects.requireNonNull(operands, "operands"));
        Objects.requireNonNull(workingDirectory, "workingDirectory");
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final CompiledPatterns patterns = this.compilePatterns();
        if (!patterns.diagnostics().isEmpty()) {
            return new ScanResult(List.of(), List.of(), DiagnosticList.of(patterns.diagnostics()));
        }

        final Path base = workingDirectory.toAbsolutePath().normalize();
        final List<RootWork> work = new ArrayList<>();
        RootWork fileRoot = null;
        int directoryIndex = 0;
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (final Path operand : copiedOperands) {
            cancellation.checkCancelled();
            final Path resolved = base.resolve(operand).normalize();
            final BasicFileAttributes attributes;
            try {
                attributes = Files.readAttributes(resolved, BasicFileAttributes.class);
            } catch (final NoSuchFileException _) {
                diagnostics.add(InputDiagnostics.notFound(operand.toString()));
                continue;
            } catch (final IOException | SecurityException failure) {
                diagnostics.add(InputDiagnostics.unreadable(operand.toString(), IoReasons.of(failure)));
                continue;
            }
            if (attributes.isDirectory()) {
                final SourceRoot root = new SourceRoot(
                        "r" + directoryIndex,
                        resolved,
                        patterns.includes(),
                        patterns.excludes());
                work.add(new RootWork(root, operand, true, new ArrayList<>()));
                directoryIndex++;
            } else if (attributes.isRegularFile()) {
                if (fileRoot == null) {
                    final SourceRoot root = new SourceRoot(".", base, List.of(), List.of());
                    fileRoot = new RootWork(root, Path.of("."), false, new ArrayList<>());
                    work.add(fileRoot);
                }
                final Candidate candidate = explicitCandidate(base, operand, resolved, diagnostics);
                if (candidate != null) {
                    fileRoot.explicit().add(candidate);
                }
            } else {
                diagnostics.add(InputDiagnostics.notFileOrDirectory(operand.toString()));
            }
        }
        return scanPrepared(work, diagnostics, this.maxUnits, cancellation);
    }

    /**
     * Scans caller-declared logical roots with bounded cooperative cancellation.
     *
     * <p>Relative root directories become absolute against the process working directory and are normalized. Duplicate
     * root ids are API misuse and rejected before file-system access. Missing and non-directory roots, including a
     * regular file declared as a root, remain in the returned root list and produce {@code AN0820} or {@code AN0821}.
     *
     * @param roots source roots in declaration order
     * @param cancellation cancellation token checked before work and throughout walks
     * @return deterministic roots, units, and diagnostics
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if two roots have the same id
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Blocking
    @NotNull
    public ScanResult scanRoots(@NotNull final List<SourceRoot> roots,
            @NotNull final Cancellation cancellation) {
        final List<SourceRoot> copiedRoots = List.copyOf(Objects.requireNonNull(roots, "roots"));
        Objects.requireNonNull(cancellation, "cancellation");
        cancellation.checkCancelled();
        final Set<String> ids = new HashSet<>();
        for (final SourceRoot root : copiedRoots) {
            if (!ids.add(root.id())) {
                throw new IllegalArgumentException("duplicate source root id \"" + root.id() + "\"");
            }
        }
        final List<Diagnostic> diagnostics = new ArrayList<>();
        final List<RootWork> work = new ArrayList<>(copiedRoots.size());
        for (final SourceRoot declaration : copiedRoots) {
            cancellation.checkCancelled();
            final Path directory = declaration.directory().toAbsolutePath().normalize();
            final SourceRoot root = new SourceRoot(
                    declaration.id(), directory, declaration.includes(), declaration.excludes());
            boolean walk = false;
            try {
                final BasicFileAttributes attributes = Files.readAttributes(directory, BasicFileAttributes.class);
                if (attributes.isDirectory()) {
                    walk = true;
                } else {
                    diagnostics.add(InputDiagnostics.notFileOrDirectory(declaration.directory().toString()));
                }
            } catch (final NoSuchFileException _) {
                diagnostics.add(InputDiagnostics.notFound(declaration.directory().toString()));
            } catch (final IOException | SecurityException failure) {
                diagnostics.add(InputDiagnostics.unreadable(
                        declaration.directory().toString(), IoReasons.of(failure)));
            }
            work.add(new RootWork(root, declaration.directory(), walk, new ArrayList<>()));
        }
        return scanPrepared(work, diagnostics, this.maxUnits, cancellation);
    }

    /**
     * Returns a bounded summary of this immutable configuration.
     *
     * @return include count, exclude count, and unit limit
     */
    @NotNull
    @Override
    public String toString() {
        return "InputScanner[includes=" + this.includes.size() + ", excludes=" + this.excludes.size()
                + ", maxUnits=" + this.maxUnits + ']';
    }

    /**
     * Compiles configured patterns in include-then-exclude order.
     *
     * @return compiled lists and all invalid-pattern diagnostics
     */
    @NotNull
    private CompiledPatterns compilePatterns() {
        final List<Glob> compiledIncludes = new ArrayList<>();
        final List<Glob> compiledExcludes = new ArrayList<>();
        final List<Diagnostic> diagnostics = new ArrayList<>();
        compileAll(this.includes, compiledIncludes, diagnostics, this.globOptions);
        compileAll(this.excludes, compiledExcludes, diagnostics, this.globOptions);
        return new CompiledPatterns(compiledIncludes, compiledExcludes, diagnostics);
    }

    /**
     * Compiles one ordered pattern-text list and collects every problem.
     *
     * @param texts configured pattern texts
     * @param destination successful compilations
     * @param diagnostics invalid-pattern diagnostics
     * @param options matching options
     */
    private static void compileAll(@NotNull final List<String> texts,
            @NotNull final List<Glob> destination,
            @NotNull final List<Diagnostic> diagnostics,
            @NotNull final GlobOptions options) {
        for (final String text : texts) {
            final GlobResult result = Glob.compile(text, options);
            if (result.glob() != null) {
                destination.add(result.glob());
            } else {
                diagnostics.add(Objects.requireNonNull(result.problem(), "problem"));
            }
        }
    }

    /**
     * Converts an explicit regular file to a validated synthetic-root candidate.
     *
     * @param base absolute synthetic root
     * @param operand operand text as written
     * @param resolved absolute normalized file path
     * @param diagnostics destination for outside-root and name failures
     * @return candidate, or {@code null} after a diagnostic
     */
    @org.jetbrains.annotations.Nullable
    private static Candidate explicitCandidate(@NotNull final Path base,
            @NotNull final Path operand,
            @NotNull final Path resolved,
            @NotNull final List<Diagnostic> diagnostics) {
        final Path relative;
        try {
            relative = base.relativize(resolved);
        } catch (final IllegalArgumentException _) {
            diagnostics.add(InputDiagnostics.outsideRoot(operand.toString(), "."));
            return null;
        }
        if (relative.toString().isEmpty() || relative.isAbsolute()
                || (relative.getNameCount() > 0 && relative.getName(0).toString().equals(".."))) {
            diagnostics.add(InputDiagnostics.outsideRoot(operand.toString(), "."));
            return null;
        }
        final String path = portable(relative);
        if (!base.resolve(path).equals(resolved)) {
            diagnostics.add(InputDiagnostics.invalidUnitName(
                    operand.toString(), "the name is not representable in the file-name encoding"));
            return null;
        }
        final String violation = RelativePathRule.violation(path);
        if (violation != null) {
            diagnostics.add(InputDiagnostics.invalidUnitName(operand.toString(), violation));
            return null;
        }
        return new Candidate(resolved, path, operand.toString());
    }

    /**
     * Processes prepared roots in declaration order and assembles sorted units.
     *
     * @param work root work items
     * @param diagnostics diagnostics collected while declaring roots
     * @param maxUnits positive unit limit
     * @param cancellation cancellation token
     * @return completed deterministic scan result
     */
    @NotNull
    private static ScanResult scanPrepared(@NotNull final List<RootWork> work,
            @NotNull final List<Diagnostic> diagnostics,
            final int maxUnits,
            @NotNull final Cancellation cancellation) {
        final ScanAccumulator accumulator = new ScanAccumulator(diagnostics, maxUnits);
        for (final RootWork item : work) {
            cancellation.checkCancelled();
            if (accumulator.stopped()) {
                break;
            }
            for (final Candidate candidate : item.explicit()) {
                accumulator.add(item.root(), candidate);
                if (accumulator.stopped()) {
                    break;
                }
            }
            if (item.walk() && !accumulator.stopped()) {
                walk(item, accumulator, cancellation);
            }
        }
        final List<SourceRoot> roots = work.stream().map(RootWork::root).toList();
        final List<ScannedUnit> units = new ArrayList<>();
        for (final RootWork item : work) {
            final List<ScannedUnit> rootUnits = new ArrayList<>(accumulator.units(item.root().id()));
            rootUnits.sort(Comparator.comparing(unit -> unit.id().path()));
            units.addAll(rootUnits);
        }
        return new ScanResult(roots, units, DiagnosticList.of(accumulator.diagnostics()));
    }

    /**
     * Walks one valid directory root iteratively.
     *
     * @param work root and display path
     * @param accumulator shared deterministic scan state
     * @param cancellation cancellation token
     */
    private static void walk(@NotNull final RootWork work,
            @NotNull final ScanAccumulator accumulator,
            @NotNull final Cancellation cancellation) {
        final ArrayDeque<WalkTask> stack = new ArrayDeque<>();
        stack.push(new WalkTask(work.root().directory(), "", true));
        long examined = 0;
        while (!stack.isEmpty() && !accumulator.stopped()) {
            cancellation.checkCancelled();
            final WalkTask task = stack.pop();
            if (task.directoryKnown()) {
                final List<Path> entries = list(
                        task.path(), display(work.displayBase(), task.relative()), accumulator, cancellation);
                entries.sort(Comparator.comparing(entry -> entry.getFileName().toString()));
                for (int index = entries.size() - 1; index >= 0; index--) {
                    final Path entry = entries.get(index);
                    final String name = entry.getFileName().toString();
                    final String relative = task.relative().isEmpty()
                            ? name : task.relative() + '/' + name;
                    stack.push(new WalkTask(entry, relative, false));
                }
                continue;
            }
            inspectEntry(work, task, stack, accumulator);
            examined++;
            if (examined % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
        }
    }

    /**
     * Reads one directory fully so provider iteration order cannot affect results.
     *
     * @param directory directory to list
     * @param displayed machine-independent display path
     * @param accumulator diagnostic destination
     * @param cancellation cancellation token polled while consuming a large directory
     * @return listed entries, or an empty list after failure
     */
    @NotNull
    private static List<Path> list(@NotNull final Path directory,
            @NotNull final String displayed,
            @NotNull final ScanAccumulator accumulator,
            @NotNull final Cancellation cancellation) {
        final List<Path> entries = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory)) {
            for (final Path entry : stream) {
                entries.add(entry);
                if (entries.size() % CANCELLATION_INTERVAL == 0) {
                    cancellation.checkCancelled();
                }
            }
        } catch (final DirectoryIteratorException failure) {
            accumulator.diagnostics().add(InputDiagnostics.unreadable(displayed, IoReasons.of(failure.getCause())));
            return new ArrayList<>();
        } catch (final IOException | SecurityException failure) {
            accumulator.diagnostics().add(InputDiagnostics.unreadable(displayed, IoReasons.of(failure)));
            return new ArrayList<>();
        }
        return entries;
    }

    /**
     * Classifies one directory entry without following links for the first metadata read.
     *
     * @param work owning root
     * @param task listed entry and relative text
     * @param stack remaining depth-first tasks
     * @param accumulator shared scan state
     */
    private static void inspectEntry(@NotNull final RootWork work,
            @NotNull final WalkTask task,
            @NotNull final ArrayDeque<WalkTask> stack,
            @NotNull final ScanAccumulator accumulator) {
        final BasicFileAttributes attributes;
        final String displayed = display(work.displayBase(), task.relative());
        try {
            attributes = Files.readAttributes(
                    task.path(), BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (final IOException | SecurityException failure) {
            accumulator.diagnostics().add(InputDiagnostics.unreadable(displayed, IoReasons.of(failure)));
            return;
        }
        if (attributes.isDirectory()) {
            stack.push(new WalkTask(task.path(), task.relative(), true));
        } else if (attributes.isSymbolicLink()) {
            inspectLink(work, task.path(), task.relative(), displayed, accumulator);
        } else if (attributes.isRegularFile()) {
            inspectFile(work, task.path(), task.relative(), displayed, accumulator);
        }
    }

    /**
     * Classifies a symbolic-link target while retaining the link path as identity.
     *
     * <p>Unreadable link targets are reported only when the link would be selected as a regular file. This preserves
     * filters as a boundary around file-system diagnostics for files they omit.
     *
     * @param work owning root
     * @param entry link path
     * @param relative root-relative link text
     * @param displayed displayed link path
     * @param accumulator shared scan state
     */
    private static void inspectLink(@NotNull final RootWork work,
            @NotNull final Path entry,
            @NotNull final String relative,
            @NotNull final String displayed,
            @NotNull final ScanAccumulator accumulator) {
        final BasicFileAttributes target;
        try {
            target = Files.readAttributes(entry, BasicFileAttributes.class);
        } catch (final NoSuchFileException _) {
            if (selected(work.root(), relative)) {
                accumulator.diagnostics().add(InputDiagnostics.unreadable(displayed, "broken symbolic link"));
            }
            return;
        } catch (final IOException | SecurityException failure) {
            if (selected(work.root(), relative)) {
                accumulator.diagnostics().add(InputDiagnostics.unreadable(displayed, IoReasons.of(failure)));
            }
            return;
        }
        if (target.isDirectory()) {
            accumulator.diagnostics().add(InputDiagnostics.skippedDirectoryLink(displayed));
        } else if (target.isRegularFile()) {
            inspectFile(work, entry, relative, displayed, accumulator);
        }
    }

    /**
     * Applies globs and portable-name checks before registering one regular file.
     *
     * @param work owning root
     * @param file actual listed path
     * @param relative root-relative text
     * @param displayed displayed file path
     * @param accumulator shared scan state
     */
    private static void inspectFile(@NotNull final RootWork work,
            @NotNull final Path file,
            @NotNull final String relative,
            @NotNull final String displayed,
            @NotNull final ScanAccumulator accumulator) {
        if (!selected(work.root(), relative)) {
            return;
        }
        if (!work.root().directory().resolve(relative).equals(file)) {
            accumulator.diagnostics().add(InputDiagnostics.invalidUnitName(
                    displayed, "the name is not representable in the file-name encoding"));
            return;
        }
        final String violation = RelativePathRule.violation(relative);
        if (violation != null) {
            accumulator.diagnostics().add(InputDiagnostics.invalidUnitName(displayed, violation));
            return;
        }
        accumulator.add(work.root(), new Candidate(file, relative, displayed));
    }

    /**
     * Applies include union followed by exclude union to raw listed path text.
     *
     * @param root owning source root
     * @param relative root-relative path text
     * @return whether the file is selected
     */
    private static boolean selected(@NotNull final SourceRoot root, @NotNull final String relative) {
        boolean included = root.includes().isEmpty();
        for (final Glob glob : root.includes()) {
            included |= glob.matchesUnchecked(relative);
        }
        if (!included) {
            return false;
        }
        for (final Glob glob : root.excludes()) {
            if (glob.matchesUnchecked(relative)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Joins a relative host path's names with portable forward slashes.
     *
     * @param path relative host path
     * @return joined name text
     */
    @NotNull
    private static String portable(@NotNull final Path path) {
        final StringBuilder result = new StringBuilder();
        for (final Path name : path) {
            if (!result.isEmpty()) {
                result.append('/');
            }
            result.append(name);
        }
        return result.toString();
    }

    /**
     * Forms a displayed path without absolutising its declared base.
     *
     * @param base operand or declared root text
     * @param relative root-relative path text, possibly empty
     * @return platform-rendered display path
     */
    @NotNull
    private static String display(@NotNull final Path base, @NotNull final String relative) {
        return relative.isEmpty() ? base.toString() : base.resolve(relative).toString();
    }

    /**
     * Rejects an extension outside the literal extension grammar.
     *
     * @param extension extension text
     * @throws IllegalArgumentException if the extension is invalid
     */
    private static void requireExtension(@NotNull final String extension) {
        boolean valid = extension.length() >= 2 && extension.charAt(0) == '.';
        for (int index = 1; valid && index < extension.length(); index++) {
            final char character = extension.charAt(index);
            valid = character != '/' && character != '\\' && character != '\0';
        }
        if (!valid) {
            throw new IllegalArgumentException(
                    "extension \"" + extension
                            + "\" is invalid: expected '.' followed by text without '/', '\\\\' or NUL");
        }
    }

    /**
     * Escapes glob metacharacters in one already validated extension.
     *
     * @param extension literal extension
     * @return escaped pattern suffix
     */
    @NotNull
    private static String escapeExtension(@NotNull final String extension) {
        final StringBuilder escaped = new StringBuilder(extension.length());
        for (int offset = 0; offset < extension.length();) {
            final int codePoint = extension.codePointAt(offset);
            if (codePoint == '\\' || codePoint == '*' || codePoint == '?' || codePoint == '[' || codePoint == ']'
                    || codePoint == '{' || codePoint == '}' || codePoint == ',') {
                escaped.append('\\');
            }
            escaped.appendCodePoint(codePoint);
            offset += Character.charCount(codePoint);
        }
        return escaped.toString();
    }

    /**
     * Stores successful pattern lists and ordered compilation diagnostics.
     *
     * @param includes compiled includes
     * @param excludes compiled excludes
     * @param diagnostics pattern diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record CompiledPatterns(@NotNull List<Glob> includes,
            @NotNull List<Glob> excludes,
            @NotNull List<Diagnostic> diagnostics) {
    }

    /**
     * Describes one declared root and the work it permits.
     *
     * @param root absolute normalized root returned in the result
     * @param displayBase operand or declared directory retained for diagnostics
     * @param walk whether directory metadata admitted a walk
     * @param explicit synthetic-root candidates
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RootWork(@NotNull SourceRoot root,
            @NotNull Path displayBase,
            boolean walk,
            @NotNull List<Candidate> explicit) {
    }

    /**
     * Holds one validated file before duplicate and limit checks.
     *
     * @param file actual listed or resolved path
     * @param relative portable unit path
     * @param displayed path used in diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Candidate(@NotNull Path file,
            @NotNull String relative,
            @NotNull String displayed) {
    }

    /**
     * Holds one pending depth-first entry and whether it is ready to list as a directory.
     *
     * @param path actual entry path
     * @param relative root-relative text, empty for the root
     * @param directoryKnown whether metadata already established a directory
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WalkTask(@NotNull Path path,
            @NotNull String relative,
            boolean directoryKnown) {
    }

    /**
     * Accumulates duplicate claims, per-root units, diagnostics, and the global limit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ScanAccumulator {

        /**
         * Ordered diagnostics including declaration failures.
         */
        @NotNull
        private final List<Diagnostic> diagnostics;

        /**
         * First root id to claim each lexical absolute path.
         */
        @NotNull
        private final Map<String, String> owners = new HashMap<>();

        /**
         * Accepted units grouped by unique root id.
         */
        @NotNull
        private final Map<String, List<ScannedUnit>> units = new HashMap<>();

        /**
         * Positive global accepted-unit limit.
         */
        private final int maxUnits;

        /**
         * Number of accepted units.
         */
        private int count;

        /**
         * Whether one beyond-limit candidate ended the scan.
         */
        private boolean stopped;

        /**
         * Creates mutable state local to one scan.
         *
         * @param diagnostics existing ordered diagnostics
         * @param maxUnits positive unit limit
         */
        private ScanAccumulator(@NotNull final List<Diagnostic> diagnostics, final int maxUnits) {
            this.diagnostics = diagnostics;
            this.maxUnits = maxUnits;
        }

        /**
         * Applies duplicate and limit checks before accepting a candidate.
         *
         * @param root owning root
         * @param candidate validated candidate
         */
        private void add(@NotNull final SourceRoot root, @NotNull final Candidate candidate) {
            final String identity = candidate.file().toAbsolutePath().normalize().toString();
            final String first = this.owners.get(identity);
            if (first != null) {
                if (!first.equals(root.id())) {
                    this.diagnostics.add(InputDiagnostics.duplicate(
                            candidate.displayed(), first, root.id()));
                }
                return;
            }
            if (this.count >= this.maxUnits) {
                this.diagnostics.add(InputDiagnostics.tooManyUnits(this.maxUnits));
                this.stopped = true;
                return;
            }
            this.owners.put(identity, root.id());
            this.units.computeIfAbsent(root.id(), _ -> new ArrayList<>()).add(
                    new ScannedUnit(new UnitId(root.id(), candidate.relative()), candidate.file().toAbsolutePath()));
            this.count++;
        }

        /**
         * Returns mutable ordered diagnostics for internal append operations.
         *
         * @return scan-local diagnostic list
         */
        @NotNull
        private List<Diagnostic> diagnostics() {
            return this.diagnostics;
        }

        /**
         * Returns accepted units for one root without exposing shared fallback storage.
         *
         * @param rootId unique root id
         * @return root units or an immutable empty list
         */
        @NotNull
        private List<ScannedUnit> units(@NotNull final String rootId) {
            return this.units.getOrDefault(rootId, List.of());
        }

        /**
         * Reports whether the first beyond-limit candidate ended scanning.
         *
         * @return terminal scan flag
         */
        private boolean stopped() {
            return this.stopped;
        }
    }
}

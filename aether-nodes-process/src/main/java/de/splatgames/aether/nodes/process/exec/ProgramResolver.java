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

package de.splatgames.aether.nodes.process.exec;

import de.splatgames.aether.nodes.process.internal.OsFamily;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Resolves a program name deterministically against absolute search directories and optional path extensions.
 *
 * <p>Empty and relative search entries are skipped and never imply the current directory. A program containing a path
 * separator is considered directly and is made absolute against the JVM current directory. Resolution selects the first
 * regular executable file, normalizes its absolute path without following symbolic links, and performs at most
 * {@code searchPath().size() * max(1, pathExtensions().size())} file-system checks for a bare name. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Command#withSearchPath(List)
 */
public final class ProgramResolver {

    /**
     * Default Windows executable extension order when {@code PATHEXT} is absent.
     */
    @NotNull
    private static final List<String> DEFAULT_WINDOWS_EXTENSIONS = List.of(".COM", ".EXE", ".BAT", ".CMD");

    /**
     * Absolute search directories in deterministic order.
     */
    @NotNull
    private final List<Path> searchPath;

    /**
     * Candidate extensions in deterministic order.
     */
    @NotNull
    private final List<String> pathExtensions;

    /**
     * Creates one resolver from validated snapshots.
     *
     * @param searchPath absolute search directories
     * @param pathExtensions validated extension list
     */
    private ProgramResolver(@NotNull final List<Path> searchPath, @NotNull final List<String> pathExtensions) {
        this.searchPath = List.copyOf(searchPath);
        this.pathExtensions = List.copyOf(pathExtensions);
    }

    /**
     * Creates a resolver from explicit ordered search and extension lists.
     *
     * <p>Empty or relative search entries are skipped. Extensions are matched case-insensitively and retain their exact
     * supplied spelling when appended.
     *
     * @param searchPath directories considered in order
     * @param pathExtensions extensions considered in order, each beginning with {@code .}
     * @return a new immutable resolver
     * @throws NullPointerException if a list or element is {@code null}
     * @throws IllegalArgumentException if an extension is empty or does not begin with {@code .}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ProgramResolver of(@NotNull final List<Path> searchPath,
            @NotNull final List<String> pathExtensions) {
        Objects.requireNonNull(searchPath, "searchPath");
        Objects.requireNonNull(pathExtensions, "pathExtensions");
        final List<Path> directories = new ArrayList<>(searchPath.size());
        for (final Path directory : searchPath) {
            final Path checked = Objects.requireNonNull(directory, "searchPath contains null");
            if (!checked.toString().isEmpty() && checked.isAbsolute()) {
                directories.add(checked);
            }
        }
        final List<String> extensions = new ArrayList<>(pathExtensions.size());
        for (final String extension : pathExtensions) {
            final String checked = Objects.requireNonNull(extension, "pathExtensions contains null");
            if (checked.isEmpty() || checked.charAt(0) != '.') {
                throw new IllegalArgumentException("path extension must begin with '.': " + checked);
            }
            extensions.add(checked);
        }
        return new ProgramResolver(directories, extensions);
    }

    /**
     * Creates a resolver from the current parent {@code PATH} and, on Windows, {@code PATHEXT}.
     *
     * <p>Absent {@code PATH} yields no search directories. Empty, relative, and syntactically invalid entries are
     * skipped.
     * Windows uses {@code .COM;.EXE;.BAT;.CMD} when {@code PATHEXT} is absent; malformed extension entries are skipped.
     *
     * @return a new immutable parent-environment resolver
     */
    @NotNull
    public static ProgramResolver fromParentEnvironment() {
        return fromParentEnvironment(OsFamily.current());
    }

    /**
     * Creates a resolver from the parent environment for the selected target operating-system family.
     *
     * <p>The explicit target makes the package-local execution path testable without running a Windows child on another
     * host. Public callers use {@link #fromParentEnvironment()} and therefore select the current operating system.
     *
     * @param os target operating-system family
     * @return a new immutable parent-environment resolver
     * @throws NullPointerException if {@code os} is {@code null}
     */
    @NotNull
    static ProgramResolver fromParentEnvironment(@NotNull final OsFamily os) {
        Objects.requireNonNull(os, "os");
        final List<Path> directories = new ArrayList<>();
        final String path = System.getenv("PATH");
        if (path != null) {
            final String[] entries = path.split(Pattern.quote(File.pathSeparator), -1);
            for (final String entry : entries) {
                try {
                    final Path candidate = Path.of(entry);
                    if (!entry.isEmpty() && candidate.isAbsolute()) {
                        directories.add(candidate);
                    }
                } catch (final InvalidPathException exception) {
                    // An unusable parent entry never means the current directory.
                }
            }
        }
        final List<String> extensions = new ArrayList<>();
        if (os.isWindows()) {
            final String parentExtensions = System.getenv("PATHEXT");
            if (parentExtensions == null) {
                extensions.addAll(DEFAULT_WINDOWS_EXTENSIONS);
            } else {
                final String[] entries = parentExtensions.split(";", -1);
                for (final String entry : entries) {
                    if (!entry.isEmpty() && entry.charAt(0) == '.') {
                        extensions.add(entry);
                    }
                }
            }
        }
        return new ProgramResolver(directories, extensions);
    }

    /**
     * Finds the first regular executable candidate without following its symbolic-link target for the returned
     * spelling.
     *
     * @param program non-empty bare name or path without NUL
     * @return the normalized absolute candidate with symlinks retained, or {@code null} when none qualifies
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if {@code program} is empty or contains NUL
     */
    @Nullable
    public Path resolve(@NotNull final String program) {
        for (final Path candidate : this.candidates(program)) {
            try {
                if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                    return candidate.toAbsolutePath().normalize();
                }
            } catch (final SecurityException exception) {
                // An inaccessible candidate cannot be selected.
            }
        }
        return null;
    }

    /**
     * Expands a program into every path candidate in deterministic search and extension order.
     *
     * @param program non-empty bare name or path without NUL
     * @return a new immutable candidate list
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if {@code program} is empty or contains NUL
     */
    @NotNull
    public @Unmodifiable List<Path> candidates(@NotNull final String program) {
        validateProgram(program);
        final List<Path> bases = new ArrayList<>();
        final boolean path = program.indexOf('/') >= 0
                || OsFamily.current().isWindows() && program.indexOf('\\') >= 0;
        if (path) {
            try {
                final Path parsed = Path.of(program);
                bases.add(parsed.isAbsolute() ? parsed : parsed.toAbsolutePath());
            } catch (final InvalidPathException exception) {
                return List.of();
            }
        } else {
            for (final Path directory : this.searchPath) {
                try {
                    bases.add(directory.resolve(program));
                } catch (final InvalidPathException exception) {
                    // One invalid candidate does not affect later search directories.
                }
            }
        }
        final List<Path> result = new ArrayList<>();
        for (final Path base : bases) {
            this.expand(base, result);
        }
        return List.copyOf(result);
    }

    /**
     * Returns the absolute search directories.
     *
     * @return the immutable ordered search path
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Path> searchPath() {
        return this.searchPath;
    }

    /**
     * Returns the candidate extension order.
     *
     * @return the immutable ordered extension list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> pathExtensions() {
        return this.pathExtensions;
    }

    /**
     * Appends either the base itself or one candidate per configured extension.
     *
     * <p>Windows ignores dots and spaces at the end of a file name, so {@code run.bat.} already has an extension.
     *
     * @param base candidate without extension expansion
     * @param result mutable result list
     */
    private void expand(@NotNull final Path base, @NotNull final List<Path> result) {
        final Path fileName = base.getFileName();
        final String name = fileName == null ? "" : fileName.toString();
        int end = name.length();
        while (end > 0 && (name.charAt(end - 1) == '.' || name.charAt(end - 1) == ' ')) {
            end--;
        }
        final String spelling = name.substring(0, end).toLowerCase(Locale.ROOT);
        boolean alreadyExtended = false;
        for (final String extension : this.pathExtensions) {
            if (spelling.endsWith(extension.toLowerCase(Locale.ROOT))) {
                alreadyExtended = true;
                break;
            }
        }
        if (this.pathExtensions.isEmpty() || alreadyExtended) {
            result.add(base);
            return;
        }
        for (final String extension : this.pathExtensions) {
            try {
                result.add(Path.of(base.toString() + extension));
            } catch (final InvalidPathException exception) {
                // Invalid extension expansion is skipped while preserving later order.
            }
        }
    }

    /**
     * Validates the program spelling before path parsing.
     *
     * @param program candidate program name or path
     * @throws NullPointerException if {@code program} is {@code null}
     * @throws IllegalArgumentException if it is empty or contains NUL
     */
    private static void validateProgram(@NotNull final String program) {
        Objects.requireNonNull(program, "program");
        if (program.isEmpty()) {
            throw new IllegalArgumentException("program must not be empty");
        }
        if (program.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("program contains NUL");
        }
    }
}

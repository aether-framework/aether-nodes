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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Blocking;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.regex.Pattern;

/**
 * Describes the ordered class path of an isolated worker JVM.
 *
 * <p>Entries are absolute normalized paths on the default file system. Duplicate paths are removed while keeping their
 * first position. Missing entries are retained because the Java launcher ignores them. Wildcard file names and paths
 * containing the platform path separator are rejected so {@link #joined()} has exactly the configured meaning.
 *
 * <p>{@link #canLoad(String)} checks directory files, jar base entries, and transitive manifest {@code Class-Path}
 * links without loading a class or scanning a class loader. It searches every configured entry and opens at most 256
 * distinct manifest-referenced jars per call, follows each manifest path once, ignores multi-release-only entries, and
 * treats I/O or zip failures as a miss. Runtime-image classes such as {@code java.lang.String} are intentionally
 * absent.
 *
 * <p>Instances are immutable, compare by their ordered entries, and are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ClassPath {

    /**
     * Maximum number of jar files opened by one lookup.
     */
    private static final int MAX_JARS = 256;

    /**
     * Absolute normalized entries in launcher order.
     */
    @NotNull
    private final List<Path> entries;

    /**
     * Creates one immutable class path from validated entries.
     *
     * @param entries ordered absolute normalized entries
     */
    private ClassPath(@NotNull final List<Path> entries) {
        this.entries = List.copyOf(entries);
    }

    /**
     * Creates a class path from ordered file-system entries.
     *
     * @param entries entries to normalize, deduplicate, and retain
     * @return a new immutable class path
     * @throws NullPointerException if {@code entries} or an element is {@code null}
     * @throws IllegalArgumentException if an entry is outside the default file system, contains the platform path
     *         separator, or has the file name {@code *}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ClassPath of(@NotNull final List<Path> entries) {
        Objects.requireNonNull(entries, "entries");
        final Set<Path> unique = new LinkedHashSet<>();
        for (final Path entry : entries) {
            final Path checked = Objects.requireNonNull(entry, "entries contains null");
            if (checked.getFileSystem() != FileSystems.getDefault()) {
                throw new IllegalArgumentException("class path entry is not on the default file system: " + checked);
            }
            final Path normalized = checked.toAbsolutePath().normalize();
            final String text = normalized.toString();
            if (text.indexOf(File.pathSeparatorChar) >= 0) {
                throw new IllegalArgumentException("class path entry contains '" + File.pathSeparatorChar + "': "
                        + normalized);
            }
            final Path fileName = normalized.getFileName();
            if (fileName != null && fileName.toString().equals("*")) {
                throw new IllegalArgumentException("class path wildcard entries are not supported: " + normalized);
            }
            unique.add(normalized);
        }
        return new ClassPath(List.copyOf(unique));
    }

    /**
     * Captures the current JVM's {@code java.class.path} property.
     *
     * <p>Empty path elements are skipped rather than interpreted as the current directory.
     *
     * @return a newly captured immutable class path
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public static ClassPath current() {
        final String value = System.getProperty("java.class.path", "");
        final String[] parts = value.split(Pattern.quote(File.pathSeparator), -1);
        final List<Path> result = new ArrayList<>(parts.length);
        for (final String part : parts) {
            if (!part.isEmpty()) {
                result.add(Path.of(part));
            }
        }
        return of(result);
    }

    /**
     * Creates a class path from the code-source locations of classes in argument order.
     *
     * @param classes classes whose file code sources are required
     * @return a new deduplicated immutable class path
     * @throws NullPointerException if {@code classes} or an element is {@code null}
     * @throws IllegalArgumentException if a class has no code-source file location or the location is not a valid path
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ClassPath containing(@NotNull final Class<?> @NotNull ... classes) {
        Objects.requireNonNull(classes, "classes");
        final List<Path> result = new ArrayList<>(classes.length);
        for (final Class<?> type : classes) {
            final Class<?> checked = Objects.requireNonNull(type, "classes contains null");
            final CodeSource source = checked.getProtectionDomain().getCodeSource();
            if (source == null || source.getLocation() == null) {
                throw new IllegalArgumentException("class has no code source: " + checked.getName());
            }
            final URL location = source.getLocation();
            if (!location.getProtocol().equals("file")) {
                throw new IllegalArgumentException("class code source is not a file URL: " + checked.getName()
                        + " (" + location + ')');
            }
            try {
                result.add(Path.of(location.toURI()));
            } catch (final URISyntaxException | IllegalArgumentException exception) {
                throw new IllegalArgumentException("class code source is not a valid path: " + checked.getName()
                        + " (" + location + ')', exception);
            }
        }
        return of(result);
    }

    /**
     * Concatenates class paths while preserving the first occurrence of every entry.
     *
     * @param other entries considered after all entries of this path
     * @return a new immutable concatenation
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ClassPath concat(@NotNull final ClassPath other) {
        Objects.requireNonNull(other, "other");
        final List<Path> result = new ArrayList<>(this.entries.size() + other.entries.size());
        result.addAll(this.entries);
        result.addAll(other.entries);
        return of(result);
    }

    /**
     * Returns the ordered absolute normalized entries.
     *
     * @return the immutable entry list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Path> entries() {
        return this.entries;
    }

    /**
     * Checks whether a base class file is present in a directory, jar, or transitive manifest class path.
     *
     * <p>Every configured entry is checked in order. Transitive manifest links are bounded to 256 distinct jars so a
     * malformed manifest graph cannot make one lookup unbounded.
     *
     * @param binaryName dot-separated binary class name
     * @return {@code true} when a base class entry is present
     * @throws NullPointerException if {@code binaryName} is {@code null}
     * @throws IllegalArgumentException if {@code binaryName} is empty or is not dot-separated Java identifiers
     */
    @Blocking
    public boolean canLoad(@NotNull final String binaryName) {
        validateBinaryName(binaryName);
        final String resource = binaryName.replace('.', '/') + ".class";
        int manifestOpened = 0;
        final Set<Path> visitedManifestEntries = new LinkedHashSet<>();
        for (final Path entry : this.entries) {
            try {
                if (Files.isDirectory(entry)) {
                    if (Files.isRegularFile(entry.resolve(resource))) {
                        return true;
                    }
                    continue;
                }
                if (!Files.isRegularFile(entry)) {
                    continue;
                }
            } catch (final SecurityException exception) {
                continue;
            }
            final Path directJar = entry.toAbsolutePath().normalize();
            final ArrayDeque<Path> pending = new ArrayDeque<>();
            try (JarFile file = new JarFile(directJar.toFile(), false)) {
                if (file.getJarEntry(resource) != null) {
                    return true;
                }
                addManifestEntries(directJar, file.getManifest(), pending);
            } catch (final IOException | SecurityException exception) {
                // An unreadable or malformed archive does not contain a usable class entry.
            }
            while (!pending.isEmpty()) {
                final Path manifestEntry = pending.removeFirst().toAbsolutePath().normalize();
                if (!visitedManifestEntries.add(manifestEntry)) {
                    continue;
                }
                try {
                    if (Files.isDirectory(manifestEntry)) {
                        if (Files.isRegularFile(manifestEntry.resolve(resource))) {
                            return true;
                        }
                        continue;
                    }
                    if (!Files.isRegularFile(manifestEntry) || manifestOpened >= MAX_JARS) {
                        continue;
                    }
                } catch (final SecurityException exception) {
                    continue;
                }
                manifestOpened++;
                try (JarFile file = new JarFile(manifestEntry.toFile(), false)) {
                    if (file.getJarEntry(resource) != null) {
                        return true;
                    }
                    addManifestEntries(manifestEntry, file.getManifest(), pending);
                } catch (final IOException | SecurityException exception) {
                    // An unreadable or malformed archive does not contain a usable class entry.
                }
            }
        }
        return false;
    }

    /**
     * Joins entries using the running platform's class-path separator.
     *
     * @return the exact launcher class-path argument
     */
    @ApiStatus.Internal
    @NotNull
    public String joined() {
        return String.join(File.pathSeparator, this.entries.stream().map(Path::toString).toList());
    }

    /**
     * Compares ordered normalized class-path entries.
     *
     * @param other object to compare
     * @return {@code true} when both paths have equal ordered entries
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof ClassPath path && this.entries.equals(path.entries);
    }

    /**
     * Hashes the ordered normalized entries.
     *
     * @return deterministic entry-list hash
     */
    @Override
    public int hashCode() {
        return this.entries.hashCode();
    }

    /**
     * Returns a bounded representation showing at most three entries.
     *
     * @return deterministic bounded class-path text
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder("ClassPath[")
                .append(this.entries.size()).append(" entries: ");
        final int shown = Math.min(3, this.entries.size());
        for (int index = 0; index < shown; index++) {
            if (index > 0) {
                result.append(", ");
            }
            result.append(this.entries.get(index));
        }
        if (shown < this.entries.size()) {
            result.append(", and ").append(this.entries.size() - shown).append(" more");
        }
        return result.append(']').toString();
    }

    /**
     * Adds valid file-scheme manifest class-path entries in declaration order.
     *
     * @param owner jar that owns the manifest
     * @param manifest manifest, or {@code null}
     * @param pending work list receiving resolved jar paths
     */
    private static void addManifestEntries(@NotNull final Path owner,
            @Nullable final Manifest manifest,
            @NotNull final ArrayDeque<Path> pending) {
        if (manifest == null) {
            return;
        }
        final String classPath = manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
        if (classPath == null || classPath.isBlank()) {
            return;
        }
        final URI base = owner.toUri();
        final String[] values = classPath.trim().split(" +");
        for (final String value : values) {
            try {
                final URI resolved = base.resolve(new URI(value));
                if (resolved.getScheme() != null && resolved.getScheme().equalsIgnoreCase("file")) {
                    pending.add(Path.of(resolved));
                }
            } catch (final URISyntaxException | IllegalArgumentException exception) {
                // One malformed manifest entry does not hide later entries.
            }
        }
    }

    /**
     * Validates dot-separated Java identifiers, including supplementary Unicode code points.
     *
     * @param binaryName name to validate
     * @throws NullPointerException if {@code binaryName} is {@code null}
     * @throws IllegalArgumentException if {@code binaryName} is not a dot-separated Java binary name
     */
    static void validateBinaryName(@NotNull final String binaryName) {
        Objects.requireNonNull(binaryName, "binaryName");
        if (binaryName.isEmpty()) {
            throw new IllegalArgumentException("binaryName must not be empty");
        }
        boolean first = true;
        for (int offset = 0; offset < binaryName.length();) {
            final int codePoint = binaryName.codePointAt(offset);
            if (codePoint == '.') {
                if (first) {
                    throw invalidBinaryName(binaryName);
                }
                first = true;
            } else {
                final boolean valid = first
                        ? Character.isJavaIdentifierStart(codePoint)
                        : Character.isJavaIdentifierPart(codePoint);
                if (!valid) {
                    throw invalidBinaryName(binaryName);
                }
                first = false;
            }
            offset += Character.charCount(codePoint);
        }
        if (first) {
            throw invalidBinaryName(binaryName);
        }
    }

    /**
     * Creates the stable misuse exception for a malformed binary name.
     *
     * @param binaryName rejected name
     * @return exception naming the value and grammar
     */
    @NotNull
    private static IllegalArgumentException invalidBinaryName(@NotNull final String binaryName) {
        return new IllegalArgumentException("binaryName must be dot-separated Java identifiers, but was \""
                + binaryName + '\"');
    }
}

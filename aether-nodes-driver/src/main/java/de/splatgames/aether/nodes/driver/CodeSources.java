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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileVisitResult;
import java.nio.file.FileVisitor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Hashes the code sources that define compiler and framework behaviour.
 *
 * <p>Jar files are rehashed when their size or modification time changes. Class directories are deliberately memoised
 * for the lifetime of the loaded classes: changing a class directory cannot change code already loaded in the current
 * JVM. A source-less class falls back to its own class-file resource.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CodeSources {

    /**
     * Bounds directory traversal before hashing to keep identity construction finite.
     */
    private static final int MAX_DIRECTORY_FILES = 1_048_576;

    /**
     * Memoises jar digests while their inexpensive file attributes stay unchanged.
     */
    @NotNull
    private static final Map<String, FileDigest> FILE_DIGESTS = new ConcurrentHashMap<>();

    /**
     * Memoises class-directory digests for the lifetime of loaded classes.
     */
    @NotNull
    private static final Map<String, Digest> DIRECTORY_DIGESTS = new ConcurrentHashMap<>();

    /**
     * Guards one-time publication of the framework salt.
     */
    @NotNull
    private static final Object FRAMEWORK_LOCK = new Object();

    /**
     * Holds the framework salt after its first successful computation.
     */
    private static volatile String framework;

    /**
     * Prevents construction of the stateless identity support.
     */
    private CodeSources() {
    }

    /**
     * Combines the distinct code-source digests of the supplied anchors.
     *
     * @param anchors non-empty validated anchor array
     * @return path-independent digest whose value ignores anchor order and duplicates
     * @throws NullPointerException if the array or an anchor is {@code null}
     * @throws IllegalArgumentException if an anchor cannot be identified or a class directory exceeds the file limit
     * @throws UncheckedIOException if a readable code source cannot be hashed
     */
    @NotNull
    static Digest digest(@NotNull final Class<?> @NotNull [] anchors) {
        Objects.requireNonNull(anchors, "anchors");
        final Map<String, Digest> distinct = new LinkedHashMap<>();
        for (final Class<?> anchor : anchors) {
            final Digest digest = digestAnchor(anchor);
            distinct.putIfAbsent(digest.toHex(), digest);
        }
        final List<Map.Entry<String, Digest>> ordered = new ArrayList<>(distinct.entrySet());
        ordered.sort(Map.Entry.comparingByKey());
        final KeyWriter writer = KeyWriter.start("aether-nodes/compiler-implementation/v1");
        for (final Map.Entry<String, Digest> entry : ordered) {
            writer.put("code-source", entry.getValue());
        }
        return writer.finish().digest();
    }

    /**
     * Returns the content identity of the framework pieces used by every driver run.
     *
     * @return {@code aether-nodes/} followed by a stable 64-digit lower-case hexadecimal digest
     * @throws IllegalArgumentException if a framework class cannot be identified
     * @throws UncheckedIOException if a framework code source cannot be hashed
     */
    @NotNull
    static String framework() {
        String result = CodeSources.framework;
        if (result == null) {
            synchronized (FRAMEWORK_LOCK) {
                result = CodeSources.framework;
                if (result == null) {
                    final Digest digest = digest(new Class<?>[] {
                        CompilerDriver.class,
                        Diagnostic.class,
                        JsonValue.class
                    });
                    result = "aether-nodes/" + digest.toHex();
                    CodeSources.framework = result;
                }
            }
        }
        return result;
    }

    /**
     * Hashes one anchor through its file code source or class-file resource.
     *
     * @param anchor class whose loaded implementation is identified
     * @return stable content digest
     * @throws NullPointerException if {@code anchor} is {@code null}
     * @throws IllegalArgumentException if no readable representation exists
     * @throws UncheckedIOException if file or resource bytes cannot be read
     */
    @NotNull
    private static Digest digestAnchor(@NotNull final Class<?> anchor) {
        Objects.requireNonNull(anchor, "anchor");
        final URL location = anchor.getProtectionDomain().getCodeSource() == null
                ? null
                : anchor.getProtectionDomain().getCodeSource().getLocation();
        if (location != null && "file".equalsIgnoreCase(location.getProtocol())) {
            final Path path = filePath(location);
            try {
                if (Files.isRegularFile(path)) {
                    return digestFile(path);
                }
                if (Files.isDirectory(path)) {
                    return DIRECTORY_DIGESTS.computeIfAbsent(path.toString(), ignored -> digestDirectory(path));
                }
            } catch (final UncheckedIOException exception) {
                throw exception;
            }
        }
        return digestClassBytes(anchor);
    }

    /**
     * Converts a file URL without silently accepting malformed URI syntax.
     *
     * @param location file code-source URL
     * @return corresponding path
     * @throws IllegalArgumentException if the URL cannot form a path
     */
    @NotNull
    private static Path filePath(@NotNull final URL location) {
        try {
            final URI uri = location.toURI();
            return Path.of(uri);
        } catch (final URISyntaxException | IllegalArgumentException exception) {
            throw new IllegalArgumentException("invalid code-source location " + location, exception);
        }
    }

    /**
     * Hashes a jar or other regular code-source file with attribute-based memo validation.
     *
     * @param path regular source file
     * @return current file digest
     * @throws UncheckedIOException if attributes or content cannot be read
     */
    @NotNull
    private static Digest digestFile(@NotNull final Path path) {
        try {
            final long size = Files.size(path);
            final long modified = Files.getLastModifiedTime(path).toMillis();
            final String key = path.toString();
            final FileDigest previous = FILE_DIGESTS.get(key);
            if (previous != null && previous.size() == size && previous.modified() == modified) {
                return previous.digest();
            }
            final Digest digest = Digest.ofFile(path);
            FILE_DIGESTS.put(key, new FileDigest(size, modified, digest));
            return digest;
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot hash code source " + path, exception);
        }
    }

    /**
     * Hashes sorted relative names and contents in a class directory.
     *
     * @param root class directory
     * @return directory digest with no absolute path contribution
     * @throws IllegalArgumentException if the directory contains more than the allowed regular files
     * @throws UncheckedIOException if traversal or content reads fail
     */
    @NotNull
    private static Digest digestDirectory(@NotNull final Path root) {
        final List<Path> files = new ArrayList<>();
        try {
            Files.walkFileTree(root, new FileVisitor<>() {
                /**
                 * Continues through every directory without following symbolic links.
                 *
                 * @param directory visited directory
                 * @param attributes directory attributes
                 * @return {@link FileVisitResult#CONTINUE}
                 */
                @NotNull
                @Override
                public FileVisitResult preVisitDirectory(@NotNull final Path directory,
                        @NotNull final BasicFileAttributes attributes) {
                    return FileVisitResult.CONTINUE;
                }

                /**
                 * Retains one regular file while enforcing the directory bound.
                 *
                 * @param file visited file
                 * @param attributes no-follow file attributes
                 * @return {@link FileVisitResult#CONTINUE}
                 * @throws DirectoryLimitException when one more regular file would exceed the bound
                 */
                @NotNull
                @Override
                public FileVisitResult visitFile(@NotNull final Path file,
                        @NotNull final BasicFileAttributes attributes) {
                    if (attributes.isRegularFile()) {
                        if (files.size() == MAX_DIRECTORY_FILES) {
                            throw new DirectoryLimitException(root);
                        }
                        files.add(file);
                    }
                    return FileVisitResult.CONTINUE;
                }

                /**
                 * Propagates a traversal failure to the digest boundary.
                 *
                 * @param file rejected path
                 * @param exception provider failure
                 * @return never returns normally
                 * @throws IOException always, preserving the provider failure
                 */
                @NotNull
                @Override
                public FileVisitResult visitFileFailed(@NotNull final Path file,
                        @NotNull final IOException exception) throws IOException {
                    throw exception;
                }

                /**
                 * Continues after a complete directory or propagates its deferred failure.
                 *
                 * @param directory completed directory
                 * @param exception deferred traversal failure, or {@code null}
                 * @return {@link FileVisitResult#CONTINUE} after success
                 * @throws IOException if traversal supplied a deferred failure
                 */
                @NotNull
                @Override
                public FileVisitResult postVisitDirectory(@NotNull final Path directory,
                        @Nullable final IOException exception) throws IOException {
                    if (exception != null) {
                        throw exception;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
            files.sort(Comparator.comparing(file -> relativeName(root, file)));
            final KeyWriter writer = KeyWriter.start("aether-nodes/code-directory/v1");
            for (final Path file : files) {
                writer.put("file", relativeName(root, file));
                writer.put("content", Digest.ofFile(file));
            }
            return writer.finish().digest();
        } catch (final DirectoryLimitException exception) {
            throw new IllegalArgumentException(
                    "class directory contains more than " + MAX_DIRECTORY_FILES + " regular files: " + root,
                    exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot hash code directory " + root, exception);
        }
    }

    /**
     * Produces the platform-independent relative name used in a directory digest.
     *
     * @param root class directory
     * @param file descendant regular file
     * @return root-relative path joined with slash separators
     */
    @NotNull
    private static String relativeName(@NotNull final Path root, @NotNull final Path file) {
        final Path relative = root.relativize(file);
        final StringBuilder result = new StringBuilder();
        for (final Path segment : relative) {
            if (!result.isEmpty()) {
                result.append('/');
            }
            result.append(segment);
        }
        return result.toString();
    }

    /**
     * Hashes a class's own byte resource when no readable file code source exists.
     *
     * @param anchor class to identify
     * @return class-name-and-content digest
     * @throws IllegalArgumentException if the class resource is absent
     * @throws UncheckedIOException if the class resource cannot be read
     */
    @NotNull
    private static Digest digestClassBytes(@NotNull final Class<?> anchor) {
        final String name = anchor.getName();
        String simple = name.substring(name.lastIndexOf('.') + 1);
        final int hiddenSeparator = simple.indexOf('/');
        if (hiddenSeparator >= 0) {
            simple = simple.substring(0, hiddenSeparator);
        }
        final String resource = simple + ".class";
        try (InputStream input = anchor.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalArgumentException("cannot identify the implementation of " + name
                        + ": it has no readable code source and no class-file resource");
            }
            final Digest content = Digest.of(input.readAllBytes());
            return KeyWriter.start("aether-nodes/class-bytes/v1")
                    .put("class", name)
                    .put("content", content)
                    .finish()
                    .digest();
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read class-file resource of " + name, exception);
        }
    }

    /**
     * Records the inexpensive attributes that validate a memoised regular-file digest.
     *
     * @param size observed file size in bytes
     * @param modified observed last-modified time in milliseconds
     * @param digest content digest read with those attributes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FileDigest(long size, long modified, @NotNull Digest digest) {

        /**
         * Ensures the memo never stores a missing digest.
         *
         * @throws NullPointerException if {@code digest} is {@code null}
         */
        private FileDigest {
            Objects.requireNonNull(digest, "digest");
        }
    }

    /**
     * Stops the JDK file visitor without converting the directory limit to an I/O failure.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class DirectoryLimitException extends RuntimeException {

        /**
         * Required by {@link java.io.Serializable}.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Names the directory whose bounded walk exceeded the limit.
         *
         * @param root class directory
         */
        private DirectoryLimitException(@NotNull final Path root) {
            super(root.toString(), null, false, false);
        }
    }
}

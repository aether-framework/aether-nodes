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

package de.splatgames.aether.nodes.process.isolation.internal.host;

import de.splatgames.aether.nodes.process.isolation.worker.WorkerSpec;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.zip.ZipException;

/**
 * Computes content-sensitive worker launch keys and memoizes unchanged class-path entry digests.
 *
 * <p>The canonical text preserves command and class-path order and length-prefixes every free-form value. Digesting a
 * changed jar is linear in its bytes. File reads happen outside the memo lock so unrelated keys can be computed
 * concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AotKeys {

    /**
     * Canonical key-format marker.
     */
    private static final String FORMAT = "aether-nodes-aot 1\n";

    /**
     * Maximum number of unchanged jar digests retained by one cache.
     */
    private static final int MAX_MEMO_ENTRIES = 4_096;

    /**
     * Streaming digest buffer size.
     */
    private static final int DIGEST_BUFFER_BYTES = 64 * 1_024;

    /**
     * Guards the access-ordered digest memo.
     */
    @NotNull
    private final Object memoLock = new Object();

    /**
     * Access-ordered content identities keyed by path and observed file identity.
     */
    @NotNull
    private final LinkedHashMap<MemoKey, MemoEntry> memo = new LinkedHashMap<>(16, 0.75F, true);

    /**
     * Creates a key calculator with an empty digest memo.
     */
    public AotKeys() {
        // The digest memo starts empty.
    }

    /**
     * Computes a key without allowing file-system or digest failures to escape.
     *
     * @param spec worker launch specification
     * @return a lowercase SHA-256 key or a deterministic reason the launch cannot be cached
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    @NotNull
    public Result key(@NotNull final WorkerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        try {
            final String canonical = this.buildCanonicalText(spec);
            return new Key(canonicalHash(canonical));
        } catch (final KeyFailure failure) {
            return new Unusable(failure.getMessage());
        } catch (final IOException | SecurityException failure) {
            return new Unusable("cannot compute the AOT cache key: " + reason(failure));
        }
    }

    /**
     * Returns the exact text hashed for a usable worker specification.
     *
     * @param spec worker launch specification
     * @return canonical length-prefixed text
     * @throws NullPointerException if {@code spec} is {@code null}
     * @throws IllegalArgumentException if a required file or class-path entry cannot be represented
     */
    @NotNull
    String canonicalText(@NotNull final WorkerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        try {
            return this.buildCanonicalText(spec);
        } catch (final KeyFailure | IOException | SecurityException failure) {
            throw new IllegalArgumentException(reason(failure), failure);
        }
    }

    /**
     * Hashes canonical key text as UTF-8 and encodes the SHA-256 digest in lowercase hexadecimal.
     *
     * @param canonical canonical launch description
     * @return 64-character lowercase content key
     * @throws NullPointerException if {@code canonical} is {@code null}
     */
    @NotNull
    static String canonicalHash(@NotNull final String canonical) {
        return hex(digest(Objects.requireNonNull(canonical, "canonical").getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * Returns the current bounded memo size for deterministic capacity tests.
     *
     * @return number of retained jar digests
     */
    int memoSize() {
        synchronized (this.memoLock) {
            return this.memo.size();
        }
    }

    /**
     * Builds the unambiguous canonical launch description.
     *
     * @param spec worker specification
     * @return canonical text
     * @throws IOException if a required file cannot be read
     * @throws KeyFailure if a class-path entry has an unsupported shape
     */
    @NotNull
    private String buildCanonicalText(@NotNull final WorkerSpec spec) throws IOException, KeyFailure {
        final StringBuilder text = new StringBuilder(FORMAT);
        final Path javaHome = spec.javaHome().toAbsolutePath().normalize();
        appendValue(text, "home", javaHome.toString());
        text.append("release ").append(this.releaseDigest(javaHome.resolve("release"))).append('\n');
        this.appendModules(text, javaHome.resolve("lib").resolve("modules"));
        final java.util.List<String> command = spec.command();
        for (int index = 1; index < command.size(); index++) {
            appendValue(text, "arg", command.get(index));
        }
        for (final Path entry : spec.classPath().entries()) {
            this.appendEntry(text, entry.toAbsolutePath().normalize());
        }
        return text.toString();
    }

    /**
     * Appends one length-prefixed free-form value.
     *
     * @param text destination text
     * @param label stable field label
     * @param value free-form value
     */
    private static void appendValue(@NotNull final StringBuilder text,
            @NotNull final String label,
            @NotNull final String value) {
        text.append(label).append(' ').append(value.length()).append(':').append(value).append('\n');
    }

    /**
     * Returns the JDK release-file content digest or the absence marker.
     *
     * @param release normalized release-file path
     * @return lowercase digest or {@code absent}
     * @throws IOException if an existing release path cannot be read as a regular file
     * @throws KeyFailure if the existing path is not a regular file
     */
    @NotNull
    private String releaseDigest(@NotNull final Path release) throws IOException, KeyFailure {
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(release, BasicFileAttributes.class);
        } catch (final NoSuchFileException exception) {
            return "absent";
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(release, exception);
        }
        if (!attributes.isRegularFile()) {
            throw cannotRead(release, new IOException("not a regular file"));
        }
        try {
            return hex(digest(Files.readAllBytes(release)));
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(release, exception);
        }
    }

    /**
     * Appends the modules-image size and millisecond timestamp, or two absence markers.
     *
     * @param text destination text
     * @param modules normalized modules-image path
     * @throws KeyFailure if an existing modules path is unreadable or not a regular file
     */
    private void appendModules(@NotNull final StringBuilder text,
            @NotNull final Path modules) throws KeyFailure {
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(modules, BasicFileAttributes.class);
        } catch (final NoSuchFileException exception) {
            text.append("modules absent absent\n");
            return;
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(modules, exception);
        }
        if (!attributes.isRegularFile()) {
            throw cannotRead(modules, new IOException("not a regular file"));
        }
        text.append("modules ")
                .append(attributes.size())
                .append(' ')
                .append(attributes.lastModifiedTime().toMillis())
                .append('\n');
    }

    /**
     * Appends one normalized class-path entry and its content identity.
     *
     * @param text destination text
     * @param entry normalized absolute entry
     * @throws KeyFailure if the entry cannot be read or has an unsupported shape
     */
    private void appendEntry(@NotNull final StringBuilder text,
            @NotNull final Path entry) throws KeyFailure {
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(entry, BasicFileAttributes.class);
        } catch (final NoSuchFileException exception) {
            appendEntryValue(text, entry, "missing", 0L, "-");
            return;
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(entry, exception);
        }
        if (attributes.isRegularFile()) {
            final MemoEntry memoEntry = this.jarDigest(entry, attributes);
            if (memoEntry.manifestClassPath()) {
                throw new KeyFailure("class path entry " + entry
                        + " has a manifest Class-Path; the JVM may load entries not represented by the AOT cache key");
            }
            appendEntryValue(text, entry, "jar", attributes.size(), memoEntry.digest());
            return;
        }
        if (attributes.isDirectory()) {
            if (emptyDirectory(entry)) {
                appendEntryValue(text, entry, "empty", 0L, "-");
                return;
            }
            throw new KeyFailure("class path entry " + entry
                    + " is a directory with content; the JVM stores classes in an AOT cache only from jar files");
        }
        throw cannotRead(entry, new IOException("unsupported file type"));
    }

    /**
     * Appends one class-path entry line.
     *
     * @param text destination text
     * @param entry normalized entry path
     * @param kind stable entry kind
     * @param size entry size
     * @param contentDigest lowercase content digest or {@code -}
     */
    private static void appendEntryValue(@NotNull final StringBuilder text,
            @NotNull final Path entry,
            @NotNull final String kind,
            final long size,
            @NotNull final String contentDigest) {
        final String path = entry.toString();
        text.append("entry ")
                .append(path.length()).append(':').append(path)
                .append(' ').append(kind)
                .append(' ').append(size)
                .append(' ').append(contentDigest)
                .append('\n');
    }

    /**
     * Reports directory emptiness after reading at most one entry.
     *
     * @param directory normalized directory path
     * @return {@code true} when no directory entry exists
     * @throws KeyFailure if the directory cannot be opened
     */
    private static boolean emptyDirectory(@NotNull final Path directory) throws KeyFailure {
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            return !entries.iterator().hasNext();
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(directory, exception);
        }
    }

    /**
     * Reports whether a regular file is an archive whose manifest extends the launcher class path.
     *
     * <p>Such an archive is not cacheable because the manifest's indirect entries are not part of the explicit worker
     * class path and can change without changing the archive that names them. A non-archive regular file is retained as
     * a cacheable launcher entry, matching the ordinary class-path handling.
     *
     * @param entry normalized regular-file class-path entry
     * @return {@code true} when a non-blank manifest {@code Class-Path} attribute is present
     * @throws KeyFailure if an archive cannot be read safely
     */
    private static boolean hasManifestClassPath(@NotNull final Path entry) throws KeyFailure {
        try (JarFile archive = new JarFile(entry.toFile(), false)) {
            final Manifest manifest = archive.getManifest();
            if (manifest == null) {
                return false;
            }
            final String classPath = manifest.getMainAttributes().getValue(Attributes.Name.CLASS_PATH);
            return classPath != null && !classPath.isBlank();
        } catch (final ZipException exception) {
            return false;
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(entry, exception);
        }
    }

    /**
     * Returns the memoized content and manifest identity for one observed regular class-path file.
     *
     * @param path normalized regular-file path
     * @param attributes attributes observed before reading
     * @return lowercase SHA-256 content digest and manifest class-path state
     * @throws KeyFailure if file content or an archive manifest cannot be read
     */
    @NotNull
    private MemoEntry jarDigest(@NotNull final Path path,
            @NotNull final BasicFileAttributes attributes) throws KeyFailure {
        final Object rawFileKey = attributes.fileKey();
        final MemoKey memoKey = new MemoKey(
                path,
                attributes.size(),
                attributes.lastModifiedTime().to(TimeUnit.NANOSECONDS),
                rawFileKey == null ? "" : rawFileKey.toString());
        synchronized (this.memoLock) {
            final MemoEntry cached = this.memo.get(memoKey);
            if (cached != null) {
                return cached;
            }
        }
        final String computed;
        try (InputStream input = Files.newInputStream(path)) {
            final MessageDigest digest = sha256();
            final byte[] buffer = new byte[DIGEST_BUFFER_BYTES];
            while (true) {
                final int read = input.read(buffer);
                if (read < 0) {
                    break;
                }
                digest.update(buffer, 0, read);
            }
            computed = hex(digest.digest());
        } catch (final IOException | SecurityException exception) {
            throw cannotRead(path, exception);
        }
        final MemoEntry computedEntry = new MemoEntry(computed, hasManifestClassPath(path));
        synchronized (this.memoLock) {
            final MemoEntry raced = this.memo.get(memoKey);
            if (raced != null) {
                return raced;
            }
            this.memo.put(memoKey, computedEntry);
            if (this.memo.size() > MAX_MEMO_ENTRIES) {
                final Map.Entry<MemoKey, MemoEntry> eldest = this.memo.entrySet().iterator().next();
                this.memo.remove(eldest.getKey());
            }
        }
        return computedEntry;
    }

    /**
     * Creates a stable file-specific failure.
     *
     * @param path file that could not be read
     * @param cause underlying failure
     * @return key failure naming the file and bounded reason
     */
    @NotNull
    private static KeyFailure cannotRead(@NotNull final Path path,
            @NotNull final Throwable cause) {
        return new KeyFailure("cannot read " + path + ": " + reason(cause));
    }

    /**
     * Creates a fresh SHA-256 digest implementation required by every Java runtime.
     *
     * @return fresh digest
     * @throws AssertionError if the mandatory algorithm is unavailable
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new AssertionError("SHA-256 is unavailable", exception);
        }
    }

    /**
     * Computes a SHA-256 digest for one byte array.
     *
     * @param bytes bytes to digest
     * @return 32-byte digest
     */
    @NotNull
    private static byte[] digest(@NotNull final byte[] bytes) {
        return sha256().digest(bytes);
    }

    /**
     * Encodes bytes as lowercase hexadecimal text.
     *
     * @param bytes bytes to encode
     * @return lowercase text with two digits per byte
     */
    @NotNull
    private static String hex(@NotNull final byte[] bytes) {
        final char[] result = new char[bytes.length * 2];
        final char[] digits = "0123456789abcdef".toCharArray();
        for (int index = 0; index < bytes.length; index++) {
            final int value = bytes[index] & 0xff;
            result[index * 2] = digits[value >>> 4];
            result[index * 2 + 1] = digits[value & 0x0f];
        }
        return new String(result);
    }

    /**
     * Returns a non-empty bounded explanation for one failure.
     *
     * @param failure failure to explain
     * @return message or simple type name
     */
    @NotNull
    private static String reason(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    /**
     * Represents key computation success or a reason caching is unsafe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public sealed interface Result permits Key, Unusable {
    }

    /**
     * Carries one content-sensitive lowercase SHA-256 key.
     *
     * @param hex 64 lowercase hexadecimal characters
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Key(@NotNull String hex) implements Result {

        /**
         * Validates the stable digest representation.
         *
         * @throws NullPointerException if {@code hex} is {@code null}
         * @throws IllegalArgumentException if {@code hex} is not 64 lowercase hexadecimal characters
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Key {
            Objects.requireNonNull(hex, "hex");
            if (hex.length() != 64 || !hex.chars().allMatch(AotKeys::lowerHex)) {
                throw new IllegalArgumentException("hex must contain 64 lowercase hexadecimal characters");
            }
        }
    }

    /**
     * Carries one deterministic reason caching is unsafe for a launch.
     *
     * @param detail non-empty warning detail
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Unusable(@NotNull String detail) implements Result {

        /**
         * Validates the warning detail.
         *
         * @throws NullPointerException if {@code detail} is {@code null}
         * @throws IllegalArgumentException if {@code detail} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Unusable {
            Objects.requireNonNull(detail, "detail");
            if (detail.isEmpty()) {
                throw new IllegalArgumentException("detail must not be empty");
            }
        }
    }

    /**
     * Caches the content identity and manifest safety of one unchanged regular class-path file.
     *
     * @param digest lowercase SHA-256 content digest
     * @param manifestClassPath whether the archive has a non-blank manifest {@code Class-Path}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MemoEntry(@NotNull String digest, boolean manifestClassPath) {

        /**
         * Rejects a missing digest before the memo is used.
         *
         * @throws NullPointerException if {@code digest} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MemoEntry {
            Objects.requireNonNull(digest, "digest");
        }
    }

    /**
     * Keys one memoized file digest by all cheap file-change observations.
     *
     * @param path normalized absolute path
     * @param size observed byte size
     * @param modifiedNanos observed modification time in nanoseconds
     * @param fileKey file-system key text or empty text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MemoKey(@NotNull Path path, long size, long modifiedNanos, @NotNull String fileKey) {

        /**
         * Rejects null components before use in the memo.
         *
         * @throws NullPointerException if a reference component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MemoKey {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(fileKey, "fileKey");
        }
    }

    /**
     * Carries a deterministic key rejection through the canonical-text builder.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class KeyFailure extends Exception {

        /**
         * Stable serialization identifier.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates one rejection with its externally visible detail.
         *
         * @param message rejection detail
         */
        private KeyFailure(@NotNull final String message) {
            super(message);
        }
    }

    /**
     * Reports whether one character is lowercase hexadecimal.
     *
     * @param value UTF-16 unit
     * @return {@code true} for {@code 0-9} or {@code a-f}
     */
    private static boolean lowerHex(final int value) {
        return value >= '0' && value <= '9' || value >= 'a' && value <= 'f';
    }
}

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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.process.isolation.IsolationCodes;
import de.splatgames.aether.nodes.process.isolation.internal.host.AotKeys;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Selects whether worker launches use a content-keyed JDK ahead-of-time cache.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=aotCacheSpec :
 * return WorkerSpec.java().classPath(ClassPath.current())
 *         .aotCache(AotCache.managed(cacheDirectory)).build();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * A managed cache computes a SHA-256 key from the selected Java home's normalized path, release-file content and
 * modules image metadata; the complete logical worker command in order; and every normalized class-path entry's kind,
 * size and SHA-256 content digest. The content key protects direct class-path entries against stale code because the
 * JDK does not validate rebuilt jars against an existing cache. An archive with a non-blank manifest
 * {@code Class-Path} attribute launches without AOT options because the JVM may load indirect entries not
 * represented by the key. Jar digests are memoized by path, size, modification time and file key. A jar replaced
 * between key computation and launch,
 * or rewritten with identical size and modification time, remains a file-system time-of-check race.
 *
 * <p>Only regular class-path files without a manifest class path, missing entries, and empty directories are cacheable.
 * A non-empty directory or an archive with a manifest class path records an {@code AN0797} warning and launches without
 * AOT options. A configured debugger also launches without AOT options and without a warning. The first launch for a
 * key trains on its real task; HotSpot may take from hundreds of
 * milliseconds to seconds to assemble the cache after the worker returns. Graceful teardown therefore permits up to
 * 30 seconds. A failed key is tried at most three times per managed instance.
 *
 * <p>Each distinct key creates a {@code <key>.aot} file, commonly about 10 to 25 MB with JDK 25. Files accumulate until
 * the caller removes them. Deleting a stable cache file is safe and causes a later launch to train it again. A launch
 * wrapper can prevent training or the AOT log from being written; those failures disable only the affected key after
 * the bounded retries.
 *
 * <h2>Diagnostics</h2>
 * {@link #warnings()} returns at most 64 deduplicated {@code AN0797} warnings in occurrence order. Cache failures never
 * replace an isolation result because AOT is an optional launch optimization.
 *
 * <h2>Thread safety</h2>
 * Instances are thread-safe. Configuration is immutable; training claims, failed attempts, unusable keys and warning
 * snapshots are guarded by one private lock. File hashing and cache-file I/O do not hold that lock. Managed instances
 * compare by identity because each owns independent in-memory state, while multiple instances may safely share one
 * directory through unique temporary files and atomic publication.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WorkerSpec.Builder#aotCache(AotCache)
 */
public final class AotCache {

    /**
     * Maximum distinct warnings retained by one instance.
     */
    private static final int MAX_WARNINGS = 64;

    /**
     * Maximum bytes read from the per-worker unified-log file.
     */
    private static final int MAX_LOG_BYTES = 65_536;

    /**
     * Maximum UTF-16 units retained from a JVM rejection message.
     */
    private static final int MAX_DETAIL_UNITS = 512;

    /**
     * Matches an error-level unified-log decoration regardless of level padding.
     */
    @NotNull
    private static final Pattern ERROR_LEVEL = Pattern.compile("\\]\\[error\\s*\\]\\[");

    /**
     * Shared disabled cache.
     */
    @NotNull
    private static final AotCache NONE = new AotCache(null);

    /**
     * Normalized managed directory, or {@code null} for the disabled singleton.
     */
    @Nullable
    private final Path directory;

    /**
     * Content-key calculator and bounded jar digest memo.
     */
    @NotNull
    private final AotKeys keys = new AotKeys();

    /**
     * Random source for collision-resistant cross-process temporary names.
     */
    @NotNull
    private final SecureRandom random = new SecureRandom();

    /**
     * Guards all mutable cache coordination state.
     */
    @NotNull
    private final Object lock = new Object();

    /**
     * Keys with one active training claim in this instance.
     */
    @NotNull
    private final Set<String> training = new HashSet<>();

    /**
     * Keys disabled after three failed trainings or JVM rejection.
     */
    @NotNull
    private final Set<String> unusable = new HashSet<>();

    /**
     * Failed training attempts by key.
     */
    @NotNull
    private final Map<String, Integer> failedAttempts = new HashMap<>();

    /**
     * Retained warning values in occurrence order.
     */
    @NotNull
    private final List<Diagnostic> warningValues = new ArrayList<>();

    /**
     * Path-and-detail identities already reported.
     */
    @NotNull
    private final Set<String> warningKeys = new HashSet<>();

    /**
     * Whether cache-directory creation permanently failed for this instance.
     */
    private boolean disabled;

    /**
     * Creates a disabled or managed cache configuration without performing I/O.
     *
     * @param directory normalized managed directory, or {@code null} for none
     */
    private AotCache(@Nullable final Path directory) {
        this.directory = directory;
    }

    /**
     * Returns the shared configuration that never adds AOT launch options.
     *
     * @return shared disabled cache
     */
    @NotNull
    public static AotCache none() {
        return NONE;
    }

    /**
     * Creates an independent managed cache using an operating-system directory.
     *
     * <p>No file-system access occurs until the first cacheable launch is planned. Independent instances may point to
     * the same directory and coordinate publication through unique temporary names and an atomic move.
     *
     * @param directory cache directory on the default file system
     * @return new managed cache with normalized absolute directory
     * @throws NullPointerException if {@code directory} is {@code null}
     * @throws IllegalArgumentException if {@code directory} is not on the default file system
     */
    @NotNull
    @Contract("_ -> new")
    public static AotCache managed(@NotNull final Path directory) {
        Objects.requireNonNull(directory, "directory");
        if (directory.getFileSystem() != FileSystems.getDefault()) {
            throw new IllegalArgumentException("directory must use the default file system");
        }
        return new AotCache(directory.toAbsolutePath().normalize());
    }

    /**
     * Reports whether launches are eligible for managed AOT caching.
     *
     * @return {@code true} for a managed configuration, including one disabled after an I/O failure
     */
    public boolean isManaged() {
        return this.directory != null;
    }

    /**
     * Returns the normalized managed directory.
     *
     * @return normalized absolute directory, or {@code null} for {@link #none()}
     */
    @Nullable
    public Path directory() {
        return this.directory;
    }

    /**
     * Returns an immutable snapshot of bounded cache warnings in occurrence order.
     *
     * @return immutable diagnostic snapshot containing at most 64 {@code AN0797} warnings
     */
    @NotNull
    public DiagnosticList warnings() {
        synchronized (this.lock) {
            return this.warningValues.isEmpty()
                    ? DiagnosticList.empty()
                    : DiagnosticList.of(List.copyOf(this.warningValues));
        }
    }

    /**
     * Plans one worker launch without allowing optional-cache failures to escape.
     *
     * @param spec immutable worker launch specification
     * @return no-cache, use, or training launch session
     * @throws NullPointerException if {@code spec} is {@code null}
     */
    @ApiStatus.Internal
    @NotNull
    public AotSession plan(@NotNull final WorkerSpec spec) {
        Objects.requireNonNull(spec, "spec");
        final Path managedDirectory = this.directory;
        if (managedDirectory == null || spec.debugPort() != 0) {
            return AotSession.none();
        }
        final AotKeys.Result result = this.keys.key(spec);
        if (result instanceof AotKeys.Unusable failure) {
            this.warn(managedDirectory, failure.detail());
            return AotSession.none();
        }
        final String key = ((AotKeys.Key) result).hex();
        final Path finalFile = managedDirectory.resolve(key + ".aot");
        if (nonEmptyRegularFile(finalFile)) {
            synchronized (this.lock) {
                if (this.disabled || this.unusable.contains(key)) {
                    return AotSession.none();
                }
            }
            return AotSession.use(this, key, finalFile);
        }
        synchronized (this.lock) {
            if (this.disabled || this.unusable.contains(key) || this.training.contains(key)) {
                return AotSession.none();
            }
        }
        try {
            Files.createDirectories(managedDirectory);
        } catch (final IOException | SecurityException failure) {
            synchronized (this.lock) {
                this.disabled = true;
            }
            this.warn(managedDirectory, "cannot create the cache directory: " + reason(failure));
            return AotSession.none();
        }
        final boolean publishedWhileCreating = nonEmptyRegularFile(finalFile);
        synchronized (this.lock) {
            if (this.disabled || this.unusable.contains(key) || this.training.contains(key)) {
                return AotSession.none();
            }
            if (publishedWhileCreating) {
                return AotSession.use(this, key, finalFile);
            }
            this.training.add(key);
            final Path temporary = managedDirectory.resolve(
                    key + '.' + randomSuffix(this.random) + ".aot.tmp");
            return AotSession.train(this, key, temporary, finalFile);
        }
    }

    /**
     * Finalizes one training claim, publishing only a non-empty output from a successful process.
     *
     * @param key content-sensitive key
     * @param temporary unique training output
     * @param finalFile stable cache path
     * @param exitCode settled worker exit code, or {@code null} while still running
     */
    void trainingFinished(@NotNull final String key,
            @NotNull final Path temporary,
            @NotNull final Path finalFile,
            @Nullable final Integer exitCode) {
        boolean success = false;
        try {
            if (exitCode != null && exitCode == 0 && nonEmptyRegularFile(temporary)) {
                try {
                    Files.move(
                            temporary,
                            finalFile,
                            StandardCopyOption.ATOMIC_MOVE,
                            StandardCopyOption.REPLACE_EXISTING);
                    success = true;
                } catch (final IOException | SecurityException exception) {
                    if (Files.exists(finalFile)) {
                        deleteQuietly(temporary);
                        success = true;
                    }
                }
            }
        } finally {
            if (!success) {
                deleteQuietly(temporary);
            }
            deleteQuietly(Path.of(temporary.toString() + ".config"));
        }
        boolean report = false;
        int attempts = 0;
        synchronized (this.lock) {
            this.training.remove(key);
            if (success) {
                this.failedAttempts.remove(key);
            } else {
                attempts = this.failedAttempts.getOrDefault(key, 0) + 1;
                this.failedAttempts.put(key, attempts);
                if (attempts >= 3) {
                    this.unusable.add(key);
                    report = true;
                }
            }
        }
        if (report) {
            final String ending = exitCode == null
                    ? "was still running at cleanup"
                    : "exited with code " + exitCode;
            this.warn(finalFile,
                    "training did not produce a cache after 3 attempts; the last training worker " + ending);
        }
    }

    /**
     * Releases a training claim after launch failed before a JVM existed.
     *
     * @param key content-sensitive key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    void trainingAbandoned(@NotNull final String key) {
        synchronized (this.lock) {
            this.training.remove(Objects.requireNonNull(key, "key"));
        }
    }

    /**
     * Inspects one bounded unified-log file and disables a cache rejected by HotSpot.
     *
     * @param key content-sensitive key
     * @param finalFile stable cache path
     * @param workerDirectory private worker directory
     */
    void useFinished(@NotNull final String key,
            @NotNull final Path finalFile,
            @NotNull final Path workerDirectory) {
        final String log = readLog(workerDirectory.resolve("aot.log"));
        if (log == null || !rejected(log) || !Files.exists(finalFile)) {
            return;
        }
        synchronized (this.lock) {
            this.unusable.add(key);
        }
        this.warn(finalFile, "the JVM rejected it: " + firstMessage(log) + "; delete the file to rebuild it");
    }

    /**
     * Returns a bounded summary without exposing mutable coordination state.
     *
     * @return {@code AotCache[none]} or the normalized managed directory
     */
    @NotNull
    @Override
    public String toString() {
        return this.directory == null ? "AotCache[none]" : "AotCache[managed " + this.directory + ']';
    }

    /**
     * Adds one deduplicated bounded warning.
     *
     * @param path cache directory or stable cache file
     * @param detail exact failure detail
     */
    private void warn(@NotNull final Path path, @NotNull final String detail) {
        final String identity = path + "\0" + detail;
        synchronized (this.lock) {
            if (this.warningValues.size() >= MAX_WARNINGS || !this.warningKeys.add(identity)) {
                return;
            }
            this.warningValues.add(Diagnostic.builder(
                    IsolationCodes.AOT_CACHE_UNUSABLE,
                    IsolationCodes.AOT_CACHE_UNUSABLE.template().bind(
                            Arg.path("path", path.toString()),
                            Arg.text("detail", detail))).build());
        }
    }

    /**
     * Reports whether a path is a non-empty regular file without propagating file-system failures.
     *
     * @param path file to inspect
     * @return {@code true} only for a non-empty regular file
     */
    private static boolean nonEmptyRegularFile(@NotNull final Path path) {
        try {
            return Files.isRegularFile(path) && Files.size(path) > 0L;
        } catch (final IOException | SecurityException failure) {
            return false;
        }
    }

    /**
     * Deletes one optional temporary artifact without exposing cleanup failures.
     *
     * @param path path to delete
     */
    private static void deleteQuietly(@NotNull final Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException | SecurityException ignored) {
            // A later training uses a unique name and does not consume a stale temporary file.
        }
    }

    /**
     * Reads at most the bounded unified-log prefix as UTF-8 with replacement.
     *
     * @param log worker-local log path
     * @return decoded prefix, or {@code null} when absent or unreadable
     */
    @Nullable
    private static String readLog(@NotNull final Path log) {
        try (InputStream input = Files.newInputStream(log)) {
            return new String(input.readNBytes(MAX_LOG_BYTES), StandardCharsets.UTF_8);
        } catch (final IOException | SecurityException failure) {
            return null;
        }
    }

    /**
     * Reports whether bounded log text contains evidence that HotSpot rejected the cache.
     *
     * @param log decoded unified-log prefix
     * @return {@code true} for an error-level decoration or explicit rejection message
     */
    private static boolean rejected(@NotNull final String log) {
        return ERROR_LEVEL.matcher(log).find() || log.contains("Unable to use AOT cache");
    }

    /**
     * Extracts the first non-empty unified-log message and bounds it without splitting a surrogate pair.
     *
     * @param log decoded unified-log prefix
     * @return trimmed message of at most 512 UTF-16 units
     */
    @NotNull
    private static String firstMessage(@NotNull final String log) {
        int start = 0;
        while (start <= log.length()) {
            int end = start;
            while (end < log.length() && log.charAt(end) != '\n' && log.charAt(end) != '\r') {
                end++;
            }
            final String line = log.substring(start, end).trim();
            if (!line.isEmpty()) {
                return truncate(stripDecorations(line));
            }
            if (end == log.length()) {
                break;
            }
            if (log.charAt(end) == '\r' && end + 1 < log.length() && log.charAt(end + 1) == '\n') {
                end++;
            }
            start = end + 1;
        }
        return "AOT cache rejection";
    }

    /**
     * Removes leading unified-log bracket decorations from one line.
     *
     * @param line non-empty trimmed log line
     * @return trimmed message text
     */
    @NotNull
    private static String stripDecorations(@NotNull final String line) {
        int index = 0;
        while (index < line.length() && line.charAt(index) == '[') {
            final int close = line.indexOf(']', index + 1);
            if (close < 0) {
                break;
            }
            index = close + 1;
        }
        final String result = line.substring(index).trim();
        return result.isEmpty() ? line : result;
    }

    /**
     * Truncates text at a UTF-16-safe boundary.
     *
     * @param text message text
     * @return original or bounded prefix
     */
    @NotNull
    private static String truncate(@NotNull final String text) {
        if (text.length() <= MAX_DETAIL_UNITS) {
            return text;
        }
        int end = MAX_DETAIL_UNITS;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end);
    }

    /**
     * Generates exactly 16 lowercase hexadecimal digits from a secure random value.
     *
     * @param random cache-owned random source
     * @return 16-digit lowercase suffix
     */
    @NotNull
    private static String randomSuffix(@NotNull final SecureRandom random) {
        final long value = random.nextLong();
        final String raw = Long.toHexString(value);
        return "0".repeat(16 - raw.length()) + raw;
    }

    /**
     * Returns a non-empty failure reason.
     *
     * @param failure failure to summarize
     * @return message or simple type name
     */
    @NotNull
    private static String reason(@NotNull final Throwable failure) {
        final String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }
}

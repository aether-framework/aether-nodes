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

package de.splatgames.aether.nodes.driver.output;

import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.internal.AtomicFiles;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeSet;

/**
 * Reads and writes the versioned directory-output manifest and write-ahead journal.
 *
 * <p>Manifest parsing is lenient about unknown fields and output metadata values but strict about version and every
 * path key: one invalid path invalidates the complete manifest before cleanup can resolve it. Journal parsing ignores
 * malformed or torn lines, including a line with malformed UTF-8, while a read or size failure invalidates the journal.
 * A successful finish replaces it with the valid set of deferred stale paths. The utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OutputManifest {

    /**
     * Relative manifest path below a directory target.
     */
    @NotNull
    static final String MANIFEST_PATH = ".aether-nodes/outputs.json";

    /**
     * Relative write-ahead journal path below a directory target.
     */
    @NotNull
    static final String JOURNAL_PATH = ".aether-nodes/outputs.journal";

    /**
     * Maximum accepted metadata file size in bytes.
     */
    private static final long MAX_BYTES = 67_108_864L;

    /**
     * Prevents construction of the stateless metadata utility.
     */
    private OutputManifest() {
    }

    /**
     * Serializes committed entries in the version-1 deterministic wire format.
     *
     * @param entries committed metadata in natural path order
     * @return compact strict UTF-8 JSON followed by one line feed
     * @throws NullPointerException if {@code entries} or an entry component is {@code null}
     */
    static byte @NotNull [] bytes(@NotNull final SortedMap<OutputPath, Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        final JsonObject.Builder outputs = JsonObject.builder();
        for (final Map.Entry<OutputPath, Entry> item : entries.entrySet()) {
            final Entry entry = item.getValue();
            final JsonObject metadata = JsonObject.builder()
                    .put("job", entry.jobId())
                    .put("digest", entry.digest().toHex())
                    .put("kind", entry.kind().name().toLowerCase(Locale.ROOT))
                    .build();
            outputs.put(item.getKey().value(), metadata);
        }
        final JsonObject document = JsonObject.builder()
                .put("version", 1L)
                .put("outputs", outputs.build())
                .build();
        final byte[] json = Json.writeUtf8(document);
        final byte[] result = java.util.Arrays.copyOf(json, json.length + 1);
        result[result.length - 1] = '\n';
        return result;
    }

    /**
     * Reads valid output keys from a complete manifest.
     *
     * @param file manifest path
     * @return absent, valid, or invalid load result
     */
    @NotNull
    static Load readManifest(@NotNull final Path file) {
        try {
            if (Files.size(file) > MAX_BYTES) {
                return Load.invalid(true);
            }
            return parseManifest(Files.readAllBytes(file));
        } catch (final NoSuchFileException _) {
            return Load.valid(List.of(), false);
        } catch (final IOException | SecurityException _) {
            return Load.invalid(true);
        }
    }

    /**
     * Parses complete manifest bytes without file-system access.
     *
     * @param bytes candidate UTF-8 manifest bytes
     * @return valid or invalid present-file load
     */
    @NotNull
    static Load parseManifest(@NotNull final byte @NotNull [] bytes) {
        final JsonParseResult parsed = Json.readUtf8(bytes, JsonLimits.defaults());
        if (!(parsed.value() instanceof JsonObject root)) {
            return Load.invalid(true);
        }
        final JsonValue version = root.find("version");
        final JsonValue outputs = root.find("outputs");
        if (!(version instanceof JsonNumber number) || !number.lexeme().equals("1")
                || !(outputs instanceof JsonObject object)) {
            return Load.invalid(true);
        }
        final TreeSet<OutputPath> paths = new TreeSet<>();
        for (final String name : object.members().keySet()) {
            try {
                paths.add(OutputPath.of(name));
            } catch (final IllegalArgumentException | NullPointerException _) {
                return Load.invalid(true);
            }
        }
        return Load.valid(paths, true);
    }

    /**
     * Appends one JSON-string path line before an output is moved into place.
     *
     * @param file journal path
     * @param path output path about to be published
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if parent creation or append fails
     */
    static void appendJournal(@NotNull final Path file, @NotNull final OutputPath path) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(path, "path");
        Files.createDirectories(file.getParent());
        final byte[] value = (Json.write(new JsonString(path.value())) + '\n').getBytes(StandardCharsets.UTF_8);
        Files.write(file, value, StandardOpenOption.CREATE, StandardOpenOption.APPEND, StandardOpenOption.WRITE);
    }

    /**
     * Atomically replaces the journal with paths whose stale cleanup must be retried.
     *
     * <p>An empty collection removes the journal. Non-empty paths are sorted before writing so a recovery attempt is
     * deterministic even when the caller collected them from a set with another iteration order.
     *
     * @param file journal path
     * @param paths stale paths to retain
     * @throws NullPointerException if an argument or path is {@code null}
     * @throws IOException if replacement or deletion fails
     */
    static void replaceJournal(@NotNull final Path file,
            @NotNull final Collection<OutputPath> paths) throws IOException {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(paths, "paths");
        final TreeSet<OutputPath> ordered = new TreeSet<>(paths);
        if (ordered.isEmpty()) {
            Files.deleteIfExists(file);
            return;
        }
        Files.createDirectories(file.getParent());
        final AtomicFiles.TempOutput tempOutput = AtomicFiles.createTemp(file.getParent());
        final Path temp = tempOutput.path();
        try {
            try (java.io.OutputStream stream = tempOutput.stream()) {
                for (final OutputPath path : ordered) {
                    stream.write((Json.write(new JsonString(path.value())) + '\n').getBytes(StandardCharsets.UTF_8));
                }
            }
            AtomicFiles.move(temp, file);
        } catch (final IOException | SecurityException failure) {
            AtomicFiles.deleteBestEffort(temp);
            throw failure;
        }
    }

    /**
     * Reads valid path strings from complete journal lines and ignores malformed or torn lines.
     *
     * @param file journal path
     * @return absent, valid, or unreadable load result
     */
    @NotNull
    static Load readJournal(@NotNull final Path file) {
        try {
            if (Files.size(file) > MAX_BYTES) {
                return Load.invalid(true);
            }
            return parseJournal(Files.readAllBytes(file));
        } catch (final NoSuchFileException _) {
            return Load.valid(List.of(), false);
        } catch (final IOException | SecurityException _) {
            return Load.invalid(true);
        }
    }

    /**
     * Parses complete journal bytes without file-system access.
     *
     * <p>Each physical line is decoded independently because a crash may tear a final multi-byte UTF-8 sequence. A
     * malformed line therefore cannot discard the completed entries before it.
     *
     * @param bytes candidate UTF-8 journal bytes
     * @return valid present-file load with every complete valid path
     */
    @NotNull
    static Load parseJournal(@NotNull final byte @NotNull [] bytes) {
        final TreeSet<OutputPath> paths = new TreeSet<>();
        int start = 0;
        for (int index = 0; index <= bytes.length; index++) {
            final boolean end = index == bytes.length;
            final byte character = end ? 0 : bytes[index];
            if (end || character == '\n' || character == '\r') {
                if (index > start) {
                    addJournalBytes(bytes, start, index - start, paths);
                }
                if (!end && character == '\r' && index + 1 < bytes.length && bytes[index + 1] == '\n') {
                    index++;
                }
                start = index + 1;
            }
        }
        return Load.valid(paths, true);
    }

    /**
     * Decodes and adds one complete physical journal line.
     *
     * @param bytes complete journal bytes
     * @param offset first byte of the line
     * @param length number of bytes in the line
     * @param paths accepted path destination
     */
    private static void addJournalBytes(@NotNull final byte @NotNull [] bytes,
            final int offset,
            final int length,
            @NotNull final Collection<OutputPath> paths) {
        try {
            addJournalLine(decodeUtf8(bytes, offset, length), paths);
        } catch (final CharacterCodingException _) {
            // A crash may tear a multi-byte character in one final line.
        }
    }

    /**
     * Strictly decodes one complete UTF-8 journal line.
     *
     * @param bytes journal bytes
     * @param offset first byte of the line
     * @param length number of bytes in the line
     * @return decoded text
     * @throws CharacterCodingException if the line is malformed
     */
    @NotNull
    private static String decodeUtf8(@NotNull final byte @NotNull [] bytes,
            final int offset,
            final int length) throws CharacterCodingException {
        return StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, offset, length))
                .toString();
    }

    /**
     * Adds one valid JSON-string output path and ignores every malformed line.
     *
     * @param line one physical journal line
     * @param paths accepted path destination
     */
    private static void addJournalLine(@NotNull final String line,
            @NotNull final Collection<OutputPath> paths) {
        final JsonParseResult parsed = Json.read(line);
        if (parsed.value() instanceof JsonString string) {
            try {
                paths.add(OutputPath.of(string.value()));
            } catch (final IllegalArgumentException | NullPointerException _) {
                // Torn or tampered journal lines are ignored independently.
            }
        }
    }

    /**
     * Stores committed metadata for one path.
     *
     * @param jobId committing job id
     * @param digest content digest
     * @param kind effective output kind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Entry(@NotNull String jobId,
            @NotNull Digest digest,
            @NotNull OutputKind kind) {

        /**
         * Rejects null metadata components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Entry {
            Objects.requireNonNull(jobId, "jobId");
            Objects.requireNonNull(digest, "digest");
            Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * Represents one metadata read without throwing malformed content.
     *
     * @param paths valid output paths, empty after invalid input
     * @param existed whether the file existed or a non-missing read failed
     * @param invalid whether the file was unreadable, oversized, or malformed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Load(@NotNull List<OutputPath> paths,
            boolean existed,
            boolean invalid) {

        /**
         * Copies accepted paths into sorted immutable order.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Load {
            paths = List.copyOf(new TreeSet<>(paths));
        }

        /**
         * Creates a valid absent or present load.
         *
         * @param paths accepted paths
         * @param existed whether the metadata file existed
         * @return valid load
         */
        @NotNull
        static Load valid(@NotNull final Collection<OutputPath> paths, final boolean existed) {
            return new Load(new ArrayList<>(paths), existed, false);
        }

        /**
         * Creates an invalid load with no trusted paths.
         *
         * @param existed whether the file existed or its metadata read failed
         * @return invalid load
         */
        @NotNull
        static Load invalid(final boolean existed) {
            return new Load(List.of(), existed, true);
        }
    }
}

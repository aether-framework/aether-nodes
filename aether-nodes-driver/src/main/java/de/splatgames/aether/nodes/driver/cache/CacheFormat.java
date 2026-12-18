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

package de.splatgames.aether.nodes.driver.cache;

import de.splatgames.aether.nodes.driver.output.OutputKind;
import de.splatgames.aether.nodes.driver.output.OutputPath;
import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonLimits;
import de.splatgames.aether.nodes.json.JsonNull;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * Defines the cache's file layout, action-entry line, and result-manifest JSON format.
 *
 * <p>Keeping classification and codecs together lets lookup, trimming, and fuzz tests apply identical strict rules. The
 * utility is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CacheFormat {

    /**
     * Versioned content directory below a cache root.
     */
    @NotNull
    static final String VERSION_DIRECTORY = "v1";

    /**
     * Human-readable cache marker file.
     */
    @NotNull
    static final String README = "README";

    /**
     * Cross-process trim timestamp file.
     */
    @NotNull
    static final String TRIM_FILE = "trim.txt";

    /**
     * Cross-process trim lock file.
     */
    @NotNull
    static final String LOCK_FILE = "lock";

    /**
     * Maximum accepted action-entry line length.
     */
    static final int MAX_ACTION_LINE_BYTES = 256;

    /**
     * Maximum accepted result-manifest byte length.
     */
    static final long MAX_MANIFEST_BYTES = 67_108_864L;

    /**
     * Largest byte array supported by {@link java.nio.file.Files#readAllBytes(Path)}.
     */
    static final long MAX_BLOB_BYTES = Integer.MAX_VALUE - 8L;

    /**
     * Lower-case hexadecimal digest text length.
     */
    private static final int HEX_LENGTH = 64;

    /**
     * Temporary file name prefix shared with the atomic-file utility.
     */
    @NotNull
    private static final String TEMP_PREFIX = ".aether-nodes-";

    /**
     * Temporary file name suffix shared with the atomic-file utility.
     */
    @NotNull
    private static final String TEMP_SUFFIX = ".tmp";

    /**
     * Prevents construction of the stateless format utility.
     */
    private CacheFormat() {
    }

    /**
     * Returns the digest fan-out directory below a cache root.
     *
     * @param root cache root
     * @param hex 64-character digest text
     * @return {@code root/v1/<first-two-hex>}
     * @throws NullPointerException if an argument is {@code null}
     * @throws IndexOutOfBoundsException if {@code hex} has fewer than two characters
     */
    @NotNull
    static Path fanOutDirectory(@NotNull final Path root, @NotNull final String hex) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(hex, "hex");
        return root.resolve(VERSION_DIRECTORY).resolve(hex.substring(0, 2));
    }

    /**
     * Returns the action-entry path for one action key.
     *
     * @param root cache root
     * @param key action key
     * @return fan-out path ending in {@code -a}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Path actionFile(@NotNull final Path root, @NotNull final ActionKey key) {
        Objects.requireNonNull(key, "key");
        final String hex = key.digest().toHex();
        return fanOutDirectory(root, hex).resolve(hex + "-a");
    }

    /**
     * Returns the content-blob path for one digest.
     *
     * @param root cache root
     * @param digest blob digest
     * @return fan-out path ending in {@code -d}
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Path blobFile(@NotNull final Path root, @NotNull final Digest digest) {
        Objects.requireNonNull(digest, "digest");
        final String hex = digest.toHex();
        return fanOutDirectory(root, hex).resolve(hex + "-d");
    }

    /**
     * Classifies one file name in a cache root or fan-out directory.
     *
     * @param fileName final path component without a directory
     * @return strict action, blob, temporary, or other classification
     * @throws NullPointerException if {@code fileName} is {@code null}
     */
    @NotNull
    static Kind classify(@NotNull final String fileName) {
        Objects.requireNonNull(fileName, "fileName");
        if (fileName.length() == HEX_LENGTH + 2
                && fileName.charAt(HEX_LENGTH) == '-'
                && lowerHex(fileName, 0, HEX_LENGTH)) {
            if (fileName.charAt(HEX_LENGTH + 1) == 'a') {
                return Kind.ACTION;
            }
            if (fileName.charAt(HEX_LENGTH + 1) == 'd') {
                return Kind.BLOB;
            }
        }
        final int randomStart = TEMP_PREFIX.length();
        final int randomEnd = randomStart + 16;
        if (fileName.length() == randomEnd + TEMP_SUFFIX.length()
                && fileName.startsWith(TEMP_PREFIX)
                && lowerHex(fileName, randomStart, randomEnd)
                && fileName.endsWith(TEMP_SUFFIX)) {
            return Kind.TEMPORARY;
        }
        return Kind.OTHER;
    }

    /**
     * Encodes one version-1 action entry as strict US-ASCII.
     *
     * @param key action key named by the entry file
     * @param manifest result-manifest blob digest
     * @param size result-manifest byte size
     * @param epochNanos cache-write instant as non-negative epoch nanoseconds
     * @return single line ending in {@code '\n'}
     * @throws NullPointerException if {@code key} or {@code manifest} is {@code null}
     * @throws IllegalArgumentException if {@code size} or {@code epochNanos} is negative
     */
    static byte @NotNull [] actionLine(@NotNull final ActionKey key,
            @NotNull final Digest manifest,
            final long size,
            final long epochNanos) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(manifest, "manifest");
        if (size < 0L) {
            throw new IllegalArgumentException("size must not be negative: " + size);
        }
        if (epochNanos < 0L) {
            throw new IllegalArgumentException("epochNanos must not be negative: " + epochNanos);
        }
        final String line = "v1 " + key.digest().toHex() + ' ' + manifest.toHex() + ' '
                + size + ' ' + epochNanos + '\n';
        return line.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * Parses a strict version-1 action-entry line.
     *
     * <p>Every malformed byte sequence returns {@code null}; input content never causes an exception.
     *
     * @param bytes candidate complete line
     * @return parsed fields, or {@code null} when malformed
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @Nullable
    static ActionLine parseActionLine(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0 || bytes.length > MAX_ACTION_LINE_BYTES || bytes[bytes.length - 1] != '\n') {
            return null;
        }
        if (bytes.length > 1 && (bytes[bytes.length - 2] == '\r' || bytes[bytes.length - 2] == '\n')) {
            return null;
        }
        final String line = new String(bytes, 0, bytes.length - 1, StandardCharsets.US_ASCII);
        final String[] fields = line.split(" ", -1);
        if (fields.length != 5 || !fields[0].equals("v1")) {
            return null;
        }
        for (final String field : fields) {
            if (field.isEmpty()) {
                return null;
            }
        }
        try {
            final Digest action = Digest.parseHex(fields[1]);
            final Digest manifest = Digest.parseHex(fields[2]);
            final Long size = parseNonNegativeLong(fields[3]);
            final Long nanos = parseNonNegativeLong(fields[4]);
            if (size == null || nanos == null || size > MAX_MANIFEST_BYTES) {
                return null;
            }
            return new ActionLine(action, manifest, size, nanos);
        } catch (final IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * Serializes one cache entry and its exact stored-blob sizes as deterministic JSON.
     *
     * @param entry immutable entry metadata
     * @param sizes size of every referenced blob
     * @return compact strict UTF-8 JSON followed by one line feed
     * @throws NullPointerException if an argument or size value is {@code null}
     * @throws IllegalArgumentException if size keys differ from referenced blobs or a size is invalid
     */
    static byte @NotNull [] manifestBytes(@NotNull final CacheEntry entry,
            @NotNull final SortedMap<Digest, Long> sizes) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(sizes, "sizes");
        if (!entry.blobDigests().equals(sizes.keySet())) {
            throw new IllegalArgumentException("blob sizes do not match entry digests");
        }
        final JsonObject.Builder outputs = JsonObject.builder();
        for (final Map.Entry<OutputPath, Digest> output : entry.outputs().entrySet()) {
            outputs.put(output.getKey().value(), output.getValue().toHex());
        }
        final JsonObject.Builder artifacts = JsonObject.builder();
        for (final Map.Entry<OutputPath, OutputKind> artifact : entry.artifacts().entrySet()) {
            artifacts.put(artifact.getKey().value(), artifact.getValue().name().toLowerCase(Locale.ROOT));
        }
        final JsonObject.Builder exports = JsonObject.builder();
        for (final Map.Entry<String, Digest> export : entry.exportDigests().entrySet()) {
            exports.put(export.getKey(), export.getValue().toHex());
        }
        final JsonObject.Builder files = JsonObject.builder();
        for (final Map.Entry<String, Digest> file : entry.recordedFiles().entrySet()) {
            files.put(file.getKey(), file.getValue().toHex());
        }
        final JsonObject.Builder environment = JsonObject.builder();
        for (final Map.Entry<String, String> variable : entry.recordedEnvironment().entrySet()) {
            final JsonValue value = variable.getValue() == null
                    ? JsonNull.INSTANCE : new JsonString(variable.getValue());
            environment.put(variable.getKey(), value);
        }
        final JsonObject.Builder blobs = JsonObject.builder();
        for (final Map.Entry<Digest, Long> blob : sizes.entrySet()) {
            final Long size = Objects.requireNonNull(blob.getValue(), "sizes value");
            if (size < 0L || size > MAX_BLOB_BYTES) {
                throw new IllegalArgumentException("blob size is outside the supported range: " + size);
            }
            blobs.put(blob.getKey().toHex(), size);
        }
        final JsonValue interfaceValue = entry.interfaceDigest() == null
                ? JsonNull.INSTANCE : new JsonString(entry.interfaceDigest().toHex());
        final JsonObject document = JsonObject.builder()
                .put("version", 1L)
                .put("outputs", outputs.build())
                .put("artifacts", artifacts.build())
                .put("interface", interfaceValue)
                .put("exports", exports.build())
                .put("diagnostics", entry.diagnosticsDigest().toHex())
                .put("files", files.build())
                .put("environment", environment.build())
                .put("blobs", blobs.build())
                .build();
        final byte[] json = Json.writeUtf8(document);
        final byte[] result = Arrays.copyOf(json, json.length + 1);
        result[result.length - 1] = '\n';
        return result;
    }

    /**
     * Rejects a manifest above a caller-supplied byte limit.
     *
     * @param manifest serialized manifest bytes
     * @param limit non-negative maximum byte length
     * @throws NullPointerException if {@code manifest} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative or the manifest exceeds it
     */
    static void requireManifestSize(@NotNull final byte @NotNull [] manifest, final long limit) {
        Objects.requireNonNull(manifest, "manifest");
        if (limit < 0L) {
            throw new IllegalArgumentException("manifest limit must not be negative: " + limit);
        }
        if (manifest.length > limit) {
            throw new IllegalArgumentException("result manifest exceeds " + limit + " bytes");
        }
    }

    /**
     * Parses strict result-manifest bytes while ignoring unknown members.
     *
     * <p>Every malformed byte sequence returns {@code null}; input content never causes an exception.
     *
     * @param bytes candidate compact JSON plus one line feed
     * @return rebuilt entry and immutable natural-order size map, or {@code null} when malformed
     * @throws NullPointerException if {@code bytes} is {@code null}
     */
    @Nullable
    static ParsedManifest parseManifest(@NotNull final byte @NotNull [] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0 || bytes.length > MAX_MANIFEST_BYTES || bytes[bytes.length - 1] != '\n') {
            return null;
        }
        try {
            final byte[] json = Arrays.copyOf(bytes, bytes.length - 1);
            final JsonParseResult parsed = Json.readUtf8(json, JsonLimits.defaults());
            if (!(parsed.value() instanceof JsonObject root)) {
                return null;
            }
            final JsonValue version = root.find("version");
            final JsonValue outputsValue = root.find("outputs");
            final JsonValue artifactsValue = root.find("artifacts");
            final JsonValue interfaceValue = root.find("interface");
            final JsonValue exportsValue = root.find("exports");
            final JsonValue diagnosticsValue = root.find("diagnostics");
            final JsonValue filesValue = root.find("files");
            final JsonValue environmentValue = root.find("environment");
            final JsonValue blobsValue = root.find("blobs");
            if (!(version instanceof JsonNumber number) || !number.lexeme().equals("1")
                    || !(outputsValue instanceof JsonObject outputs)
                    || !(artifactsValue instanceof JsonObject artifacts)
                    || interfaceValue == null
                    || !(exportsValue instanceof JsonObject exports)
                    || !(diagnosticsValue instanceof JsonString diagnostics)
                    || !(filesValue instanceof JsonObject files)
                    || !(environmentValue instanceof JsonObject environment)
                    || !(blobsValue instanceof JsonObject blobs)) {
                return null;
            }
            final CacheEntry.Builder builder = CacheEntry.builder();
            if (!parseOutputs(outputs, builder)
                    || !parseArtifacts(artifacts, builder)
                    || !parseInterface(interfaceValue, builder)
                    || !parseDigestMap(exports, "export", builder, DigestMapKind.EXPORT)
                    || !parseDigest(diagnostics.value(), builder)
                    || !parseDigestMap(files, "name", builder, DigestMapKind.FILE)
                    || !parseEnvironment(environment, builder)) {
                return null;
            }
            final SortedMap<Digest, Long> sizes = parseSizes(blobs);
            if (sizes == null) {
                return null;
            }
            final CacheEntry entry = builder.build();
            if (!entry.blobDigests().equals(sizes.keySet())) {
                return null;
            }
            return new ParsedManifest(entry, Collections.unmodifiableSortedMap(sizes));
        } catch (final IllegalArgumentException | IllegalStateException _) {
            return null;
        }
    }

    /**
     * Parses output path-to-digest members into a builder.
     *
     * @param object output object
     * @param builder destination builder
     * @return whether every member is valid
     */
    private static boolean parseOutputs(@NotNull final JsonObject object, @NotNull final CacheEntry.Builder builder) {
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (!(member.getValue() instanceof JsonString text)) {
                return false;
            }
            builder.output(OutputPath.of(member.getKey()), Digest.parseHex(text.value()));
        }
        return true;
    }

    /**
     * Parses artifact path-to-kind members into a builder.
     *
     * @param object artifact object
     * @param builder destination builder
     * @return whether every member is valid
     */
    private static boolean parseArtifacts(@NotNull final JsonObject object, @NotNull final CacheEntry.Builder builder) {
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (!(member.getValue() instanceof JsonString text)) {
                return false;
            }
            final OutputKind kind = parseKind(text.value());
            if (kind == null) {
                return false;
            }
            builder.artifact(OutputPath.of(member.getKey()), kind);
        }
        return true;
    }

    /**
     * Parses a nullable interface digest.
     *
     * @param value string digest or JSON null
     * @param builder destination builder
     * @return whether the value is valid
     */
    private static boolean parseInterface(@NotNull final JsonValue value, @NotNull final CacheEntry.Builder builder) {
        if (value == JsonNull.INSTANCE) {
            builder.interfaceDigest(null);
            return true;
        }
        if (value instanceof JsonString text) {
            builder.interfaceDigest(Digest.parseHex(text.value()));
            return true;
        }
        return false;
    }

    /**
     * Parses the required diagnostics digest.
     *
     * @param text digest text
     * @param builder destination builder
     * @return always {@code true} after a successful parse
     */
    private static boolean parseDigest(@NotNull final String text, @NotNull final CacheEntry.Builder builder) {
        builder.diagnosticsDigest(Digest.parseHex(text));
        return true;
    }

    /**
     * Parses an export or recorded-file digest object.
     *
     * @param object source object
     * @param name parameter name used for empty-key validation
     * @param builder destination builder
     * @param kind destination map selector
     * @return whether every value has the required JSON type
     */
    private static boolean parseDigestMap(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final CacheEntry.Builder builder,
            @NotNull final DigestMapKind kind) {
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (member.getKey().isEmpty() || !(member.getValue() instanceof JsonString text)) {
                return false;
            }
            final Digest digest = Digest.parseHex(text.value());
            if (kind == DigestMapKind.EXPORT) {
                builder.exportDigest(member.getKey(), digest);
            } else {
                builder.recordedFile(member.getKey(), digest);
            }
        }
        return true;
    }

    /**
     * Parses environment strings and explicit absent values.
     *
     * @param object source object
     * @param builder destination builder
     * @return whether every name and value is valid
     */
    private static boolean parseEnvironment(@NotNull final JsonObject object,
            @NotNull final CacheEntry.Builder builder) {
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (member.getKey().isEmpty()) {
                return false;
            }
            if (member.getValue() == JsonNull.INSTANCE) {
                builder.recordedEnvironment(member.getKey(), null);
            } else if (member.getValue() instanceof JsonString text) {
                builder.recordedEnvironment(member.getKey(), text.value());
            } else {
                return false;
            }
        }
        return true;
    }

    /**
     * Parses blob digest-to-size members.
     *
     * @param object source object
     * @return natural-order size map, or {@code null} when malformed
     */
    @Nullable
    private static SortedMap<Digest, Long> parseSizes(@NotNull final JsonObject object) {
        final SortedMap<Digest, Long> sizes = new TreeMap<>();
        for (final Map.Entry<String, JsonValue> member : object.members().entrySet()) {
            if (!(member.getValue() instanceof JsonNumber number)) {
                return null;
            }
            final Long size = parseNonNegativeLong(number.lexeme());
            if (size == null || size > MAX_BLOB_BYTES) {
                return null;
            }
            sizes.put(Digest.parseHex(member.getKey()), size);
        }
        return sizes;
    }

    /**
     * Resolves an exact lower-case output-kind wire name.
     *
     * @param text candidate wire name
     * @return matching kind, or {@code null}
     */
    @Nullable
    private static OutputKind parseKind(@NotNull final String text) {
        for (final OutputKind kind : OutputKind.values()) {
            if (kind.name().toLowerCase(Locale.ROOT).equals(text)) {
                return kind;
            }
        }
        return null;
    }

    /**
     * Parses the canonical decimal form of a non-negative long.
     *
     * @param text candidate decimal text
     * @return parsed value, or {@code null} when non-canonical or outside range
     */
    @Nullable
    private static Long parseNonNegativeLong(@NotNull final String text) {
        if (text.isEmpty() || text.length() > 19 || text.length() > 1 && text.charAt(0) == '0') {
            return null;
        }
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (character < '0' || character > '9') {
                return null;
            }
        }
        try {
            final long value = Long.parseLong(text);
            return value < 0L ? null : value;
        } catch (final NumberFormatException _) {
            return null;
        }
    }

    /**
     * Reports whether a text range consists only of lower-case hexadecimal digits.
     *
     * @param text source text
     * @param start inclusive start
     * @param end exclusive end
     * @return whether every character is in {@code 0-9a-f}
     */
    private static boolean lowerHex(@NotNull final String text, final int start, final int end) {
        for (int index = start; index < end; index++) {
            final char character = text.charAt(index);
            if (!(character >= '0' && character <= '9' || character >= 'a' && character <= 'f')) {
                return false;
            }
        }
        return true;
    }

    /**
     * Classifies files that the cache owns or must leave untouched.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * A strict action-entry file.
         */
        ACTION,
        /**
         * A strict content-blob file.
         */
        BLOB,
        /**
         * A strict shared atomic temporary file.
         */
        TEMPORARY,
        /**
         * Any name outside the owned layout.
         */
        OTHER
    }

    /**
     * Holds fields parsed from one strict action-entry line.
     *
     * @param action action digest named by the entry
     * @param manifest result-manifest digest
     * @param size result-manifest byte size
     * @param epochNanos recorded cache-write epoch nanoseconds
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ActionLine(@NotNull Digest action, @NotNull Digest manifest, long size, long epochNanos) {
    }

    /**
     * Holds one rebuilt entry and the exact sizes of its stored blobs.
     *
     * @param entry rebuilt immutable entry
     * @param sizes immutable natural-order blob sizes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ParsedManifest(@NotNull CacheEntry entry, @NotNull SortedMap<Digest, Long> sizes) {
    }

    /**
     * Selects one destination for a parsed string-to-digest object.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum DigestMapKind {
        /**
         * Per-export fingerprint map.
         */
        EXPORT,
        /**
         * Recorded-file fingerprint map.
         */
        FILE
    }
}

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

package de.splatgames.aether.nodes.jvm.output;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * Describes deterministic jar timestamps, compression, manifest attributes, and additional resources.
 *
 * <h2>Usage</h2>
 * <p>A specification can add manifest attributes and resources before classes are written:
 * <!-- @formatter:off -->
 * {@snippet lang=java id=jarSpecManifest :
 * final JarSpec spec = JarSpec.reproducible()
 *         .withManifestAttribute("Main-Class", "example.Hello")
 *         .withResource("banner.txt", new byte[]{'H', 'i'});
 * final Path jar = directory.resolve("application.jar");
 * try (ClassOutput output = ClassOutput.jar(jar, spec)) {
 *     output.write(JvmEmitter.defaults()
 *             .emit(ClassDesc.of("example.Hello"), classBuilder -> { })
 *             .emittedOrThrow());
 * }
 * try (JarFile archive = new JarFile(jar.toFile())) {
 *     return archive.getManifest().getMainAttributes().getValue("Main-Class");
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Timestamps</h2>
 * <p>{@link #reproducible()} uses {@code 1980-01-01T00:00:02Z}. Requested timestamps are clamped to the supported 1980
 * through 2099 range, floored to an even epoch second, and stripped of nanoseconds. No environment variable or system
 * property is read; callers that honor {@code SOURCE_DATE_EPOCH} pass its value to {@link #withTimestamp(Instant)}.
 *
 * <h2>Manifest and resources</h2>
 * <p>{@code Manifest-Version: 1.0} is generated first and cannot be configured. Additional attribute names contain one
 * through 70 ASCII letters, digits, underscores, or hyphens and begin with a letter or digit. Values contain at most
 * 65,535 UTF-16 units and no CR, LF, NUL, or unpaired surrogate. Attribute order is insertion order; replacing a name
 * ignoring case retains its first spelling and position.
 *
 * <p>Resources use forward-slash relative paths of at most 4,096 UTF-16 units. They cannot collide by
 * Unicode-normalized simple letter case, make a file into a directory, or replace the generated manifest. Resource
 * paths are emitted in
 * natural {@link String} order. {@link #withResource(String, byte[])} copies every retained resource and revalidates
 * every retained path, taking time linear in their number and total copied size. Building a specification through
 * successive resource calls therefore has quadratic aggregate work in the number of retained resources.
 *
 * <h2>Thread safety</h2>
 * <p>Instances are immutable and safe to share between threads. Byte arrays are copied on input and output. Equality is
 * structural and attribute-order-sensitive; the deterministic hash is cached at construction.
 *
 * <p>Timestamp, compression, and manifest validation intentionally mirror
 * {@code de.splatgames.aether.nodes.driver.output.JarOptions}; the copies remain separate because the JVM module cannot
 * depend on the driver module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ClassOutput#jar(java.nio.file.Path, JarSpec)
 * @see java.util.jar.Manifest
 */
public final class JarSpec {

    /**
     * Earliest normalized ZIP timestamp, 1980-01-01T00:00:02Z.
     */
    @NotNull
    public static final Instant MIN_TIMESTAMP = Instant.ofEpochSecond(315_532_802L);

    /**
     * Latest normalized reproducible timestamp, 2099-12-31T23:59:58Z.
     */
    @NotNull
    public static final Instant MAX_TIMESTAMP = Instant.ofEpochSecond(4_102_444_798L);

    /**
     * Timestamp used by {@link #reproducible()}.
     */
    @NotNull
    public static final Instant DEFAULT_TIMESTAMP = MIN_TIMESTAMP;

    /**
     * Shared empty default because immutable values may be reused safely.
     */
    @NotNull
    private static final JarSpec REPRODUCIBLE =
            new JarSpec(DEFAULT_TIMESTAMP, true, new LinkedHashMap<>(), new TreeMap<>());

    /**
     * Normalized even-second UTC instant.
     */
    @NotNull
    private final Instant timestamp;

    /**
     * Whether entries use ZIP DEFLATED rather than STORED.
     */
    private final boolean compressed;

    /**
     * Owned manifest attributes in stable first-insertion order.
     */
    @NotNull
    private final LinkedHashMap<String, String> ownedAttributes;

    /**
     * Stable unmodifiable sequenced attribute view.
     */
    @NotNull
    private final SequencedMap<String, String> manifestAttributes;

    /**
     * Owned resources in natural path order with owned byte arrays.
     */
    @NotNull
    private final TreeMap<String, byte[]> resources;

    /**
     * Stable natural-order resource paths.
     */
    @NotNull
    private final @Unmodifiable List<String> resourcePaths;

    /**
     * Cached deterministic structural hash.
     */
    private final int hashCode;

    /**
     * Stores one immutable normalized specification and owns every collection and array.
     *
     * @param timestamp normalized timestamp
     * @param compressed whether entries are deflated
     * @param attributes insertion-ordered attributes
     * @param resources naturally ordered resources
     * @throws NullPointerException if an argument is {@code null}
     */
    private JarSpec(@NotNull final Instant timestamp,
            final boolean compressed,
            @NotNull final Map<String, String> attributes,
            @NotNull final Map<String, byte[]> resources) {
        this.timestamp = Objects.requireNonNull(timestamp, "timestamp");
        this.compressed = compressed;
        this.ownedAttributes = new LinkedHashMap<>(Objects.requireNonNull(attributes, "attributes"));
        this.manifestAttributes = Collections.unmodifiableSequencedMap(this.ownedAttributes);
        this.resources = copyResources(Objects.requireNonNull(resources, "resources"));
        this.resourcePaths = List.copyOf(this.resources.keySet());
        this.hashCode = computeHash();
    }

    /**
     * Creates the standard deterministic jar specification.
     *
     * <p>The result uses {@link #DEFAULT_TIMESTAMP}, DEFLATED entries, no additional manifest attributes, and no
     * resources. The method reads no environment or process state and may return a shared immutable instance.
     *
     * @return standard reproducible specification
     */
    @NotNull
    @Contract(pure = true)
    public static JarSpec reproducible() {
        return REPRODUCIBLE;
    }

    /**
     * Returns a copy with a clamped, even-second timestamp.
     *
     * <p>Nanoseconds are discarded by flooring the instant's epoch second. Values below {@link #MIN_TIMESTAMP} or above
     * {@link #MAX_TIMESTAMP} are clamped before the even-second floor is applied.
     *
     * @param instant requested instant
     * @return independent immutable specification
     * @throws NullPointerException if {@code instant} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JarSpec withTimestamp(@NotNull final Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return new JarSpec(normalize(instant.getEpochSecond()), this.compressed,
                this.ownedAttributes, this.resources);
    }

    /**
     * Returns a copy with one validated main-manifest attribute added or replaced ignoring case.
     *
     * <p>A replacement retains the first spelling and insertion position. {@code Manifest-Version} in any letter case
     * is reserved because the jar writer generates it automatically.
     *
     * @param name manifest attribute name other than {@code Manifest-Version}
     * @param value manifest attribute value
     * @return independent immutable specification
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the name or value violates the manifest grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public JarSpec withManifestAttribute(@NotNull final String name, @NotNull final String value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        requireAttributeName(name);
        requireAttributeValue(value);
        if (name.equalsIgnoreCase("Manifest-Version")) {
            throw new IllegalArgumentException("Manifest-Version is written automatically");
        }
        final LinkedHashMap<String, String> attributes = new LinkedHashMap<>(this.ownedAttributes);
        String existing = null;
        for (final String candidate : attributes.keySet()) {
            if (candidate.equalsIgnoreCase(name)) {
                existing = candidate;
                break;
            }
        }
        attributes.put(existing == null ? name : existing, value);
        return new JarSpec(this.timestamp, this.compressed, attributes, this.resources);
    }

    /**
     * Returns a copy choosing ZIP DEFLATED or STORED entries.
     *
     * @param deflate whether compression is enabled
     * @return independent immutable specification
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JarSpec withCompression(final boolean deflate) {
        return new JarSpec(this.timestamp, deflate, this.ownedAttributes, this.resources);
    }

    /**
     * Returns a copy with one validated resource added or replaced by exact path.
     *
     * <p>Every call revalidates the complete resource set for normalized letter-case and file/directory conflicts and
     * copies every retained resource into the independent result. Replacing an exactly equal path retains one entry.
     * The supplied bytes are copied before the method returns. Repeated calls have quadratic aggregate resource work.
     *
     * @param path portable forward-slash relative resource path
     * @param bytes complete resource bytes
     * @return independent immutable specification
     * @throws NullPointerException if {@code path} or {@code bytes} is {@code null}
     * @throws IllegalArgumentException if the path is invalid, reserved, or conflicts with another resource
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public JarSpec withResource(@NotNull final String path, @NotNull final byte[] bytes) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(bytes, "bytes");
        EntryPaths.requireValid(path, "resource path", EntryPaths.MAX_RESOURCE_UNITS);
        final EntryClaims claims = EntryClaims.withGeneratedManifest();
        for (final String existing : this.resourcePaths) {
            if (!existing.equals(path)) {
                claims.claim(existing);
            }
        }
        claims.claim(path);
        final TreeMap<String, byte[]> changed = new TreeMap<>(this.resources);
        changed.put(path, bytes.clone());
        return new JarSpec(this.timestamp, this.compressed, this.ownedAttributes, changed);
    }

    /**
     * Returns the normalized UTC timestamp used for every jar entry.
     *
     * @return even-second instant within {@link #MIN_TIMESTAMP} and {@link #MAX_TIMESTAMP}
     */
    @NotNull
    @Contract(pure = true)
    public Instant timestamp() {
        return this.timestamp;
    }

    /**
     * Reports whether jar entries use ZIP DEFLATED compression.
     *
     * @return {@code true} for DEFLATED, {@code false} for STORED
     */
    @Contract(pure = true)
    public boolean compressed() {
        return this.compressed;
    }

    /**
     * Returns additional manifest attributes in stable insertion order.
     *
     * @return unmodifiable sequenced attribute view
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<String, String> manifestAttributes() {
        return this.manifestAttributes;
    }

    /**
     * Returns resource paths in natural {@link String} order.
     *
     * @return unmodifiable path list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> resourcePaths() {
        return this.resourcePaths;
    }

    /**
     * Returns an independent copy of one resource's bytes.
     *
     * @param path exact resource path
     * @return new byte array, or {@code null} when the path is unknown
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public byte @Nullable [] resource(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final byte[] bytes = this.resources.get(path);
        return bytes == null ? null : bytes.clone();
    }

    /**
     * Compares timestamp, compression, ordered attributes, resource paths, and resource bytes structurally.
     *
     * @param other candidate value
     * @return whether every retained value is equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof JarSpec that)) {
            return false;
        }
        if (this.compressed != that.compressed
                || !this.timestamp.equals(that.timestamp)
                || !orderedEntries(this.ownedAttributes).equals(orderedEntries(that.ownedAttributes))
                || !this.resourcePaths.equals(that.resourcePaths)) {
            return false;
        }
        for (final String path : this.resourcePaths) {
            if (!Arrays.equals(this.resources.get(path), that.resources.get(path))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the cached order-sensitive structural hash.
     *
     * @return deterministic cached hash code
     */
    @Override
    public int hashCode() {
        return this.hashCode;
    }

    /**
     * Returns a bounded summary without attribute values, resource paths, or resource bytes.
     *
     * @return timestamp, compression flag, and collection counts
     */
    @NotNull
    @Override
    public String toString() {
        return "JarSpec[timestamp=" + this.timestamp + ", compressed=" + this.compressed
                + ", manifestAttributes=" + this.ownedAttributes.size()
                + ", resources=" + this.resources.size() + ']';
    }

    /**
     * Clamps epoch seconds and floors them to the two-second DOS timestamp resolution.
     *
     * @param seconds requested epoch seconds
     * @return normalized instant with zero nanoseconds
     */
    @NotNull
    private static Instant normalize(final long seconds) {
        final long clamped = Math.max(
                MIN_TIMESTAMP.getEpochSecond(),
                Math.min(MAX_TIMESTAMP.getEpochSecond(), seconds));
        return Instant.ofEpochSecond(clamped - Math.floorMod(clamped, 2L));
    }

    /**
     * Rejects an attribute name outside the JAR main-section grammar.
     *
     * @param name candidate name
     * @throws IllegalArgumentException if invalid
     */
    private static void requireAttributeName(@NotNull final String name) {
        boolean valid = !name.isEmpty() && name.length() <= 70 && isAsciiAlphanumeric(name.charAt(0));
        for (int index = 1; valid && index < name.length(); index++) {
            final char character = name.charAt(index);
            valid = isAsciiAlphanumeric(character) || character == '_' || character == '-';
        }
        if (!valid) {
            throw new IllegalArgumentException(
                    "manifest attribute name \"" + name
                            + "\" is invalid: expected 1..70 ASCII letters, digits, '_' or '-' starting alphanumeric");
        }
    }

    /**
     * Rejects an oversized or malformed attribute value.
     *
     * @param value candidate value
     * @throws IllegalArgumentException if oversized or containing forbidden text
     */
    private static void requireAttributeValue(@NotNull final String value) {
        if (value.length() > 65_535) {
            throw new IllegalArgumentException("manifest attribute value is longer than 65535 characters");
        }
        for (int index = 0; index < value.length(); index++) {
            final char character = value.charAt(index);
            if (character == '\r' || character == '\n' || character == '\0') {
                throw new IllegalArgumentException("manifest attribute value contains CR, LF or NUL");
            }
            if (Character.isHighSurrogate(character)) {
                if (index + 1 >= value.length() || !Character.isLowSurrogate(value.charAt(index + 1))) {
                    throw new IllegalArgumentException("manifest attribute value contains an unpaired surrogate");
                }
                index++;
            } else if (Character.isLowSurrogate(character)) {
                throw new IllegalArgumentException("manifest attribute value contains an unpaired surrogate");
            }
        }
    }

    /**
     * Reports whether a character is an ASCII letter or digit.
     *
     * @param character candidate character
     * @return whether accepted as alphanumeric
     */
    private static boolean isAsciiAlphanumeric(final char character) {
        return (character >= 'A' && character <= 'Z')
                || (character >= 'a' && character <= 'z')
                || (character >= '0' && character <= '9');
    }

    /**
     * Copies resource map keys and byte arrays into natural order.
     *
     * @param input resource map to copy
     * @return owned naturally ordered deep copy
     */
    @NotNull
    private static TreeMap<String, byte[]> copyResources(@NotNull final Map<String, byte[]> input) {
        final TreeMap<String, byte[]> copy = new TreeMap<>();
        for (final Map.Entry<String, byte[]> entry : input.entrySet()) {
            copy.put(entry.getKey(), entry.getValue().clone());
        }
        return copy;
    }

    /**
     * Copies entries to an order-sensitive list for equality.
     *
     * @param attributes insertion-ordered map
     * @return entry sequence
     */
    @NotNull
    private static List<Map.Entry<String, String>> orderedEntries(@NotNull final Map<String, String> attributes) {
        return new ArrayList<>(attributes.entrySet());
    }

    /**
     * Computes the order-sensitive structural hash once.
     *
     * @return deterministic structural hash
     */
    private int computeHash() {
        int hash = 31 * this.timestamp.hashCode() + Boolean.hashCode(this.compressed);
        for (final Map.Entry<String, String> entry : this.ownedAttributes.entrySet()) {
            hash = 31 * hash + entry.getKey().hashCode();
            hash = 31 * hash + entry.getValue().hashCode();
        }
        for (final Map.Entry<String, byte[]> entry : this.resources.entrySet()) {
            hash = 31 * hash + entry.getKey().hashCode();
            hash = 31 * hash + Arrays.hashCode(entry.getValue());
        }
        return hash;
    }
}

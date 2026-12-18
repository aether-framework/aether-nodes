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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;

/**
 * Configures deterministic jar timestamps, compression, and main manifest attributes.
 *
 * <h2>Timestamps</h2>
 * {@link #reproducible(Map)} reads {@code SOURCE_DATE_EPOCH} when present and non-empty. Every timestamp is clamped to
 * the supported 1980 through 2099 range, floored to an even epoch second, and stripped of nanoseconds. This avoids ZIP
 * extended timestamp fields and makes bytes independent of the default time zone.
 *
 * <h2>Manifest</h2>
 * {@code Manifest-Version: 1.0} is always generated first and cannot be configured. Additional names contain one
 * through 70 ASCII letters, digits, underscores, or hyphens and begin with a letter or digit. Values contain at most
 * 65,535 UTF-16 units and no CR, LF, NUL, or unpaired surrogate. An ASCII-case-insensitive replacement retains the
 * first name spelling and insertion position.
 *
 * <p>Values are immutable and thread-safe. Compression is enabled by default; disabling it produces ZIP STORED entries
 * whose bytes do not depend on the JDK's bundled deflater. JVM class output mirrors common defaults and validation in
 * {@code de.splatgames.aether.nodes.jvm.output.JarSpec}; the copies remain separate because the JVM module cannot
 * depend on the driver module.
 *
 * <h2>Example</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=reproducibleJar :
 * final JarOptions options = JarOptions.reproducible(environment)
 *         .withManifestAttribute("Main-Class", "demo.Main");
 * try (OutputTarget target = OutputTarget.jar(jar, options);
 *         OutputTarget.Transaction transaction = target.begin("src:main.calc")) {
 *     transaction.write(OutputPath.of("demo/Main.class"), new byte[]{0, 1, 2, 3});
 *     transaction.kind(OutputPath.of("demo/Main.class"), OutputKind.CLASS);
 *     final CommitReport commit = transaction.commit();
 *     if (!commit.isSuccess()) {
 *         return commit.problems().all().getFirst().message().toPlainString();
 *     }
 *     final CleanupReport cleanup = target.finish();
 *     if (!cleanup.problems().isEmpty()) {
 *         return cleanup.problems().all().getFirst().message().toPlainString();
 *     }
 * }
 * return Long.toString(Files.size(jar));
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class JarOptions {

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
     * Timestamp used when {@code SOURCE_DATE_EPOCH} is absent or empty.
     */
    @NotNull
    public static final Instant DEFAULT_TIMESTAMP = MIN_TIMESTAMP;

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
     * Stores one immutable normalized option set.
     *
     * @param timestamp normalized timestamp
     * @param compressed whether entries are deflated
     * @param attributes insertion-ordered attributes copied by the constructor
     */
    private JarOptions(@NotNull final Instant timestamp,
            final boolean compressed,
            @NotNull final Map<String, String> attributes) {
        this.timestamp = timestamp;
        this.compressed = compressed;
        this.ownedAttributes = new LinkedHashMap<>(attributes);
        this.manifestAttributes = Collections.unmodifiableSequencedMap(this.ownedAttributes);
    }

    /**
     * Creates standard reproducible options from an environment snapshot.
     *
     * @param environment environment variables
     * @return compressed options with a normalized source-date or default timestamp and no extra attributes
     * @throws NullPointerException if {@code environment} is {@code null}
     * @throws IllegalArgumentException if a non-empty {@code SOURCE_DATE_EPOCH} is not a signed decimal long
     */
    @NotNull
    public static JarOptions reproducible(@NotNull final Map<String, String> environment) {
        Objects.requireNonNull(environment, "environment");
        final String value = environment.get("SOURCE_DATE_EPOCH");
        final long seconds;
        if (value == null || value.isEmpty()) {
            seconds = DEFAULT_TIMESTAMP.getEpochSecond();
        } else {
            seconds = parseEpoch(value);
        }
        return new JarOptions(normalize(seconds), true, new LinkedHashMap<>());
    }

    /**
     * Returns a copy with a normalized timestamp.
     *
     * @param instant requested instant
     * @return independent option copy
     * @throws NullPointerException if {@code instant} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JarOptions withTimestamp(@NotNull final Instant instant) {
        Objects.requireNonNull(instant, "instant");
        return new JarOptions(normalize(instant.getEpochSecond()), this.compressed, this.ownedAttributes);
    }

    /**
     * Returns a copy with one validated manifest attribute added or replaced ignoring ASCII case.
     *
     * @param name manifest attribute name other than {@code Manifest-Version}
     * @param value manifest attribute value
     * @return independent option copy retaining first spelling and position on replacement
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if the name or value violates the manifest grammar
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public JarOptions withManifestAttribute(@NotNull final String name,
            @NotNull final String value) {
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
        return new JarOptions(this.timestamp, this.compressed, attributes);
    }

    /**
     * Returns a copy choosing ZIP DEFLATED or STORED entries.
     *
     * @param deflate whether compression is enabled
     * @return independent option copy
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public JarOptions withCompression(final boolean deflate) {
        return new JarOptions(this.timestamp, deflate, this.ownedAttributes);
    }

    /**
     * Returns the normalized UTC timestamp used for every jar entry.
     *
     * @return even-second instant within {@link #MIN_TIMESTAMP} and {@link #MAX_TIMESTAMP}
     */
    @NotNull
    public Instant timestamp() {
        return this.timestamp;
    }

    /**
     * Reports whether jar entries use ZIP DEFLATED compression.
     *
     * @return {@code true} for DEFLATED, {@code false} for STORED
     */
    public boolean compressed() {
        return this.compressed;
    }

    /**
     * Returns additional manifest attributes in stable insertion order.
     *
     * @return unmodifiable sequenced attribute view
     */
    @NotNull
    public @Unmodifiable SequencedMap<String, String> manifestAttributes() {
        return this.manifestAttributes;
    }

    /**
     * Compares timestamp, compression, and ordered attribute entries.
     *
     * @param other candidate value
     * @return whether both options produce the same configured archive shape
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof JarOptions options
                && this.compressed == options.compressed
                && this.timestamp.equals(options.timestamp)
                && orderedEntries(this.ownedAttributes).equals(orderedEntries(options.ownedAttributes)));
    }

    /**
     * Hashes timestamp, compression, and attributes in insertion order.
     *
     * @return deterministic order-sensitive value hash
     */
    @Override
    public int hashCode() {
        int hash = 31 * this.timestamp.hashCode() + Boolean.hashCode(this.compressed);
        for (final Map.Entry<String, String> entry : this.ownedAttributes.entrySet()) {
            hash = 31 * hash + entry.hashCode();
        }
        return hash;
    }

    /**
     * Returns a bounded option summary without manifest values.
     *
     * @return timestamp, compression flag, and attribute count
     */
    @NotNull
    @Override
    public String toString() {
        return "JarOptions[timestamp=" + this.timestamp + ", compressed=" + this.compressed
                + ", manifestAttributes=" + this.ownedAttributes.size() + ']';
    }

    /**
     * Parses one signed decimal epoch value with the required stable failure.
     *
     * @param value environment text
     * @return signed epoch seconds
     * @throws IllegalArgumentException if the text is not a decimal long
     */
    private static long parseEpoch(@NotNull final String value) {
        if (!value.matches("-?[0-9]{1,19}")) {
            throw invalidEpoch(value);
        }
        try {
            return Long.parseLong(value);
        } catch (final NumberFormatException _) {
            throw invalidEpoch(value);
        }
    }

    /**
     * Creates the stable malformed environment-value failure.
     *
     * @param value rejected text
     * @return exception to throw
     */
    @NotNull
    private static IllegalArgumentException invalidEpoch(@NotNull final String value) {
        return new IllegalArgumentException(
                "SOURCE_DATE_EPOCH \"" + value + "\" is not an integer number of seconds");
    }

    /**
     * Clamps epoch seconds before instant construction and floors to the two-second DOS resolution.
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
     * Rejects an attribute value unsafe for deterministic manifest lines.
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
     * Reports whether one character is an ASCII letter or digit.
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
     * Copies entries to an order-sensitive list for equality.
     *
     * @param attributes insertion-ordered map
     * @return entry sequence
     */
    @NotNull
    private static List<Map.Entry<String, String>> orderedEntries(@NotNull final Map<String, String> attributes) {
        return new ArrayList<>(attributes.entrySet());
    }
}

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

package de.splatgames.aether.nodes.testkit.generate;

import de.splatgames.aether.nodes.testkit.invariant.InvariantViolation;
import de.splatgames.aether.nodes.testkit.internal.SplitMix64;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Resolves reproducible generator seeds from test identity and process configuration.
 *
 * <p>The system property {@value #PROPERTY} takes precedence over environment variable {@value #ENVIRONMENT}. Both
 * configured values are validated before precedence is applied. Decimal longs, {@code 0x}-prefixed unsigned hexadecimal
 * longs and case-insensitive {@code random} are accepted. Blank values are unset. Without configuration, a frozen
 * FNV-1a hash over the test name is mixed into a SplitMix64 draw.
 *
 * <h2>Reproduction</h2>
 * A failure's decimal seed can be passed as {@code -Daether.seed=<seed>} or through {@code AETHER_SEED}. The
 * {@code random} spelling chooses one lazily drawn value for the whole JVM, so its printed decimal value reproduces the
 * run. {@link InvariantViolation#NO_SEED} is reserved and is never returned.
 *
 * <h2>Thread safety</h2>
 * Resolution is stateless apart from safe class initialization of the random holder and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EditGenerator
 * @see TokenSequenceGenerator
 */
public final class Seed {

    /**
     * System property overriding every test's derived seed.
     */
    public static final String PROPERTY = "aether.seed";

    /**
     * Environment variable used when the system property is unset.
     */
    public static final String ENVIRONMENT = "AETHER_SEED";

    /**
     * Fixed xor constant separating test-name hashes from direct generator seeds.
     */
    public static final long MIX = 0x5EED_AE7E_0D35L;

    /**
     * FNV-1a 64 offset basis.
     */
    private static final long FNV_OFFSET_BASIS = 0xcbf29ce484222325L;

    /**
     * FNV-1a 64 prime.
     */
    private static final long FNV_PRIME = 0x100000001b3L;

    /**
     * Invalid parse sentinel, equal to the seed value reserved for absence.
     */
    private static final long INVALID = InvariantViolation.NO_SEED;

    /**
     * Stable suffix appended after all invalid-source descriptions.
     */
    private static final String ACCEPTED =
            "accepted values are a decimal long, 0x followed by up to 16 hex digits, or random";

    /**
     * Prevents construction of the seed-operation container.
     *
     * @throws AssertionError always
     */
    private Seed() {
        throw new AssertionError("no instances");
    }

    /**
     * Resolves a seed for one stable test name from current process configuration.
     *
     * <p>The property and environment are read on every call. The same unconfigured name always produces the same seed,
     * while different names normally produce different streams. An empty name is valid.
     *
     * @param testName stable test identifier, conventionally {@code ClassName.methodName}
     * @return a configured or deterministically derived seed other than {@link InvariantViolation#NO_SEED}
     * @throws NullPointerException if {@code testName} is {@code null}
     * @throws IllegalStateException if either configured value is invalid
     */
    @Contract(pure = true)
    public static long forTest(@NotNull final String testName) {
        Objects.requireNonNull(testName, "testName");
        return resolve(System.getProperty(PROPERTY), System.getenv(ENVIRONMENT), testName, RandomSeed::value);
    }

    /**
     * Resolves explicit configuration values for deterministic tests.
     *
     * @param propertyValue raw property value, or {@code null}
     * @param environmentValue raw environment value, or {@code null}
     * @param testName stable test identifier used when both values are unset
     * @param random source used for a {@code random} spelling
     * @return the selected seed
     * @throws NullPointerException if {@code testName} or {@code random} is {@code null}
     * @throws IllegalStateException if either non-blank configuration value is invalid
     */
    static long resolve(@Nullable final String propertyValue, @Nullable final String environmentValue,
                        @NotNull final String testName, @NotNull final LongSupplier random) {
        Objects.requireNonNull(testName, "testName");
        Objects.requireNonNull(random, "random");
        final String property = normalize(propertyValue);
        final String environment = normalize(environmentValue);
        final long propertySeed = parse(property, random);
        final long environmentSeed = parse(environment, random);
        final List<String> errors = new ArrayList<>(2);
        if (property != null && propertySeed == INVALID) {
            errors.add("invalid seed \"" + propertyValue + "\" in system property " + PROPERTY);
        }
        if (environment != null && environmentSeed == INVALID) {
            errors.add("invalid seed \"" + environmentValue + "\" in environment variable " + ENVIRONMENT);
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException(String.join("; ", errors) + "; " + ACCEPTED);
        }
        if (property != null) {
            return propertySeed;
        }
        if (environment != null) {
            return environmentSeed;
        }
        return derived(testName);
    }

    /**
     * Converts blank configuration to the unset sentinel.
     *
     * @param raw raw configuration, or {@code null}
     * @return stripped configuration, or {@code null} when unset
     */
    @Nullable
    private static String normalize(@Nullable final String raw) {
        if (raw == null) {
            return null;
        }
        final String stripped = raw.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    /**
     * Parses one normalized spelling without throwing for malformed text.
     *
     * @param value normalized text, or {@code null}
     * @param random random-value supplier
     * @return parsed value, zero for unset input or {@link #INVALID} for malformed and reserved values
     */
    private static long parse(@Nullable final String value, @NotNull final LongSupplier random) {
        if (value == null) {
            return 0L;
        }
        if (value.toLowerCase(Locale.ROOT).equals("random")) {
            return random.getAsLong();
        }
        try {
            final long parsed;
            if (value.startsWith("0x") || value.startsWith("0X")) {
                final String digits = value.substring(2);
                if (digits.isEmpty() || digits.length() > 16 || !isAsciiHex(digits)) {
                    return INVALID;
                }
                parsed = Long.parseUnsignedLong(digits, 16);
            } else {
                parsed = Long.parseLong(value);
            }
            return parsed == InvariantViolation.NO_SEED ? INVALID : parsed;
        } catch (final NumberFormatException _) {
            return INVALID;
        }
    }

    /**
     * Reports whether text consists only of ASCII hexadecimal digits.
     *
     * @param digits non-empty candidate digits
     * @return {@code true} when every character is {@code 0-9}, {@code a-f} or {@code A-F}
     */
    private static boolean isAsciiHex(@NotNull final String digits) {
        for (int index = 0; index < digits.length(); index++) {
            final char digit = digits.charAt(index);
            if (!((digit >= '0' && digit <= '9')
                    || (digit >= 'a' && digit <= 'f')
                    || (digit >= 'A' && digit <= 'F'))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Derives a frozen seed from UTF-16 code units of a test name.
     *
     * @param testName non-null stable test name
     * @return the mixed name seed with the reserved value remapped
     */
    private static long derived(@NotNull final String testName) {
        long hash = FNV_OFFSET_BASIS;
        for (int index = 0; index < testName.length(); index++) {
            hash ^= testName.charAt(index);
            hash *= FNV_PRIME;
        }
        final long mixed = SplitMix64.of(hash ^ MIX).nextLong();
        return mixed == InvariantViolation.NO_SEED ? Long.MAX_VALUE : mixed;
    }

    /**
     * Delays secure random initialization until a {@code random} configuration is used.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RandomSeed {

        /**
         * One non-reserved random seed shared by every call in the JVM.
         */
        private static final long VALUE = draw();

        /**
         * Prevents construction of the lazy holder.
         *
         * @throws AssertionError always
         */
        private RandomSeed() {
            throw new AssertionError("no instances");
        }

        /**
         * Returns the class-initialized random seed.
         *
         * @return the same non-reserved value throughout the JVM
         */
        private static long value() {
            return VALUE;
        }

        /**
         * Draws until the reserved absence sentinel is avoided.
         *
         * @return a cryptographically strong random long other than {@link InvariantViolation#NO_SEED}
         */
        private static long draw() {
            final SecureRandom random = new SecureRandom();
            while (true) {
                final long value = random.nextLong();
                if (value != InvariantViolation.NO_SEED) {
                    return value;
                }
            }
        }
    }
}

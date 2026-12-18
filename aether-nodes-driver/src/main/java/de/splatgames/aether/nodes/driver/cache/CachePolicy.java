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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.time.Duration;
import java.util.Objects;

/**
 * Configures validation, access-time refresh, and trimming of an on-disk build cache.
 *
 * <p>A cache hit refreshes its action entry only when the entry is older than {@link #touchInterval()}. Closing a disk
 * cache attempts a trim at most once per {@link #trimInterval()} across processes sharing the directory. An entry is
 * stale only when its age exceeds {@link #unusedLimit()} plus the touch interval; the extra interval accounts for the
 * deliberately delayed access-time refresh. After stale entries are removed, a positive {@link #maxBytes()} removes
 * oldest entries until bytes belonging to surviving live entries fit the cap. Fresh unreferenced blobs and files that
 * cannot be deleted can leave the physical directory above the cap, so valid entries are not discarded for bytes a
 * trim cannot reclaim. The cap is enforced only while trimming. A zero cap means unlimited size.
 *
 * <p>When {@link #verify()} is enabled, lookup hashes every referenced blob before returning a hit. Otherwise lookup
 * checks existence and size, while {@code BuildCache.blob} still hashes bytes when they are read. In-memory and
 * disabled caches ignore the policy. Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CachePolicy {

    /**
     * Shared immutable default policy.
     */
    @NotNull
    private static final CachePolicy DEFAULTS = new CachePolicy(
            Duration.ofHours(1), Duration.ofHours(24), Duration.ofDays(5), 0L, false);

    /**
     * Minimum age before a cache hit refreshes an action entry.
     */
    @NotNull
    private final Duration touchInterval;

    /**
     * Minimum elapsed time between cross-process trim attempts.
     */
    @NotNull
    private final Duration trimInterval;

    /**
     * Age limit before adding the delayed-touch allowance.
     */
    @NotNull
    private final Duration unusedLimit;

    /**
     * Maximum retained live-entry bytes after trimming, or zero for unlimited.
     */
    private final long maxBytes;

    /**
     * Whether lookups hash all referenced blobs before reporting hits.
     */
    private final boolean verify;

    /**
     * Stores one validated immutable policy.
     *
     * @param touchInterval delayed access-time refresh interval
     * @param trimInterval minimum interval between trims
     * @param unusedLimit stale-entry age before the touch allowance
     * @param maxBytes post-trim retained-live-entry byte cap, or zero for unlimited
     * @param verify whether lookups hash referenced blobs
     */
    private CachePolicy(@NotNull final Duration touchInterval,
            @NotNull final Duration trimInterval,
            @NotNull final Duration unusedLimit,
            final long maxBytes,
            final boolean verify) {
        this.touchInterval = touchInterval;
        this.trimInterval = trimInterval;
        this.unusedLimit = unusedLimit;
        this.maxBytes = maxBytes;
        this.verify = verify;
    }

    /**
     * Returns the default cache policy.
     *
     * <p>The defaults touch entries after one hour, attempt trimming after 24 hours, retain unused entries for five
     * days plus the touch allowance, impose no size cap, and do not hash every blob during lookup.
     *
     * @return shared immutable default policy
     */
    @NotNull
    @Contract(pure = true)
    public static CachePolicy defaults() {
        return DEFAULTS;
    }

    /**
     * Returns the minimum age before a hit refreshes an action entry.
     *
     * @return non-negative duration; zero refreshes every hit
     */
    @NotNull
    public Duration touchInterval() {
        return this.touchInterval;
    }

    /**
     * Returns the minimum elapsed time between trims of one directory.
     *
     * @return non-negative duration; zero makes every close attempt a trim
     */
    @NotNull
    public Duration trimInterval() {
        return this.trimInterval;
    }

    /**
     * Returns the unused age before adding the delayed-touch allowance.
     *
     * @return non-negative duration; zero makes every entry not touched at the current instant stale
     */
    @NotNull
    public Duration unusedLimit() {
        return this.unusedLimit;
    }

    /**
     * Returns the post-trim retained-live-entry byte cap.
     *
     * <p>Fresh unreferenced blobs and files that cannot be deleted are not charged against this cap.
     *
     * @return zero for unlimited, otherwise the maximum retained live-entry byte count
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long maxBytes() {
        return this.maxBytes;
    }

    /**
     * Reports whether lookup hashes every referenced blob.
     *
     * @return {@code true} for eager content verification
     */
    public boolean verify() {
        return this.verify;
    }

    /**
     * Returns a new policy with a different touch interval.
     *
     * @param interval non-negative interval; zero refreshes every hit
     * @return new policy with the replacement interval
     * @throws NullPointerException if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CachePolicy withTouchInterval(@NotNull final Duration interval) {
        requireNonNegative(interval, "touch interval", "interval");
        return new CachePolicy(interval, this.trimInterval, this.unusedLimit, this.maxBytes, this.verify);
    }

    /**
     * Returns a new policy with a different trim interval.
     *
     * @param interval non-negative interval; zero makes every close attempt a trim
     * @return new policy with the replacement interval
     * @throws NullPointerException if {@code interval} is {@code null}
     * @throws IllegalArgumentException if {@code interval} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CachePolicy withTrimInterval(@NotNull final Duration interval) {
        requireNonNegative(interval, "trim interval", "interval");
        return new CachePolicy(this.touchInterval, interval, this.unusedLimit, this.maxBytes, this.verify);
    }

    /**
     * Returns a new policy with a different unused-entry limit.
     *
     * @param limit non-negative limit; zero clears entries not touched at the current instant
     * @return new policy with the replacement limit
     * @throws NullPointerException if {@code limit} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CachePolicy withUnusedLimit(@NotNull final Duration limit) {
        requireNonNegative(limit, "unused limit", "limit");
        return new CachePolicy(this.touchInterval, this.trimInterval, limit, this.maxBytes, this.verify);
    }

    /**
     * Returns a new policy with a different post-trim byte cap.
     *
     * @param bytes zero for unlimited, otherwise the maximum retained live-entry byte count
     * @return new policy with the replacement cap
     * @throws IllegalArgumentException if {@code bytes} is negative
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CachePolicy withMaxBytes(@Range(from = 0, to = Long.MAX_VALUE) final long bytes) {
        if (bytes < 0L) {
            throw new IllegalArgumentException("max bytes must not be negative: " + bytes);
        }
        return new CachePolicy(this.touchInterval, this.trimInterval, this.unusedLimit, bytes, this.verify);
    }

    /**
     * Returns a new policy with eager blob verification enabled or disabled.
     *
     * @param verify whether lookup hashes every referenced blob
     * @return new policy with the replacement verification flag
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CachePolicy withVerify(final boolean verify) {
        return new CachePolicy(this.touchInterval, this.trimInterval, this.unusedLimit, this.maxBytes, verify);
    }

    /**
     * Compares every policy field.
     *
     * @param other candidate policy
     * @return whether the candidate has equal intervals, limit, cap, and verification mode
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CachePolicy policy)) {
            return false;
        }
        return this.maxBytes == policy.maxBytes
                && this.verify == policy.verify
                && this.touchInterval.equals(policy.touchInterval)
                && this.trimInterval.equals(policy.trimInterval)
                && this.unusedLimit.equals(policy.unusedLimit);
    }

    /**
     * Hashes every policy field deterministically.
     *
     * @return value hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(
                this.touchInterval, this.trimInterval, this.unusedLimit, this.maxBytes, this.verify);
    }

    /**
     * Returns a bounded record-style representation.
     *
     * @return all five policy fields
     */
    @NotNull
    @Override
    public String toString() {
        return "CachePolicy[touchInterval=" + this.touchInterval
                + ", trimInterval=" + this.trimInterval
                + ", unusedLimit=" + this.unusedLimit
                + ", maxBytes=" + this.maxBytes
                + ", verify=" + this.verify + ']';
    }

    /**
     * Rejects an absent or negative duration.
     *
     * @param value candidate duration
     * @param displayName name used in a negative-value message
     * @param parameterName name used in a null-value message
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is negative
     */
    private static void requireNonNegative(@NotNull final Duration value,
            @NotNull final String displayName,
            @NotNull final String parameterName) {
        Objects.requireNonNull(value, parameterName);
        if (value.isNegative()) {
            throw new IllegalArgumentException(displayName + " must not be negative: " + value);
        }
    }
}

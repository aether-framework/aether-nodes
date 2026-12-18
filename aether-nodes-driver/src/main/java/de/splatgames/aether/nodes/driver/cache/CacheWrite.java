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
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collections;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Couples a cache entry with exactly the content-addressed blobs it references.
 *
 * <p>{@link #of(CacheEntry, Map)} verifies every supplied byte array against its digest and requires the digest set to
 * equal {@link CacheEntry#blobDigests()}. Arrays are copied both into and out of the value. Construction hashes every
 * blob once and is linear in supplied bytes. Values are immutable and thread-safe, but retain identity equality because
 * their content includes arrays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CacheWrite {

    /**
     * Entry metadata stored by the write.
     */
    @NotNull
    private final CacheEntry entry;

    /**
     * Defensively copied blobs in digest order.
     */
    @NotNull
    private final SortedMap<Digest, byte[]> blobs;

    /**
     * Immutable sorted digest view.
     */
    @NotNull
    private final SortedSet<Digest> digests;

    /**
     * Sum of distinct stored blob lengths.
     */
    private final long byteCount;

    /**
     * Stores already validated owned arrays.
     *
     * @param entry entry metadata
     * @param blobs owned arrays in digest order
     */
    private CacheWrite(@NotNull final CacheEntry entry, @NotNull final SortedMap<Digest, byte[]> blobs) {
        this.entry = entry;
        this.blobs = Collections.unmodifiableSortedMap(blobs);
        this.digests = Collections.unmodifiableSortedSet(new TreeSet<>(blobs.keySet()));
        long total = 0L;
        for (final byte[] bytes : blobs.values()) {
            total += bytes.length;
        }
        this.byteCount = total;
    }

    /**
     * Creates a validated write and copies every blob array.
     *
     * @param entry metadata whose referenced digest set must match the map
     * @param blobs digest-to-content map; arrays are copied immediately
     * @return new immutable cache write
     * @throws NullPointerException if {@code entry}, {@code blobs}, a key, or a value is {@code null}
     * @throws IllegalArgumentException if content does not match its key or the supplied and referenced sets differ
     */
    @NotNull
    @Contract("_, _ -> new")
    public static CacheWrite of(@NotNull final CacheEntry entry,
            @NotNull final Map<Digest, byte[]> blobs) {
        Objects.requireNonNull(entry, "entry");
        Objects.requireNonNull(blobs, "blobs");
        final SortedMap<Digest, byte[]> copied = new TreeMap<>();
        for (final Map.Entry<Digest, byte[]> item : blobs.entrySet()) {
            final Digest digest = Objects.requireNonNull(item.getKey(), "blobs");
            final byte[] bytes = Objects.requireNonNull(item.getValue(), "blobs").clone();
            copied.put(digest, bytes);
        }
        for (final Map.Entry<Digest, byte[]> item : copied.entrySet()) {
            if (!Digest.of(item.getValue()).equals(item.getKey())) {
                throw new IllegalArgumentException(
                        "blob " + item.getKey().toHex() + " does not match its content");
            }
        }
        for (final Digest digest : entry.blobDigests()) {
            if (!copied.containsKey(digest)) {
                throw new IllegalArgumentException("missing blob " + digest.toHex());
            }
        }
        for (final Digest digest : copied.keySet()) {
            if (!entry.blobDigests().contains(digest)) {
                throw new IllegalArgumentException("unreferenced blob " + digest.toHex());
            }
        }
        return new CacheWrite(entry, copied);
    }

    /**
     * Returns the metadata stored by the write.
     *
     * @return immutable cache entry
     */
    @NotNull
    public CacheEntry entry() {
        return this.entry;
    }

    /**
     * Returns the sorted digest set supplied by the write.
     *
     * @return immutable digest set equal to {@link CacheEntry#blobDigests()}
     */
    @NotNull
    public @Unmodifiable SortedSet<Digest> digests() {
        return this.digests;
    }

    /**
     * Returns an owned copy of one blob.
     *
     * @param digest referenced blob digest
     * @return fresh mutable content array
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalArgumentException if the write does not contain {@code digest}
     */
    public byte @NotNull [] blob(@NotNull final Digest digest) {
        return this.requireBlob(digest).clone();
    }

    /**
     * Returns the sum of distinct stored blob lengths.
     *
     * @return non-negative byte count
     */
    public @Range(from = 0, to = Long.MAX_VALUE) long byteCount() {
        return this.byteCount;
    }

    /**
     * Returns a bounded summary without blob content.
     *
     * @return entry summary, blob count, and byte count
     */
    @NotNull
    @Override
    public String toString() {
        return "CacheWrite[entry=" + this.entry
                + ", blobs=" + this.blobs.size()
                + ", bytes=" + this.byteCount + ']';
    }

    /**
     * Returns the package-owned blob array without another copy.
     *
     * <p>Built-in cache implementations must not modify the returned array.
     *
     * @param digest referenced blob digest
     * @return internal content array
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalArgumentException if the write does not contain {@code digest}
     */
    byte @NotNull [] blobUnsafe(@NotNull final Digest digest) {
        return this.requireBlob(digest);
    }

    /**
     * Finds one blob or reports a caller contract violation.
     *
     * @param digest candidate referenced digest
     * @return owned internal array
     * @throws NullPointerException if {@code digest} is {@code null}
     * @throws IllegalArgumentException if the digest is unknown
     */
    private byte @NotNull [] requireBlob(@NotNull final Digest digest) {
        Objects.requireNonNull(digest, "digest");
        final byte[] bytes = this.blobs.get(digest);
        if (bytes == null) {
            throw new IllegalArgumentException("unknown blob " + digest.toHex());
        }
        return bytes;
    }
}

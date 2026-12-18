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

package de.splatgames.aether.nodes.query;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Retains one successful provider result and its red-green verification metadata.
 *
 * <p>The value, changed revision, durability, untracked marker, dependencies and side-channel arrays stay immutable
 * after publication. Only the verified revision advances in place through a volatile write. Publishing a replacement
 * memo therefore publishes its initial verified revision atomically with all other metadata.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Memo {

    /**
     * Shared dependency array for providers that read nothing.
     */
    @NotNull
    static final EngineSlot[] EMPTY_DEPS = new EngineSlot[0];

    /**
     * Immutable provider value, or {@code null} after eviction.
     */
    @Nullable
    final Object value;

    /**
     * Revision in which the observable value last changed.
     */
    final long changedAt;

    /**
     * Minimum recorded dependency durability ordinal.
     */
    final int durability;

    /**
     * Whether the provider reported a read that cannot be represented by a slot.
     */
    final boolean untracked;

    /**
     * Exact dependency sequence in provider read order.
     */
    @NotNull
    final EngineSlot[] deps;

    /**
     * Packed accumulator-index and dependency-position entries, or {@code null}.
     */
    @Nullable
    final long[] tags;

    /**
     * Side-channel values parallel to {@link #tags}, or {@code null}.
     */
    @Nullable
    final Object[] values;

    /**
     * Latest revision for which the memo has been proved current.
     */
    private volatile long verifiedAt;

    /**
     * Creates an unpublished memo from exact execution buffers.
     *
     * @param value the non-null provider value
     * @param changedAt the revision in which the value changed
     * @param durability the dependency durability ordinal
     * @param untracked whether the provider reported an untracked read
     * @param deps the exact dependency sequence
     * @param tags packed accumulator tags, or {@code null}
     * @param values values parallel to {@code tags}, or {@code null}
     * @throws NullPointerException if {@code value} or {@code deps} is {@code null}
     * @throws IllegalArgumentException if only one side-channel array is null or their lengths differ
     */
    Memo(@NotNull final Object value, final long changedAt, final int durability, final boolean untracked,
         @NotNull final EngineSlot[] deps, @Nullable final long[] tags, @Nullable final Object[] values) {
        this(Objects.requireNonNull(value, "value"), changedAt, durability, untracked, deps, tags, values, false);
    }

    /**
     * Creates an evicted memo while preserving every piece of verification metadata.
     *
     * @param value the provider value, or {@code null} for an evicted memo
     * @param changedAt the revision in which the value changed
     * @param durability the dependency durability ordinal
     * @param untracked whether the provider reported an untracked read
     * @param deps the exact dependency sequence
     * @param tags packed accumulator tags, or {@code null}
     * @param values values parallel to {@code tags}, or {@code null}
     * @param evicted whether this construction is permitted to omit the value
     * @throws NullPointerException if {@code deps} is {@code null}
     * @throws IllegalArgumentException if only one side-channel array is null or their lengths differ
     * @throws IllegalStateException if the value and eviction marker disagree
     */
    private Memo(@Nullable final Object value, final long changedAt, final int durability, final boolean untracked,
                 @NotNull final EngineSlot[] deps, @Nullable final long[] tags, @Nullable final Object[] values,
                 final boolean evicted) {
        if ((tags == null) != (values == null) || (tags != null && tags.length != values.length)) {
            throw new IllegalArgumentException("memo side-channel arrays must both be null or have equal length");
        }
        if (evicted != (value == null)) {
            throw new IllegalStateException("memo value and eviction marker disagree");
        }
        this.value = value;
        this.changedAt = changedAt;
        this.durability = durability;
        this.untracked = untracked;
        this.deps = Objects.requireNonNull(deps, "deps");
        this.tags = tags;
        this.values = values;
    }

    /**
     * Reports whether memory maintenance dropped the provider value.
     *
     * @return {@code true} when only verification metadata remains
     */
    boolean evicted() {
        return this.value == null;
    }

    /**
     * Returns an immutable metadata-equivalent memo without its provider value.
     *
     * @return an evicted replacement retaining the verified revision
     * @throws IllegalStateException if the memo is already evicted
     */
    @NotNull
    Memo evict() {
        if (this.evicted()) {
            throw new IllegalStateException("memo is already evicted");
        }
        final Memo evicted = new Memo(
                null, this.changedAt, this.durability, this.untracked,
                this.deps, this.tags, this.values, true);
        evicted.markVerified(this.verifiedAt());
        return evicted;
    }

    /**
     * Returns the retained provider value.
     *
     * @return the non-null provider value
     * @throws IllegalStateException if memory maintenance evicted the value
     */
    @NotNull
    Object requireValue() {
        if (this.value == null) {
            throw new IllegalStateException("an evicted memo has no value");
        }
        return this.value;
    }

    /**
     * Returns the latest revision for which this memo was proved current.
     *
     * @return the volatile verified revision
     */
    long verifiedAt() {
        return this.verifiedAt;
    }

    /**
     * Publishes a newer or equal verified revision.
     *
     * @param revision the snapshot revision that proved the memo current
     */
    void markVerified(final long revision) {
        this.verifiedAt = revision;
    }
}

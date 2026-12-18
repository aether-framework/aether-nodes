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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Objects;

/**
 * Stores mutable expansion rows in a structure-of-arrays layout.
 *
 * <p>Location and spelling coordinates remain distinct because a copied token may be resolved at an invocation while
 * retaining spelling text from a definition or argument. Source sequence and source index identify the input row from
 * which an expansion row originated. Kind id {@code -1} denotes an internal placemarker and is never final output.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Rows {

    /**
     * Maximum safe ordinary-array capacity.
     */
    public static final int MAX_CAPACITY = Integer.MAX_VALUE - 8;

    /**
     * Marks a separating gap before a row.
     */
    public static final int SPACE_BEFORE = 1;

    /**
     * Marks a row whose complete spelling descends from a root argument.
     */
    public static final int ALL_ARGUMENT = 1 << 1;

    /**
     * Marks a temporary paste placemarker.
     */
    public static final int PLACEMARKER = 1 << 2;

    /**
     * Marks a row copied from a declarative replacement list.
     */
    public static final int ROLE_DEFINITION = 1 << 3;

    /**
     * Marks a row whose spelling must use an expansion builder's spelled operation.
     */
    public static final int ROLE_SPELLED = 1 << 4;

    /**
     * Marks a final row anchored to a reduced-detail group call site.
     */
    public static final int ANCHORED = 1 << 5;

    /**
     * Default initial capacity.
     */
    private static final int DEFAULT_CAPACITY = 16;

    /**
     * Token kind column.
     */
    @NotNull private int[] kinds;
    /**
     * Token flags column.
     */
    @NotNull private byte[] flags;
    /**
     * Operation-specific auxiliary column.
     */
    @NotNull private byte[] auxiliaries;
    /**
     * Hide-set identifier column.
     */
    @NotNull private int[] hideSets;
    /**
     * Expansion depth column.
     */
    @NotNull private int[] depths;
    /**
     * Resolved-location unit column.
     */
    @NotNull private int[] locationUnits;
    /**
     * Resolved-location start column.
     */
    @NotNull private int[] locationStarts;
    /**
     * Resolved-location end column.
     */
    @NotNull private int[] locationEnds;
    /**
     * Spelling-source unit column.
     */
    @NotNull private int[] spellingUnits;
    /**
     * Spelling-source start column.
     */
    @NotNull private int[] spellingStarts;
    /**
     * Spelling-source end column.
     */
    @NotNull private int[] spellingEnds;
    /**
     * Originating input-sequence column.
     */
    @NotNull private int[] sourceSequences;
    /**
     * Originating input-index column.
     */
    @NotNull private int[] sourceIndices;
    /**
     * Number of populated rows.
     */
    private int size;

    /**
     * Creates an empty row store with the default initial capacity.
     */
    public Rows() {
        this(DEFAULT_CAPACITY);
    }

    /**
     * Creates an empty row store with a requested initial capacity.
     *
     * @param initialCapacity requested non-negative capacity
     * @throws IllegalArgumentException if the capacity is negative or exceeds {@link #MAX_CAPACITY}
     */
    public Rows(final int initialCapacity) {
        if (initialCapacity < 0 || initialCapacity > MAX_CAPACITY) {
            throw new IllegalArgumentException("initialCapacity outside [0, " + MAX_CAPACITY + "]: "
                    + initialCapacity);
        }
        this.kinds = new int[initialCapacity];
        this.flags = new byte[initialCapacity];
        this.auxiliaries = new byte[initialCapacity];
        this.hideSets = new int[initialCapacity];
        this.depths = new int[initialCapacity];
        this.locationUnits = new int[initialCapacity];
        this.locationStarts = new int[initialCapacity];
        this.locationEnds = new int[initialCapacity];
        this.spellingUnits = new int[initialCapacity];
        this.spellingStarts = new int[initialCapacity];
        this.spellingEnds = new int[initialCapacity];
        this.sourceSequences = new int[initialCapacity];
        this.sourceIndices = new int[initialCapacity];
    }

    /**
     * Appends one complete expansion row.
     *
     * @param kind token kind id, or {@code -1} for a placemarker
     * @param tokenFlags token flag bits
     * @param auxiliary operation-specific auxiliary value
     * @param hideSet hide-set identifier
     * @param depth expansion depth
     * @param locationUnit resolved-location unit index, or {@code -1} for a placemarker
     * @param locationStart resolved-location start offset
     * @param locationEnd resolved-location end offset
     * @param spellingUnit spelling unit index, or {@code -1} for a placemarker
     * @param spellingStart spelling start offset
     * @param spellingEnd spelling end offset
     * @param sourceSequence originating sequence identifier
     * @param sourceIndex originating index within that sequence
     * @return the appended row index
     * @throws IllegalStateException if the store cannot grow within the supported array bound
     */
    public int append(final int kind,
            final int tokenFlags,
            final int auxiliary,
            final int hideSet,
            final int depth,
            final int locationUnit,
            final int locationStart,
            final int locationEnd,
            final int spellingUnit,
            final int spellingStart,
            final int spellingEnd,
            final int sourceSequence,
            final int sourceIndex) {
        this.ensureCapacity(this.size + 1L);
        final int index = this.size++;
        this.kinds[index] = kind;
        this.flags[index] = (byte) tokenFlags;
        this.auxiliaries[index] = (byte) auxiliary;
        this.hideSets[index] = hideSet;
        this.depths[index] = depth;
        this.locationUnits[index] = locationUnit;
        this.locationStarts[index] = locationStart;
        this.locationEnds[index] = locationEnd;
        this.spellingUnits[index] = spellingUnit;
        this.spellingStarts[index] = spellingStart;
        this.spellingEnds[index] = spellingEnd;
        this.sourceSequences[index] = sourceSequence;
        this.sourceIndices[index] = sourceIndex;
        return index;
    }

    /**
     * Appends a copy of one row from another store.
     *
     * @param source source store
     * @param index source row index
     * @return the appended row index
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is invalid
     */
    public int appendFrom(@NotNull final Rows source, final int index) {
        Objects.requireNonNull(source, "source");
        source.checkIndex(index);
        return this.append(
                source.kinds[index], source.flags[index], source.auxiliaries[index], source.hideSets[index],
                source.depths[index], source.locationUnits[index], source.locationStarts[index],
                source.locationEnds[index], source.spellingUnits[index], source.spellingStarts[index],
                source.spellingEnds[index], source.sourceSequences[index], source.sourceIndices[index]);
    }

    /**
     * Replaces one populated row with a copy from another populated row.
     *
     * @param target target row index
     * @param source source store
     * @param index source row index
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IndexOutOfBoundsException if either index is invalid
     */
    public void replaceFrom(final int target, @NotNull final Rows source, final int index) {
        this.checkIndex(target);
        Objects.requireNonNull(source, "source");
        source.checkIndex(index);
        this.kinds[target] = source.kinds[index];
        this.flags[target] = source.flags[index];
        this.auxiliaries[target] = source.auxiliaries[index];
        this.hideSets[target] = source.hideSets[index];
        this.depths[target] = source.depths[index];
        this.locationUnits[target] = source.locationUnits[index];
        this.locationStarts[target] = source.locationStarts[index];
        this.locationEnds[target] = source.locationEnds[index];
        this.spellingUnits[target] = source.spellingUnits[index];
        this.spellingStarts[target] = source.spellingStarts[index];
        this.spellingEnds[target] = source.spellingEnds[index];
        this.sourceSequences[target] = source.sourceSequences[index];
        this.sourceIndices[target] = source.sourceIndices[index];
    }

    /**
     * Removes all rows at and after a retained prefix length.
     *
     * @param newSize retained row count
     * @throws IndexOutOfBoundsException if {@code newSize} is outside {@code [0, size]}
     */
    public void truncate(final int newSize) {
        if (newSize < 0 || newSize > this.size) {
            throw new IndexOutOfBoundsException("newSize " + newSize + " outside [0, " + this.size + ']');
        }
        Arrays.fill(this.kinds, newSize, this.size, -1);
        Arrays.fill(this.locationUnits, newSize, this.size, -1);
        Arrays.fill(this.spellingUnits, newSize, this.size, -1);
        this.size = newSize;
    }

    /**
     * Removes every row while retaining allocated storage.
     */
    public void clear() {
        this.truncate(0);
    }

    /**
     * Returns the populated row count.
     *
     * @return row count
     */
    public int size() {
        return this.size;
    }

    /**
     * Returns current storage capacity.
     *
     * @return backing-array length
     */
    public int capacity() {
        return this.kinds.length;
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return token kind id, or {@code -1} for a placemarker
     */
    public int kind(final int index) {
        this.checkIndex(index);
        return this.kinds[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return token flags
     */
    public int flags(final int index) {
        this.checkIndex(index);
        return this.flags[index] & 0xff;
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return auxiliary value
     */
    public int auxiliary(final int index) {
        this.checkIndex(index);
        return this.auxiliaries[index] & 0xff;
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return hide-set identifier
     */
    public int hideSet(final int index) {
        this.checkIndex(index);
        return this.hideSets[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return expansion depth
     */
    public int depth(final int index) {
        this.checkIndex(index);
        return this.depths[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return resolved-location unit index, or {@code -1}
     */
    public int locationUnit(final int index) {
        this.checkIndex(index);
        return this.locationUnits[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return resolved-location start
     */
    public int locationStart(final int index) {
        this.checkIndex(index);
        return this.locationStarts[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return resolved-location end
     */
    public int locationEnd(final int index) {
        this.checkIndex(index);
        return this.locationEnds[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return spelling unit index, or {@code -1}
     */
    public int spellingUnit(final int index) {
        this.checkIndex(index);
        return this.spellingUnits[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return spelling start
     */
    public int spellingStart(final int index) {
        this.checkIndex(index);
        return this.spellingStarts[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return spelling end
     */
    public int spellingEnd(final int index) {
        this.checkIndex(index);
        return this.spellingEnds[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return source sequence identifier
     */
    public int sourceSequence(final int index) {
        this.checkIndex(index);
        return this.sourceSequences[index];
    }

    /**
     * Returns one row value.
     *
     * @param index row index
     * @return source index
     */
    public int sourceIndex(final int index) {
        this.checkIndex(index);
        return this.sourceIndices[index];
    }

    /**
     * Returns one resolved-location span when the row has a unit.
     *
     * @param index row index
     * @return location span, or {@code null} for a placemarker
     */
    @Nullable
    public Span locationSpan(final int index) {
        this.checkIndex(index);
        final int unit = this.locationUnits[index];
        return unit < 0 ? null : Span.of(unit, this.locationStarts[index], this.locationEnds[index]);
    }

    /**
     * Returns one spelling span when the row has a unit.
     *
     * @param index row index
     * @return spelling span, or {@code null} for a placemarker
     */
    @Nullable
    public Span spellingSpan(final int index) {
        this.checkIndex(index);
        final int unit = this.spellingUnits[index];
        return unit < 0 ? null : Span.of(unit, this.spellingStarts[index], this.spellingEnds[index]);
    }

    /**
     * Replaces one row value.
     *
     * @param index row index
     * @param value new token kind id, or {@code -1}
     */
    public void kind(final int index, final int value) {
        this.checkIndex(index);
        this.kinds[index] = value;
    }

    /**
     * Replaces one row value.
     *
     * @param index row index
     * @param value new token flags
     */
    public void flags(final int index, final int value) {
        this.checkIndex(index);
        this.flags[index] = (byte) value;
    }

    /**
     * Replaces one row value.
     *
     * @param index row index
     * @param value new auxiliary value
     */
    public void auxiliary(final int index, final int value) {
        this.checkIndex(index);
        this.auxiliaries[index] = (byte) value;
    }

    /**
     * Replaces one row value.
     *
     * @param index row index
     * @param value new hide-set identifier
     */
    public void hideSet(final int index, final int value) {
        this.checkIndex(index);
        this.hideSets[index] = value;
    }

    /**
     * Replaces one row value.
     *
     * @param index row index
     * @param value new expansion depth
     */
    public void depth(final int index, final int value) {
        this.checkIndex(index);
        this.depths[index] = value;
    }

    /**
     * Replaces resolved-location coordinates.
     *
     * @param index row index
     * @param unit location unit index, or {@code -1}
     * @param start start offset
     * @param end end offset
     */
    public void location(final int index, final int unit, final int start, final int end) {
        this.checkIndex(index);
        this.locationUnits[index] = unit;
        this.locationStarts[index] = start;
        this.locationEnds[index] = end;
    }

    /**
     * Replaces spelling-source coordinates.
     *
     * @param index row index
     * @param unit spelling unit index, or {@code -1}
     * @param start start offset
     * @param end end offset
     */
    public void spelling(final int index, final int unit, final int start, final int end) {
        this.checkIndex(index);
        this.spellingUnits[index] = unit;
        this.spellingStarts[index] = start;
        this.spellingEnds[index] = end;
    }

    /**
     * Replaces input-origin coordinates.
     *
     * @param index row index
     * @param sequence source sequence identifier
     * @param sourceIndex source index
     */
    public void source(final int index, final int sequence, final int sourceIndex) {
        this.checkIndex(index);
        this.sourceSequences[index] = sequence;
        this.sourceIndices[index] = sourceIndex;
    }

    /**
     * Computes overflow-safe one-and-a-half-times growth.
     *
     * @param current current array capacity
     * @param minimum required capacity as a wide value
     * @return the next supported capacity
     * @throws IllegalStateException if {@code minimum} exceeds {@link #MAX_CAPACITY}
     */
    static int growthCapacity(final int current, final long minimum) {
        if (minimum > MAX_CAPACITY) {
            throw new IllegalStateException("token row capacity exceeds " + MAX_CAPACITY);
        }
        final long grown = Math.max(minimum, current + (long) (current >> 1) + 1L);
        return (int) Math.min(grown, MAX_CAPACITY);
    }

    /**
     * Ensures storage for the requested logical size using overflow-safe one-and-a-half-times growth.
     *
     * @param minimum required capacity as a wide value
     */
    private void ensureCapacity(final long minimum) {
        if (minimum <= this.kinds.length) {
            return;
        }
        final int capacity = growthCapacity(this.kinds.length, minimum);
        this.kinds = Arrays.copyOf(this.kinds, capacity);
        this.flags = Arrays.copyOf(this.flags, capacity);
        this.auxiliaries = Arrays.copyOf(this.auxiliaries, capacity);
        this.hideSets = Arrays.copyOf(this.hideSets, capacity);
        this.depths = Arrays.copyOf(this.depths, capacity);
        this.locationUnits = Arrays.copyOf(this.locationUnits, capacity);
        this.locationStarts = Arrays.copyOf(this.locationStarts, capacity);
        this.locationEnds = Arrays.copyOf(this.locationEnds, capacity);
        this.spellingUnits = Arrays.copyOf(this.spellingUnits, capacity);
        this.spellingStarts = Arrays.copyOf(this.spellingStarts, capacity);
        this.spellingEnds = Arrays.copyOf(this.spellingEnds, capacity);
        this.sourceSequences = Arrays.copyOf(this.sourceSequences, capacity);
        this.sourceIndices = Arrays.copyOf(this.sourceIndices, capacity);
    }

    /**
     * Validates a populated row index.
     *
     * @param index candidate index
     */
    private void checkIndex(final int index) {
        Objects.checkIndex(index, this.size);
    }
}

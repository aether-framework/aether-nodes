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

package de.splatgames.aether.nodes.parse;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Collects a bounded record-order description of what a grammar accepts at one position.
 *
 * <p>The mutable state is parser-confined. Kind ids use a touched-word bitset for constant-time duplicate rejection,
 * while kind sets and labels remain bounded references. A snapshot copies at most 32 entries and never scales with the
 * registry size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExpectedSet {

    /**
     * Maximum number of record-order entries retained at one position.
     */
    static final int MAX_ENTRIES = 32;

    /**
     * Maximum number of set references retained at one position.
     */
    static final int MAX_SETS = 8;

    /**
     * Maximum number of labels retained at one position.
     */
    static final int MAX_LABELS = 8;

    /**
     * First encoded value representing a kind-set slot.
     */
    private static final int KIND_SET_BASE = 0x1_0000;

    /**
     * First encoded value representing a label slot.
     */
    private static final int LABEL_BASE = 0x2_0000;

    /**
     * Kind-id duplicate bitset sized from the registry snapshot at construction.
     */
    @NotNull
    private final long[] words;

    /**
     * Word indices that must be zeroed by {@link #clear()}.
     */
    @NotNull
    private final int[] touched = new int[MAX_ENTRIES];

    /**
     * Number of initialized entries in {@link #touched}.
     */
    private int touchedCount;

    /**
     * Encoded expectations in the order the grammar recorded them.
     */
    @NotNull
    private final int[] entries = new int[MAX_ENTRIES];

    /**
     * Number of initialized entries in {@link #entries}.
     */
    private int entryCount;

    /**
     * Referenced immutable kind sets.
     */
    @NotNull
    private final KindSet[] sets = new KindSet[MAX_SETS];

    /**
     * Number of initialized entries in {@link #sets}.
     */
    private int setCount;

    /**
     * Caller-provided expectation labels.
     */
    @NotNull
    private final String[] labels = new String[MAX_LABELS];

    /**
     * Number of initialized entries in {@link #labels}.
     */
    private int labelCount;

    /**
     * Whether an entry was omitted after the record-order capacity became full.
     */
    private boolean truncated;

    /**
     * Creates empty expectation state sized for one registry snapshot.
     *
     * @param registrySize the non-negative registry size at parser construction
     * @throws IllegalArgumentException if {@code registrySize} is negative
     */
    ExpectedSet(final int registrySize) {
        if (registrySize < 0) {
            throw new IllegalArgumentException("registrySize must be non-negative: " + registrySize);
        }
        final int wordCount = Math.max(1, (registrySize + Long.SIZE - 1) / Long.SIZE);
        this.words = new long[wordCount];
    }

    /**
     * Records one registry-local kind id unless it is already present or the entry bound is full.
     *
     * <p>An id beyond the construction-time registry width is retained without a bit. Such late ids are deduplicated
     * while the message is rendered.
     *
     * @param id the unsigned 16-bit registry-local kind id
     */
    void recordKind(final int id) {
        if (id < 0 || id > Character.MAX_VALUE) {
            return;
        }
        final int wordIndex = id >>> 6;
        final long bit = 1L << id;
        if (wordIndex < this.words.length && (this.words[wordIndex] & bit) != 0L) {
            return;
        }
        if (this.entryCount == MAX_ENTRIES) {
            this.truncated = true;
            return;
        }
        if (wordIndex < this.words.length) {
            if (this.words[wordIndex] == 0L) {
                this.touched[this.touchedCount++] = wordIndex;
            }
            this.words[wordIndex] |= bit;
        } else {
            for (int index = 0; index < this.entryCount; index++) {
                if (this.entries[index] == id) {
                    return;
                }
            }
        }
        this.entries[this.entryCount++] = id;
    }

    /**
     * Records one immutable kind set unless an equal set is already present or a bound is full.
     *
     * @param kinds the set to expand only when an error message is needed
     * @throws NullPointerException if {@code kinds} is {@code null}
     */
    void recordSet(@NotNull final KindSet kinds) {
        Objects.requireNonNull(kinds, "kinds");
        if (kinds.isEmpty()) {
            return;
        }
        for (int index = 0; index < this.setCount; index++) {
            if (this.sets[index].equals(kinds)) {
                return;
            }
        }
        if (this.setCount == MAX_SETS) {
            return;
        }
        if (this.entryCount == MAX_ENTRIES) {
            this.truncated = true;
            return;
        }
        final int slot = this.setCount;
        this.sets[slot] = kinds;
        this.setCount++;
        this.entries[this.entryCount++] = KIND_SET_BASE + slot;
    }

    /**
     * Records one display label unless an equal label is already present or a bound is full.
     *
     * @param label the complete label rendered verbatim
     * @throws NullPointerException if {@code label} is {@code null}
     */
    void recordLabel(@NotNull final String label) {
        Objects.requireNonNull(label, "label");
        for (int index = 0; index < this.labelCount; index++) {
            if (this.labels[index].equals(label)) {
                return;
            }
        }
        if (this.labelCount == MAX_LABELS) {
            return;
        }
        if (this.entryCount == MAX_ENTRIES) {
            this.truncated = true;
            return;
        }
        final int slot = this.labelCount;
        this.labels[slot] = label;
        this.labelCount++;
        this.entries[this.entryCount++] = LABEL_BASE + slot;
    }

    /**
     * Reports whether no expectation is retained.
     *
     * @return {@code true} before the first retained record or after {@link #clear()}
     */
    boolean isEmpty() {
        return this.entryCount == 0;
    }

    /**
     * Clears every retained record and only the bitset words that were touched.
     */
    void clear() {
        for (int index = 0; index < this.touchedCount; index++) {
            this.words[this.touched[index]] = 0L;
        }
        Arrays.fill(this.sets, 0, this.setCount, null);
        Arrays.fill(this.labels, 0, this.labelCount, null);
        this.touchedCount = 0;
        this.entryCount = 0;
        this.setCount = 0;
        this.labelCount = 0;
        this.truncated = false;
    }

    /**
     * Renders distinct expectations in record order using caller-owned duplicate scratch space.
     *
     * <p>One item renders alone, two use {@code or}, three through eight use comma-separated items followed by
     * {@code or}, and longer sets retain the first eight displays followed by {@code or N more}. Caller scratch words
     * are cleared before return.
     *
     * @param registry the registry resolving recorded kind ids
     * @param scratch a zeroed kind-id duplicate bitset
     * @param scratchTouched indices of words changed in {@code scratch}
     * @return a deterministic bounded expectation description
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    String describe(@NotNull final KindRegistry registry, @NotNull final long[] scratch,
                    @NotNull final int[] scratchTouched) {
        Objects.requireNonNull(registry, "registry");
        Objects.requireNonNull(scratch, "scratch");
        Objects.requireNonNull(scratchTouched, "scratchTouched");
        final String[] first = new String[8];
        final Set<String> displays = new HashSet<>();
        int touchedScratchCount = 0;
        int total = 0;
        try {
            for (int entryIndex = 0; entryIndex < this.entryCount; entryIndex++) {
                final int entry = this.entries[entryIndex];
                if (entry < KIND_SET_BASE) {
                    final int wordIndex = entry >>> 6;
                    if (wordIndex < scratch.length) {
                        final long bit = 1L << entry;
                        if ((scratch[wordIndex] & bit) != 0L) {
                            continue;
                        }
                        if (scratch[wordIndex] == 0L) {
                            scratchTouched[touchedScratchCount++] = wordIndex;
                        }
                        scratch[wordIndex] |= bit;
                    }
                    final String display = registry.kind(entry).display();
                    if (!displays.add(display)) {
                        continue;
                    }
                    if (total < first.length) {
                        first[total] = display;
                    }
                    total++;
                } else if (entry < LABEL_BASE) {
                    final KindSet kinds = this.sets[entry - KIND_SET_BASE];
                    final List<SyntaxKind> members = kinds.toList();
                    for (int memberIndex = 0; memberIndex < members.size(); memberIndex++) {
                        final SyntaxKind member = members.get(memberIndex);
                        final int id = member.id();
                        final int wordIndex = id >>> 6;
                        final long bit = 1L << id;
                        if (wordIndex < scratch.length && (scratch[wordIndex] & bit) != 0L) {
                            continue;
                        }
                        if (wordIndex < scratch.length) {
                            if (scratch[wordIndex] == 0L) {
                                scratchTouched[touchedScratchCount++] = wordIndex;
                            }
                            scratch[wordIndex] |= bit;
                        }
                        final String display = member.display();
                        if (!displays.add(display)) {
                            continue;
                        }
                        if (total < first.length) {
                            first[total] = display;
                        }
                        total++;
                    }
                } else {
                    final String label = this.labels[entry - LABEL_BASE];
                    if (!displays.add(label)) {
                        continue;
                    }
                    if (total < first.length) {
                        first[total] = label;
                    }
                    total++;
                }
            }
            return join(first, total);
        } finally {
            for (int index = 0; index < touchedScratchCount; index++) {
                scratch[scratchTouched[index]] = 0L;
            }
        }
    }

    /**
     * Creates a bounded independent frame for parser speculation.
     *
     * @return a snapshot containing only initialized entries and references
     */
    @NotNull
    Snapshot snapshot() {
        return new Snapshot(Arrays.copyOf(this.entries, this.entryCount), this.entryCount,
                Arrays.copyOf(this.sets, this.setCount), this.setCount,
                Arrays.copyOf(this.labels, this.labelCount), this.labelCount, this.truncated);
    }

    /**
     * Replaces the current records with a captured bounded frame.
     *
     * @param snapshot the frame to restore
     * @throws NullPointerException if {@code snapshot} is {@code null}
     */
    void restore(@NotNull final Snapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        this.clear();
        System.arraycopy(snapshot.sets, 0, this.sets, 0, snapshot.setCount);
        System.arraycopy(snapshot.labels, 0, this.labels, 0, snapshot.labelCount);
        this.setCount = snapshot.setCount;
        this.labelCount = snapshot.labelCount;
        for (int index = 0; index < snapshot.entryCount; index++) {
            final int entry = snapshot.entries[index];
            this.entries[index] = entry;
            if (entry < KIND_SET_BASE) {
                final int wordIndex = entry >>> 6;
                if (wordIndex < this.words.length) {
                    if (this.words[wordIndex] == 0L) {
                        this.touched[this.touchedCount++] = wordIndex;
                    }
                    this.words[wordIndex] |= 1L << entry;
                }
            }
        }
        this.entryCount = snapshot.entryCount;
        this.truncated = snapshot.truncated;
    }

    /**
     * Joins up to eight retained displays and an optional omitted-item count.
     *
     * @param first the first distinct displays
     * @param total the complete distinct-display count
     * @return the rendered description, empty only when {@code total} is zero
     */
    @NotNull
    private static String join(@NotNull final String[] first, final int total) {
        if (total == 0) {
            return "";
        }
        if (total == 1) {
            return first[0];
        }
        final int shown = Math.min(total, first.length);
        final StringBuilder result = new StringBuilder();
        if (total == 2) {
            return result.append(first[0]).append(" or ").append(first[1]).toString();
        }
        int lastSeparator = -1;
        for (int index = 0; index < shown; index++) {
            if (index != 0) {
                lastSeparator = result.length();
                result.append(", ");
            }
            result.append(first[index]);
        }
        if (total <= first.length) {
            result.replace(lastSeparator, lastSeparator + 2, " or ");
        } else {
            result.append(" or ").append(total - first.length).append(" more");
        }
        return result.toString();
    }

    /**
     * Holds one bounded expectation frame for checkpoint rewind.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Snapshot {

        /**
         * Encoded entries in record order.
         */
        @NotNull
        private final int[] entries;

        /**
         * Number of encoded entries.
         */
        private final int entryCount;

        /**
         * Kind-set references addressed by encoded entries.
         */
        @NotNull
        private final KindSet[] sets;

        /**
         * Number of kind-set references.
         */
        private final int setCount;

        /**
         * Label references addressed by encoded entries.
         */
        @NotNull
        private final String[] labels;

        /**
         * Number of label references.
         */
        private final int labelCount;

        /**
         * Whether the source state dropped an over-capacity entry.
         */
        private final boolean truncated;

        /**
         * Captures initialized state without registry-sized storage.
         *
         * @param entries the copied encoded entries
         * @param entryCount the encoded entry count
         * @param sets the copied kind-set references
         * @param setCount the kind-set count
         * @param labels the copied labels
         * @param labelCount the label count
         * @param truncated whether an over-capacity record was dropped
         */
        private Snapshot(@NotNull final int[] entries, final int entryCount,
                         @NotNull final KindSet[] sets, final int setCount,
                         @NotNull final String[] labels, final int labelCount, final boolean truncated) {
            this.entries = entries;
            this.entryCount = entryCount;
            this.sets = sets;
            this.setCount = setCount;
            this.labels = labels;
            this.labelCount = labelCount;
            this.truncated = truncated;
        }
    }
}

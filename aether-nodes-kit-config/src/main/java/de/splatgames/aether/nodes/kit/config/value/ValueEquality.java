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

package de.splatgames.aether.nodes.kit.config.value;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Objects;

/**
 * Implements non-recursive structural operations for the closed configuration value hierarchy.
 *
 * <p>The engine deliberately avoids container, element, and entry equality while traversing because any such call could
 * re-enter the engine through a nested value. Tables are sorted only in temporary arrays used by comparisons; hashes
 * use
 * an order-independent entry sum.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ValueEquality {

    /**
     * Deterministic child hash substituted for configuration null's enum identity hash.
     */
    private static final int NULL_HASH = 0x6E756C6C;

    /**
     * Separates list shapes from scalar and table hash domains.
     */
    private static final int LIST_SALT = 0x4C495354;

    /**
     * Separates table shapes from scalar and list hash domains.
     */
    private static final int TABLE_SALT = 0x5441424C;

    /**
     * Prevents utility-class construction.
     */
    private ValueEquality() {
    }

    /**
     * Compares values structurally, including every provenance site.
     *
     * @param left the first non-null value
     * @param right the second non-null value
     * @return {@code true} for structural equality
     * @throws NullPointerException if either value is {@code null}
     */
    @Contract(pure = true)
    static boolean equal(@NotNull final ConfigValue left, @NotNull final ConfigValue right) {
        return compare(left, right, true);
    }

    /**
     * Compares values structurally while ignoring every provenance site.
     *
     * @param left the first non-null value
     * @param right the second non-null value
     * @return {@code true} for equal site-independent configuration meaning
     * @throws NullPointerException if either value is {@code null}
     */
    @Contract(pure = true)
    static boolean same(@NotNull final ConfigValue left, @NotNull final ConfigValue right) {
        return compare(left, right, false);
    }

    /**
     * Computes a deterministic structural hash using explicit post-order frames.
     *
     * @param value the non-null value to hash
     * @return the hash consistent with structural equality
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalStateException if internal traversal terminates without a result
     */
    @Contract(pure = true)
    static int hash(@NotNull final ConfigValue value) {
        Objects.requireNonNull(value, "value");
        if (!isContainer(value)) {
            return scalarHash(value);
        }
        final ArrayDeque<HashFrame> frames = new ArrayDeque<>();
        frames.addLast(new HashFrame(value));
        while (!frames.isEmpty()) {
            final HashFrame frame = frames.getLast();
            final ConfigValue child = frame.nextChild();
            if (child != null) {
                if (isContainer(child)) {
                    frames.addLast(new HashFrame(child));
                } else {
                    frame.accept(scalarHash(child));
                }
                continue;
            }
            final int computed = frame.finish();
            frames.removeLast();
            if (frames.isEmpty()) {
                return computed;
            }
            frames.getLast().accept(computed);
        }
        throw new IllegalStateException("hash computation ended without a result");
    }

    /**
     * Runs the shared explicit-worklist comparison with or without sites.
     *
     * @param left the first value
     * @param right the second value
     * @param includeSites whether provenance sites participate
     * @return {@code true} when all corresponding content matches
     * @throws NullPointerException if either value is {@code null}
     */
    @Contract(pure = true)
    private static boolean compare(@NotNull final ConfigValue left,
            @NotNull final ConfigValue right,
            final boolean includeSites
    ) {
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        final ArrayDeque<Pair> pending = new ArrayDeque<>();
        pending.addLast(new Pair(left, right));
        while (!pending.isEmpty()) {
            final Pair pair = pending.removeLast();
            if (pair.left == pair.right) {
                continue;
            }
            if (pair.left instanceof final ListValue leftList
                    && pair.right instanceof final ListValue rightList) {
                if (!enqueueLists(leftList, rightList, includeSites, pending)) {
                    return false;
                }
            } else if (pair.left instanceof final TableValue leftTable
                    && pair.right instanceof final TableValue rightTable) {
                if (!enqueueTables(leftTable, rightTable, includeSites, pending)) {
                    return false;
                }
            } else if (!equalScalars(pair.left, pair.right, includeSites)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks list metadata and enqueues corresponding child values.
     *
     * @param left the first list
     * @param right the second list
     * @param includeSites whether element sites participate
     * @param pending the shared worklist
     * @return {@code false} for an immediate size or site mismatch
     */
    private static boolean enqueueLists(@NotNull final ListValue left,
            @NotNull final ListValue right,
            final boolean includeSites,
            @NotNull final ArrayDeque<Pair> pending
    ) {
        if (left.elements().size() != right.elements().size()) {
            return false;
        }
        for (int index = left.elements().size() - 1; index >= 0; index--) {
            final ListValue.Element leftElement = left.elements().get(index);
            final ListValue.Element rightElement = right.elements().get(index);
            if (includeSites && !Objects.equals(leftElement.site(), rightElement.site())) {
                return false;
            }
            pending.addLast(new Pair(leftElement.value(), rightElement.value()));
        }
        return true;
    }

    /**
     * Sorts table entries by exact key, checks metadata, and enqueues corresponding values.
     *
     * @param left the first table
     * @param right the second table
     * @param includeSites whether key and value sites participate
     * @param pending the shared worklist
     * @return {@code false} for an immediate size, key, or site mismatch
     */
    private static boolean enqueueTables(@NotNull final TableValue left,
            @NotNull final TableValue right,
            final boolean includeSites,
            @NotNull final ArrayDeque<Pair> pending
    ) {
        if (left.entries().size() != right.entries().size()) {
            return false;
        }
        final TableValue.Entry[] leftEntries = sortedEntries(left);
        final TableValue.Entry[] rightEntries = sortedEntries(right);
        for (int index = leftEntries.length - 1; index >= 0; index--) {
            final TableValue.Entry leftEntry = leftEntries[index];
            final TableValue.Entry rightEntry = rightEntries[index];
            if (!leftEntry.key().equals(rightEntry.key())) {
                return false;
            }
            if (includeSites && (!Objects.equals(leftEntry.keySite(), rightEntry.keySite())
                    || !Objects.equals(leftEntry.valueSite(), rightEntry.valueSite()))) {
                return false;
            }
            pending.addLast(new Pair(leftEntry.value(), rightEntry.value()));
        }
        return true;
    }

    /**
     * Compares two non-identical scalar candidates according to their concrete type contracts.
     *
     * @param left the first candidate
     * @param right the second candidate
     * @param includeSites whether deferred sites and unknown proofs participate
     * @return {@code true} when both candidates are equal under the selected comparison
     */
    @Contract(pure = true)
    private static boolean equalScalars(@NotNull final ConfigValue left,
            @NotNull final ConfigValue right,
            final boolean includeSites
    ) {
        if (left instanceof NullValue && right instanceof NullValue) {
            return true;
        }
        if (left instanceof final BooleanValue leftBoolean
                && right instanceof final BooleanValue rightBoolean) {
            return leftBoolean.value() == rightBoolean.value();
        }
        if (left instanceof final IntegerValue leftInteger
                && right instanceof final IntegerValue rightInteger) {
            return leftInteger.value() == rightInteger.value();
        }
        if (left instanceof final FloatValue leftFloat && right instanceof final FloatValue rightFloat) {
            return Double.compare(leftFloat.value(), rightFloat.value()) == 0;
        }
        if (left instanceof final StringValue leftString && right instanceof final StringValue rightString) {
            return leftString.value().equals(rightString.value());
        }
        if (left instanceof final UnknownValue leftUnknown && right instanceof final UnknownValue rightUnknown) {
            return leftUnknown.reason().equals(rightUnknown.reason())
                    && (includeSites
                    ? Objects.equals(leftUnknown.poison(), rightUnknown.poison())
                    : leftUnknown.isPoisoned() == rightUnknown.isPoisoned());
        }
        if (left instanceof final DeferredValue leftDeferred && right instanceof final DeferredValue rightDeferred) {
            return leftDeferred.computation() == rightDeferred.computation()
                    && (!includeSites || Objects.equals(leftDeferred.site(), rightDeferred.site()));
        }
        if (left instanceof final OpaqueValue leftOpaque && right instanceof final OpaqueValue rightOpaque) {
            return leftOpaque.typeName().equals(rightOpaque.typeName())
                    && leftOpaque.value().equals(rightOpaque.value());
        }
        return false;
    }

    /**
     * Copies and sorts one table's entries by exact UTF-16 key order.
     *
     * @param table the table whose entries to copy
     * @return a new key-sorted entry array
     */
    @Contract(value = "_ -> new", pure = true)
    @NotNull
    private static TableValue.Entry[] sortedEntries(@NotNull final TableValue table) {
        final TableValue.Entry[] entries = table.entries().toArray(TableValue.Entry[]::new);
        Arrays.sort(entries, Comparator.comparing(TableValue.Entry::key));
        return entries;
    }

    /**
     * Reports whether a value requires an explicit hash traversal frame.
     *
     * @param value the value to classify
     * @return {@code true} for list and table values
     */
    @Contract(pure = true)
    private static boolean isContainer(@NotNull final ConfigValue value) {
        return value instanceof ListValue || value instanceof TableValue;
    }

    /**
     * Returns the scalar hash, substituting a deterministic value for enum-based configuration null.
     *
     * @param value the non-container value
     * @return the scalar structural hash
     */
    @Contract(pure = true)
    private static int scalarHash(@NotNull final ConfigValue value) {
        return value instanceof NullValue ? NULL_HASH : value.hashCode();
    }

    /**
     * Mixes a child hash with its list element site.
     *
     * @param childHash the nested value hash
     * @param siteHash the element site hash, or zero
     * @return an avalanched element hash
     */
    @Contract(pure = true)
    private static int mixListElement(final int childHash, final int siteHash) {
        return fmix32(31 * childHash + siteHash);
    }

    /**
     * Applies the Murmur3 32-bit finalizer to an accumulated hash.
     *
     * @param value the accumulated value
     * @return the avalanched hash
     */
    @Contract(pure = true)
    private static int fmix32(final int value) {
        int mixed = value;
        mixed ^= mixed >>> 16;
        mixed *= 0x85EBCA6B;
        mixed ^= mixed >>> 13;
        mixed *= 0xC2B2AE35;
        mixed ^= mixed >>> 16;
        return mixed;
    }

    /**
     * Holds one pending pair without invoking either value's equality method.
     *
     * @param left the first value
     * @param right the second value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(@NotNull ConfigValue left, @NotNull ConfigValue right) {
    }

    /**
     * Accumulates one list or table hash while nested containers are evaluated on the outer stack.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class HashFrame {

        /**
         * The list or table represented by this frame.
         */
        @NotNull
        private final ConfigValue container;

        /**
         * Index of the next child to expose.
         */
        private int index;

        /**
         * Rolling list hash or commutative sum of table entry hashes.
         */
        private int accumulator;

        /**
         * Site hash belonging to the currently exposed list child.
         */
        private int pendingSiteHash;

        /**
         * Key hash belonging to the currently exposed table child.
         */
        private int pendingKeyHash;

        /**
         * Key-site hash belonging to the currently exposed table child.
         */
        private int pendingKeySiteHash;

        /**
         * Value-site hash belonging to the currently exposed table child.
         */
        private int pendingValueSiteHash;

        /**
         * Creates a frame at the beginning of a container.
         *
         * @param container the list or table to traverse
         * @throws IllegalArgumentException if {@code container} is not a list or table
         */
        private HashFrame(@NotNull final ConfigValue container) {
            if (!isContainer(container)) {
                throw new IllegalArgumentException("hash frame requires a list or table");
            }
            this.container = container;
            this.accumulator = container instanceof ListValue ? LIST_SALT : 0;
        }

        /**
         * Returns the next child and records the metadata used when its hash is accepted.
         *
         * @return the next child, or {@code null} after all children have been exposed
         */
        @Nullable
        private ConfigValue nextChild() {
            if (this.container instanceof final ListValue list) {
                if (this.index >= list.elements().size()) {
                    return null;
                }
                final ListValue.Element element = list.elements().get(this.index++);
                this.pendingSiteHash = Objects.hashCode(element.site());
                return element.value();
            }
            final TableValue table = (TableValue) this.container;
            if (this.index >= table.entries().size()) {
                return null;
            }
            final TableValue.Entry entry = table.entries().get(this.index++);
            this.pendingKeyHash = entry.key().hashCode();
            this.pendingKeySiteHash = Objects.hashCode(entry.keySite());
            this.pendingValueSiteHash = Objects.hashCode(entry.valueSite());
            return entry.value();
        }

        /**
         * Incorporates the hash of the child most recently returned by {@link #nextChild()}.
         *
         * @param childHash the completed child hash
         */
        private void accept(final int childHash) {
            if (this.container instanceof ListValue) {
                this.accumulator = 31 * this.accumulator + mixListElement(childHash, this.pendingSiteHash);
                return;
            }
            final int entryHash = fmix32(31 * (31 * (31 * this.pendingKeyHash + childHash)
                    + this.pendingKeySiteHash) + this.pendingValueSiteHash);
            this.accumulator += entryHash;
        }

        /**
         * Includes container shape and size after all children have been accepted.
         *
         * @return the completed structural hash
         */
        @Contract(pure = true)
        private int finish() {
            if (this.container instanceof final ListValue list) {
                return fmix32(31 * this.accumulator + list.elements().size());
            }
            final TableValue table = (TableValue) this.container;
            return fmix32(31 * (TABLE_SALT + table.entries().size()) + this.accumulator);
        }
    }
}

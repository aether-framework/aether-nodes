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

/**
 * Packs and decodes parser events without allocating per-event objects.
 *
 * <p>The top three bits select START, FINISH, TOKEN or ERROR. START and TOKEN events use the next 29 bits for a kind
 * field; the low 32 bits carry a marker serial, forward-parent distance, token count or error-table index. All emitted
 * tags leave the sign bit clear.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EventCodec {

    /**
     * START event tag.
     */
    static final int TAG_START = 0;

    /**
     * FINISH event tag.
     */
    static final int TAG_FINISH = 1;

    /**
     * TOKEN event tag.
     */
    static final int TAG_TOKEN = 2;

    /**
     * ERROR event tag.
     */
    static final int TAG_ERROR = 3;

    /**
     * Number of bits below the event tag.
     */
    static final int TAG_SHIFT = 61;

    /**
     * Number of bits below a START or TOKEN kind field.
     */
    static final int KIND_SHIFT = 32;

    /**
     * Mask for the unsigned 29-bit kind field.
     */
    static final long KIND_MASK = (1L << 29) - 1L;

    /**
     * Mask for the unsigned low payload.
     */
    static final long LOW_MASK = 0xFFFF_FFFFL;

    /**
     * Mask for the TOKEN count payload.
     */
    static final long COUNT_MASK = 0xFFL;

    /**
     * Prevents construction of the stateless codec.
     */
    private EventCodec() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the top-bit event tag.
     *
     * @param event the packed event
     * @return a tag from zero through seven
     */
    static int tag(final long event) {
        return (int) (event >>> TAG_SHIFT);
    }

    /**
     * Packs a START event.
     *
     * @param kindIdPlusOne zero for a tombstone or a registry id plus one
     * @param low marker serial, forward-parent distance or zero
     * @return the non-negative packed event
     * @throws IllegalArgumentException if a field is outside its representable non-negative range
     */
    static long start(final int kindIdPlusOne, final int low) {
        if (kindIdPlusOne < 0 || (long) kindIdPlusOne > KIND_MASK) {
            throw new IllegalArgumentException("START kind field out of range: " + kindIdPlusOne);
        }
        if (low < 0) {
            throw new IllegalArgumentException("START low field must be non-negative: " + low);
        }
        return ((long) kindIdPlusOne << KIND_SHIFT) | (long) low;
    }

    /**
     * Returns the single FINISH event representation.
     *
     * @return the non-negative packed FINISH event
     */
    static long finishEvent() {
        return (long) TAG_FINISH << TAG_SHIFT;
    }

    /**
     * Packs a TOKEN event.
     *
     * @param kindId the registry-local token kind id
     * @param count the number of significant raw tokens represented
     * @return the non-negative packed event
     * @throws IllegalArgumentException if the id or count cannot be represented
     */
    static long token(final int kindId, final int count) {
        if (kindId < 0 || (long) kindId > KIND_MASK) {
            throw new IllegalArgumentException("TOKEN kind id out of range: " + kindId);
        }
        if (count < 1 || (long) count > COUNT_MASK) {
            throw new IllegalArgumentException("TOKEN count out of range: " + count);
        }
        return ((long) TAG_TOKEN << TAG_SHIFT) | ((long) kindId << KIND_SHIFT) | (long) count;
    }

    /**
     * Packs an ERROR event.
     *
     * @param index the non-negative syntax-error table index
     * @return the non-negative packed event
     * @throws IllegalArgumentException if {@code index} is negative
     */
    static long error(final int index) {
        if (index < 0) {
            throw new IllegalArgumentException("ERROR index must be non-negative: " + index);
        }
        return ((long) TAG_ERROR << TAG_SHIFT) | (long) index;
    }

    /**
     * Decodes the unsigned START or TOKEN kind field.
     *
     * @param event the packed event
     * @return the 29-bit field as a non-negative integer
     */
    static int kindField(final long event) {
        return (int) ((event >>> KIND_SHIFT) & KIND_MASK);
    }

    /**
     * Decodes a low payload known to fit a non-negative signed integer.
     *
     * @param event the packed event
     * @return the low 32 bits as an integer
     */
    static int low(final long event) {
        return (int) (event & LOW_MASK);
    }

    /**
     * Decodes a TOKEN event's significant-token count.
     *
     * @param event the packed TOKEN event
     * @return the low eight bits
     */
    static int count(final long event) {
        return (int) (event & COUNT_MASK);
    }
}

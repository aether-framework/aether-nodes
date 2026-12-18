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

package de.splatgames.aether.nodes.kind;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.BitSet;
import java.util.List;

/**
 * Fuzzes immutable kind-set operations against the JDK bitset model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class KindSetFuzzTest {

    /**
     * Retains the registry shared by the fixed fuzz kind universe.
     */
    @NotNull
    private static final KindRegistry REGISTRY = KindRegistry.create();

    /**
     * Stores two hundred dense kinds addressed by generated operations.
     */
    @NotNull
    private static final SyntaxKind[] KINDS = createKinds();

    @FuzzTest
    @DisplayName("set operations agree with a BitSet model after every generated operation")
    void operationsAgreeWithBitSetModel(@NotNull final FuzzedDataProvider data) {
        KindSet first = KindSet.empty(REGISTRY);
        KindSet second = KindSet.empty(REGISTRY);
        final BitSet firstModel = new BitSet(KINDS.length);
        final BitSet secondModel = new BitSet(KINDS.length);
        final int operationCount = data.consumeInt(0, 64);
        for (int operation = 0; operation < operationCount; operation++) {
            final int secondId = data.consumeInt(0, KINDS.length - 1);
            if (data.consumeBoolean()) {
                second = second.with(KINDS[secondId]);
                secondModel.set(secondId);
            } else {
                second = second.without(KINDS[secondId]);
                secondModel.clear(secondId);
            }

            final int id = data.consumeInt(0, KINDS.length - 1);
            final int kind = data.consumeInt(0, 2);
            switch (kind) {
                case 0 -> {
                    first = first.with(KINDS[id]);
                    firstModel.set(id);
                }
                case 1 -> {
                    first = first.without(KINDS[id]);
                    firstModel.clear(id);
                }
                case 2 -> {
                    first = first.union(second);
                    firstModel.or(secondModel);
                }
                default -> throw new AssertionError("generated operation outside expected range");
            }

            assertMatchesModel(first, firstModel);
            assertMatchesModel(second, secondModel);
            if (firstModel.equals(secondModel)
                    && (!first.equals(second) || first.hashCode() != second.hashCode())) {
                throw new AssertionError("equal models produced unequal kind sets");
            }
        }
    }

    /**
     * Creates the fixed dense kind universe used by generated ids.
     *
     * @return two hundred kinds in ascending id order
     */
    @NotNull
    private static SyntaxKind[] createKinds() {
        final SyntaxKind[] result = new SyntaxKind[200];
        for (int id = 0; id < result.length; id++) {
            result[id] = REGISTRY.register("fuzz", "K" + id, KindSpec.token());
        }
        return result;
    }

    /**
     * Compares every observable membership and list property with a bitset model.
     *
     * @param set the immutable kind set under test
     * @param model the expected JDK bitset state
     */
    private static void assertMatchesModel(@NotNull final KindSet set, @NotNull final BitSet model) {
        if (set.size() != model.cardinality()) {
            throw new AssertionError("set size disagrees with BitSet cardinality");
        }
        if (set.isEmpty() != model.isEmpty()) {
            throw new AssertionError("empty state disagrees with BitSet");
        }
        for (int id = -1; id <= 260; id++) {
            final boolean expected = id >= 0 && model.get(id);
            if (set.containsId(id) != expected) {
                throw new AssertionError("raw membership disagrees at id " + id);
            }
            if (id >= 0 && id < KINDS.length && set.contains(KINDS[id]) != expected) {
                throw new AssertionError("kind membership disagrees at id " + id);
            }
        }

        final List<SyntaxKind> actual = set.toList();
        if (actual.size() != model.cardinality()) {
            throw new AssertionError("member list size disagrees with BitSet cardinality");
        }
        int listIndex = 0;
        for (int expectedId = model.nextSetBit(0); expectedId >= 0;
             expectedId = model.nextSetBit(expectedId + 1)) {
            if (actual.get(listIndex).id() != expectedId) {
                throw new AssertionError("member list is not in ascending model order");
            }
            listIndex++;
        }
    }
}

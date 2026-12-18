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

package de.splatgames.aether.nodes.tree;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * Fuzzes mutable and frozen identity maps against a simple identity reference model.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class NodeMapFuzzTest {

    /**
     * Provides a fixed identity universe addressed by fuzzed indices.
     */
    @NotNull
    private static final Object[] KEYS = createKeys();

    @FuzzTest
    @DisplayName("node map operations agree with an insertion-ordered identity model")
    void operationsAgreeWithReferenceModel(@NotNull final FuzzedDataProvider data) {
        final NodeMap<Object, Integer> map = NodeMap.create();
        final IdentityHashMap<Object, Integer> values = new IdentityHashMap<>();
        final List<Object> order = new ArrayList<>();
        final int operationCount = data.consumeInt(0, 256);
        for (int operation = 0; operation < operationCount; operation++) {
            final Object key = KEYS[data.consumeInt(0, KEYS.length - 1)];
            final int value = data.consumeInt();
            switch (data.consumeInt(0, 5)) {
                case 0 -> {
                    final Integer expected = values.put(key, value);
                    if (expected == null) {
                        order.add(key);
                    }
                    final Integer actual = map.put(key, value);
                    if (!java.util.Objects.equals(expected, actual)) {
                        throw new AssertionError("put previous value disagrees with model");
                    }
                }
                case 1 -> {
                    final Integer expected = values.remove(key);
                    if (expected != null) {
                        order.remove(identityIndex(order, key));
                    }
                    final Integer actual = map.remove(key);
                    if (!java.util.Objects.equals(expected, actual)) {
                        throw new AssertionError("remove value disagrees with model");
                    }
                }
                case 2 -> {
                    final Integer expected = values.get(key);
                    final Integer actual = map.get(key);
                    if (!java.util.Objects.equals(expected, actual)) {
                        throw new AssertionError("get value disagrees with model");
                    }
                }
                case 3 -> {
                    if (!values.containsKey(key)) {
                        values.put(key, value);
                        order.add(key);
                    }
                    final int actual = map.computeIfAbsent(key, ignored -> value);
                    if (actual != values.get(key)) {
                        throw new AssertionError("computed value disagrees with model");
                    }
                }
                case 4 -> {
                    if (map.containsKey(key) != values.containsKey(key)) {
                        throw new AssertionError("containsKey disagrees with model");
                    }
                }
                case 5 -> assertMatchesModel(map.freeze(), values, order);
                default -> throw new AssertionError("generated operation outside expected range");
            }
            assertMatchesModel(map, values, order);
        }
    }

    /**
     * Creates distinct keys without relying on value equality.
     *
     * @return thirty-two fresh key identities
     */
    @NotNull
    private static Object[] createKeys() {
        final Object[] keys = new Object[32];
        for (int index = 0; index < keys.length; index++) {
            keys[index] = new Object();
        }
        return keys;
    }

    /**
     * Finds one key in the reference insertion order by identity.
     *
     * @param order the live reference order
     * @param key the present key
     * @return its zero-based position
     * @throws AssertionError if the model lost a present key
     */
    private static int identityIndex(@NotNull final List<Object> order, @NotNull final Object key) {
        for (int index = 0; index < order.size(); index++) {
            if (sameIdentity(order.get(index), key)) {
                return index;
            }
        }
        throw new AssertionError("reference order lost a present identity key");
    }

    /**
     * Compares every observable map property with the reference model.
     *
     * @param map the map under test
     * @param values expected identity-keyed values
     * @param order expected key insertion order
     */
    private static void assertMatchesModel(@NotNull final NodeMap<Object, Integer> map,
            @NotNull final IdentityHashMap<Object, Integer> values,
            @NotNull final List<Object> order) {
        if (map.size() != values.size() || map.isEmpty() != values.isEmpty()) {
            throw new AssertionError("size or empty state disagrees with model");
        }
        final List<Object> actualOrder = map.keys();
        if (actualOrder.size() != order.size()) {
            throw new AssertionError("key order size disagrees with model");
        }
        for (int index = 0; index < order.size(); index++) {
            final Object expectedKey = order.get(index);
            if (!sameIdentity(expectedKey, actualOrder.get(index))) {
                throw new AssertionError("identity key order disagrees with model");
            }
            if (!java.util.Objects.equals(values.get(expectedKey), map.get(expectedKey))) {
                throw new AssertionError("value disagrees with model");
            }
        }
    }

    /**
     * Compares keys by the map's identity relation.
     *
     * @param first the first key
     * @param second the second key
     * @return {@code true} only for the same object
     */
    // Identity is the collection's explicit key equivalence relation.
    @SuppressWarnings("ReferenceEquality")
    private static boolean sameIdentity(@NotNull final Object first, @NotNull final Object second) {
        return first == second;
    }
}

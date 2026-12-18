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

package de.splatgames.aether.nodes.wasm.type;

import de.splatgames.aether.nodes.wasm.TestHandles;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies symbolic indexed heap types stop at handle identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeapTypeTest {

    @Test
    @DisplayName("indexed heap types use handle identity, hash and bounded debug text")
    void usesHandleIdentity() {
        final TypeHandle handle = TestHandles.type(1, "point");
        final TypeHandle other = TestHandles.type(1, "point");
        final HeapType.Indexed first = new HeapType.Indexed(handle);
        final HeapType.Indexed equal = new HeapType.Indexed(handle);
        final HeapType.Indexed unequal = new HeapType.Indexed(other);

        assertAll(
                () -> assertThat(first.type()).isSameAs(handle),
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(unequal),
                () -> assertThat(first.hashCode()).isEqualTo(handle.hashCode()),
                () -> assertThat(first.toString()).isEqualTo("$point"));
    }

    @Test
    @DisplayName("indexed heap types and containing values spread matching serials across builders")
    void distributesHashesAcrossBuilders() {
        final List<HeapType.Indexed> heapTypes = new ArrayList<>();
        final List<RefType> references = new ArrayList<>();
        final List<FuncType> functions = new ArrayList<>();
        final List<StructType> structures = new ArrayList<>();
        for (long builderId = 0; builderId < 1_000; builderId++) {
            final HeapType.Indexed heapType = new HeapType.Indexed(TestHandles.type(builderId, 0, "same"));
            final RefType reference = new RefType(true, heapType);
            heapTypes.add(heapType);
            references.add(reference);
            functions.add(FuncType.of(List.of(reference), List.of()));
            structures.add(new StructType(List.of(
                    new FieldType(new StorageType.Value(reference), Mutability.CONST))));
        }

        assertAll(
                () -> assertDistinctHashes(heapTypes),
                () -> assertDistinctHashes(references),
                () -> assertDistinctHashes(functions),
                () -> assertDistinctHashes(structures));
    }

    /**
     * Asserts that a deliberately varied value shape does not share any hash values.
     *
     * @param values the values that must have distinct hashes
     */
    private static void assertDistinctHashes(@NotNull final List<?> values) {
        final Set<Integer> hashes = new HashSet<>();
        for (final Object value : values) {
            hashes.add(value.hashCode());
        }
        assertThat(hashes).hasSize(values.size());
    }

    @Test
    @DisplayName("indexed heap types reject a null handle")
    @SuppressWarnings("NullAway")
    void rejectsNullHandle() {
        assertThatNullPointerException()
                .isThrownBy(() -> new HeapType.Indexed(null))
                .withMessage("type");
    }
}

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

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Defines the deterministic hash vocabulary shared by WebAssembly type records.
 *
 * <p>Enum identity hashes are deliberately excluded so equal type values have the same hash in every JVM. References to
 * defined types stop at their symbolic handle and never traverse recursive type graphs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeHashes {

    /**
     * Prevents construction of the package helper.
     */
    private TypeHashes() {
        throw new AssertionError("no instances");
    }

    /**
     * Hashes one value type without enum identity.
     *
     * @param type the value type
     * @return the stable type-family hash
     * @throws NullPointerException if {@code type} is {@code null}
     */
    static int valType(@NotNull final ValType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case NumType number -> 0x10 + number.ordinal();
            case VecType _ -> 0x20;
            case ValType.Bottom _ -> 0x30;
            case RefType reference -> reference.hashCode();
        };
    }

    /**
     * Hashes one heap type without enum or object identity.
     *
     * @param type the heap type
     * @return the stable abstract ordinal or deterministic handle hash
     * @throws NullPointerException if {@code type} is {@code null}
     */
    static int heapType(@NotNull final HeapType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case AbsHeapType abstractType -> 0x40 + abstractType.ordinal();
            case HeapType.Indexed indexed -> indexed.type().hashCode();
        };
    }

    /**
     * Folds a value-type sequence in encounter order.
     *
     * @param types the non-null value types
     * @return an array-style deterministic hash starting at one
     * @throws NullPointerException if {@code types} is {@code null}
     */
    static int valTypes(@NotNull final List<ValType> types) {
        Objects.requireNonNull(types, "types");
        int result = 1;
        for (final ValType type : types) {
            result = 31 * result + valType(type);
        }
        return result;
    }
}

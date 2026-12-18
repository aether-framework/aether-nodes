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

package de.splatgames.aether.nodes.wasm.internal.module;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.wasm.ChicoryOracle;
import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.PackedType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded garbage-collection type graphs through canonical construction and independent validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class GcTypeGraphFuzzTest {

    /**
     * Maximum recursion groups decoded from one input.
     */
    private static final int MAX_GROUPS = 6;

    /**
     * Maximum types decoded into one recursion group.
     */
    private static final int MAX_GROUP_SIZE = 4;

    /**
     * Maximum fields, parameters or results decoded into one composite.
     */
    private static final int MAX_MEMBERS = 3;

    @FuzzTest
    void fuzzTypeGraphs(@NotNull final byte[] data) {
        final ModuleState state = new ModuleState(WasmFeatures.wasm3());
        try {
            applyRecipe(state, data);
        } catch (final WasmBuildException expectedRejection) {
            return;
        }
        final int canonicalTypes = state.typeCount();

        applyRecipe(state, data);

        assertThat(state.typeCount()).isEqualTo(canonicalTypes);
        assertThat(ChicoryOracle.validationError(state.build().bytes())).isNull();
    }

    /**
     * Decodes and declares one bounded type-graph recipe.
     *
     * @param state destination module state
     * @param data raw recipe bytes
     */
    private static void applyRecipe(@NotNull final ModuleState state,
            @NotNull final byte[] data) {
        final ByteBuffer input = ByteBuffer.wrap(data);
        final List<TypeHandle> handles = new ArrayList<>();
        final int groupCount = 1 + next(input) % MAX_GROUPS;
        for (int groupIndex = 0; groupIndex < groupCount; groupIndex++) {
            final int currentGroup = groupIndex;
            final int groupSize = 1 + next(input) % MAX_GROUP_SIZE;
            state.recGroup(group -> {
                final int groupStart = handles.size();
                for (int position = 0; position < groupSize; position++) {
                    handles.add(group.reserve("g" + currentGroup + "t" + position));
                }
                for (int position = 0; position < groupSize; position++) {
                    final TypeHandle handle = handles.get(groupStart + position);
                    final int kind = next(input) % 3;
                    final boolean isFinal = (next(input) & 1) != 0;
                    final List<TypeHandle> supertypes = decodeSupertype(input, handles, groupStart + position);
                    final CompositeType composite = decodeComposite(input, handles, kind);
                    group.define(handle, isFinal, supertypes, composite);
                }
            });
        }
    }

    /**
     * Decodes zero or one earlier declared supertype.
     *
     * @param input recipe source
     * @param handles all reserved handles through the current group
     * @param earlierCount number of positions earlier than the current type
     * @return an empty or singleton supertype list
     */
    @NotNull
    private static List<TypeHandle> decodeSupertype(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles,
            final int earlierCount) {
        if (earlierCount == 0 || (next(input) & 1) == 0) {
            return List.of();
        }
        return List.of(handles.get(next(input) % earlierCount));
    }

    /**
     * Decodes one function, structure or array composite.
     *
     * @param input recipe source
     * @param handles all reserved handles available to recursive references
     * @param kind zero for function, one for structure, two for array
     * @return decoded composite
     */
    @NotNull
    private static CompositeType decodeComposite(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles,
            final int kind) {
        return switch (kind) {
            case 0 -> new FuncType(decodeValues(input, handles), decodeValues(input, handles));
            case 1 -> new StructType(decodeFields(input, handles));
            case 2 -> new ArrayType(decodeField(input, handles));
            default -> throw new AssertionError("unreachable composite selector " + kind);
        };
    }

    /**
     * Decodes up to three value types.
     *
     * @param input recipe source
     * @param handles handles available to indexed references
     * @return immutable value-type list
     */
    @NotNull
    private static List<ValType> decodeValues(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles) {
        final int count = next(input) % (MAX_MEMBERS + 1);
        final List<ValType> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            values.add(decodeValue(input, handles));
        }
        return List.copyOf(values);
    }

    /**
     * Decodes up to three structure fields.
     *
     * @param input recipe source
     * @param handles handles available to indexed references
     * @return immutable field list
     */
    @NotNull
    private static List<FieldType> decodeFields(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles) {
        final int count = next(input) % (MAX_MEMBERS + 1);
        final List<FieldType> fields = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            fields.add(decodeField(input, handles));
        }
        return List.copyOf(fields);
    }

    /**
     * Decodes one field with value or packed storage and either mutability.
     *
     * @param input recipe source
     * @param handles handles available to indexed references
     * @return decoded field
     */
    @NotNull
    private static FieldType decodeField(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles) {
        final int storageSelector = next(input) % 4;
        final StorageType storage = switch (storageSelector) {
            case 0 -> new StorageType.Value(NumType.I32);
            case 1 -> new StorageType.Packed(PackedType.I8);
            case 2 -> new StorageType.Value(RefType.ANYREF);
            case 3 -> new StorageType.Value(indexedReference(input, handles));
            default -> throw new AssertionError("unreachable storage selector " + storageSelector);
        };
        final Mutability mutability = (next(input) & 1) == 0 ? Mutability.CONST : Mutability.VAR;
        return new FieldType(storage, mutability);
    }

    /**
     * Decodes one legal function value type.
     *
     * @param input recipe source
     * @param handles handles available to indexed references
     * @return decoded value type
     */
    @NotNull
    private static ValType decodeValue(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles) {
        return switch (next(input) % 3) {
            case 0 -> NumType.I32;
            case 1 -> RefType.ANYREF;
            case 2 -> indexedReference(input, handles);
            default -> throw new AssertionError("unreachable value selector");
        };
    }

    /**
     * Decodes a nullable reference to an earlier group or any position of the current group.
     *
     * @param input recipe source
     * @param handles available type handles
     * @return indexed nullable reference
     */
    @NotNull
    private static RefType indexedReference(@NotNull final ByteBuffer input,
            @NotNull final List<TypeHandle> handles) {
        final TypeHandle target = handles.get(next(input) % handles.size());
        return new RefType(true, new HeapType.Indexed(target));
    }

    /**
     * Reads one unsigned selector byte, using zero after input exhaustion.
     *
     * @param input recipe source
     * @return unsigned byte or zero
     */
    private static int next(@NotNull final ByteBuffer input) {
        return input.hasRemaining() ? Byte.toUnsignedInt(input.get()) : 0;
    }
}

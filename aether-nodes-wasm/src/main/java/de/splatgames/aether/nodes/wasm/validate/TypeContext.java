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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.feature.WasmLimits;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedRecGroup;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedType;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.HeapLattice;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.ArrayType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.FieldType;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.Mutability;
import de.splatgames.aether.nodes.wasm.type.NumType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Resolves, canonicalizes and checks one decoded module's recursive type definitions.
 *
 * <p>Mirrors the canonical keys and subtype rules of {@code TypeRegistry}; a type-system rule changed in one is changed
 * in the other. Flat arrays make indexed lookups constant-time, and subtype walks are bounded by the configured maximum
 * depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TypeContext {

    /**
     * Receives type validation diagnostics, hard limits and work charges from the module driver.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Reporter {

        /**
         * Records one invalid module-type detail.
         *
         * @param offset module-absolute type offset
         * @param detail stable bounded detail
         */
        void invalid(final int offset, @NotNull final String detail);

        /**
         * Records a validation-level feature requirement.
         *
         * @param offset module-absolute type offset
         * @param construct stable construct description
         * @param feature required feature
         */
        void feature(final int offset,
                @NotNull final String construct,
                @NotNull final WasmFeature feature);

        /**
         * Records a hard validator limit and stops validation.
         *
         * @param offset module-absolute type offset
         * @param limit stable limit label
         * @param actual measured value
         * @param maximum configured maximum
         */
        void limit(final int offset,
                @NotNull final String limit,
                final long actual,
                final long maximum);

        /**
         * Checks one JavaScript-interface implementation limit.
         *
         * @param kind independently suppressed limit kind
         * @param actual measured value
         * @param maximum configured maximum
         * @param offset module-absolute first offending offset
         */
        void webLimit(@NotNull final LimitChecks.Kind kind,
                final long actual,
                final long maximum,
                final int offset);

        /**
         * Charges bounded cancellation work.
         *
         * @param amount positive work units
         */
        void tick(final long amount);
    }

    /**
     * Decoded module used to resolve decoder-owned handles.
     */
    @NotNull
    private final DecodedModule module;

    /**
     * Composite at each flattened type index.
     */
    private final CompositeType @NotNull [] composites;

    /**
     * Stable decoder-owned handle at each flattened type index.
     */
    private final TypeHandle @NotNull [] handles;

    /**
     * Smallest flattened index of each structurally equal recursive type.
     */
    private final int @NotNull [] canonical;

    /**
     * Direct declared supertype index, or {@code -1}.
     */
    private final int @NotNull [] superIndices;

    /**
     * Declared subtype-chain depth with a root at zero.
     */
    private final int @NotNull [] depths;

    /**
     * Whether each type prohibits subtyping.
     */
    private final boolean @NotNull [] finalTypes;

    /**
     * Abstract-lattice classification of each composite.
     */
    private final HeapLattice.DefinedKind @NotNull [] kinds;

    /**
     * Builds and validates every recursion group in module order.
     *
     * @param module decoded module
     * @param features selected validation feature profile
     * @param limits selected implementation-limit profile
     * @param reporter module validation driver
     * @throws NullPointerException if an argument is {@code null}
     */
    TypeContext(@NotNull final DecodedModule module,
            @NotNull final WasmFeatures features,
            @NotNull final WasmLimits limits,
            @NotNull final Reporter reporter) {
        this.module = Objects.requireNonNull(module, "module");
        Objects.requireNonNull(features, "features");
        Objects.requireNonNull(limits, "limits");
        Objects.requireNonNull(reporter, "reporter");
        final int count = module.types().size();
        this.composites = new CompositeType[count];
        this.handles = new TypeHandle[count];
        this.canonical = new int[count];
        this.superIndices = new int[count];
        this.depths = new int[count];
        this.finalTypes = new boolean[count];
        this.kinds = new HeapLattice.DefinedKind[count];
        Arrays.fill(this.superIndices, -1);
        final Map<GroupKey, Integer> groups = new HashMap<>();
        for (final DecodedRecGroup group : module.recGroups()) {
            buildGroup(group, features, limits, reporter, groups);
        }
    }

    /**
     * Resolves, checks and canonicalizes one recursion group.
     *
     * @param group decoded group
     * @param features selected features
     * @param limits selected limits
     * @param reporter validation driver
     * @param groups earlier canonical group keys
     */
    private void buildGroup(@NotNull final DecodedRecGroup group,
            @NotNull final WasmFeatures features,
            @NotNull final WasmLimits limits,
            @NotNull final Reporter reporter,
            @NotNull final Map<GroupKey, Integer> groups) {
        final int first = group.firstTypeIndex();
        final int visible = first + group.types().size();
        reporter.tick(1L + group.types().size());
        reporter.webLimit(
                LimitChecks.Kind.RECURSION_GROUP_SIZE,
                group.types().size(),
                limits.maxRecGroupSize(),
                group.offset());
        for (final DecodedType type : group.types()) {
            final int index = type.index();
            final CompositeType composite = type.composite();
            this.composites[index] = composite;
            this.handles[index] = type.handle();
            this.finalTypes[index] = type.isFinal();
            this.kinds[index] = HeapLattice.DefinedKind.of(composite);
            reporter.tick(1L + valuePositionCount(composite));
            checkCompositeLimits(type, composite, limits, reporter);
            resolveSupertype(type, visible, limits, reporter);
            final long unknown = checkComposite(composite, visible);
            if (unknown >= 0) {
                reporter.invalid(type.offset(), "type " + index + ": unknown type " + unknown);
            }
            if (composite instanceof final FuncType function
                    && function.results().size() > 1
                    && !features.has(WasmFeature.MULTI_VALUE)) {
                reporter.feature(
                        type.offset(), "function type with multiple results", WasmFeature.MULTI_VALUE);
            }
        }
        final GroupKey key = groupKey(group, first, visible);
        final Integer equalFirst = groups.get(key);
        if (equalFirst == null) {
            groups.put(key, first);
            for (int offset = 0; offset < group.types().size(); offset++) {
                this.canonical[first + offset] = first + offset;
            }
        } else {
            for (int offset = 0; offset < group.types().size(); offset++) {
                this.canonical[first + offset] = this.canonical[equalFirst + offset];
            }
        }
        for (final DecodedType type : group.types()) {
            final int index = type.index();
            final int superIndex = this.superIndices[index];
            if (superIndex >= 0 && !matchesComposite(this.composites[index], this.composites[superIndex])) {
                reporter.invalid(
                        type.offset(), "type " + index + " does not match its supertype " + superIndex);
            }
        }
    }

    /**
     * Resolves and validates the optional single declared supertype of one definition.
     *
     * @param type decoded type definition
     * @param visible exclusive type count visible to its recursion group
     * @param limits selected limits
     * @param reporter validation driver
     */
    private void resolveSupertype(@NotNull final DecodedType type,
            final int visible,
            @NotNull final WasmLimits limits,
            @NotNull final Reporter reporter) {
        final int index = type.index();
        final List<TypeHandle> supertypes = type.supertypes();
        if (supertypes.isEmpty()) {
            return;
        }
        if (supertypes.size() > 1) {
            reporter.invalid(
                    type.offset(),
                    "type " + index + " declares " + supertypes.size() + " supertypes; at most one is allowed");
            return;
        }
        final long rawSuper = this.module.typeIndex(supertypes.getFirst());
        if (rawSuper < 0 || rawSuper >= visible) {
            reporter.invalid(type.offset(), "type " + index + ": unknown type " + unsignedIndex(rawSuper));
            return;
        }
        final int superIndex = (int) rawSuper;
        if (superIndex >= index) {
            reporter.invalid(
                    type.offset(),
                    "type " + index + ": supertype " + superIndex + " must be defined before its subtype");
            return;
        }
        if (this.finalTypes[superIndex]) {
            reporter.invalid(type.offset(), "type " + index + ": supertype " + superIndex + " is final");
            return;
        }
        this.superIndices[index] = superIndex;
        final int depth = this.depths[superIndex] + 1;
        this.depths[index] = depth;
        if (depth > limits.maxSubtypeDepth()) {
            reporter.limit(type.offset(), "subtype depth", depth, limits.maxSubtypeDepth());
        }
    }

    /**
     * Returns a stable unsigned rendering for a raw handle index.
     *
     * @param index raw resolved index, with {@code -1} reserved for a foreign handle
     * @return non-negative decimal rendering
     */
    @NotNull
    private static String unsignedIndex(final long index) {
        return index < 0 ? Long.toUnsignedString(index) : Long.toString(index);
    }

    /**
     * Checks function arities or structure width against the implementation profile.
     *
     * @param type decoded type carrying the problem offset
     * @param composite decoded composite definition
     * @param limits selected implementation limits
     * @param reporter validation driver
     */
    private static void checkCompositeLimits(@NotNull final DecodedType type,
            @NotNull final CompositeType composite,
            @NotNull final WasmLimits limits,
            @NotNull final Reporter reporter) {
        switch (composite) {
            case final FuncType function -> {
                reporter.webLimit(
                        LimitChecks.Kind.FUNCTION_PARAMETERS,
                        function.params().size(),
                        limits.maxParams(),
                        type.offset());
                reporter.webLimit(
                        LimitChecks.Kind.FUNCTION_RESULTS,
                        function.results().size(),
                        limits.maxResults(),
                        type.offset());
            }
            case final StructType structure -> reporter.webLimit(
                    LimitChecks.Kind.STRUCT_FIELDS,
                    structure.fields().size(),
                    limits.maxStructFields(),
                    type.offset());
            case final ArrayType _ -> {
                // Arrays have one element and no separate width limit.
            }
        }
    }

    /**
     * Counts value-type positions for cancellation accounting.
     *
     * @param composite decoded composite
     * @return parameters plus results, fields, or one array element
     */
    private static int valuePositionCount(@NotNull final CompositeType composite) {
        return switch (composite) {
            case final FuncType function -> function.params().size() + function.results().size();
            case final StructType structure -> structure.fields().size();
            case final ArrayType _ -> 1;
        };
    }

    /**
     * Returns the first undefined indexed reference in a composite.
     *
     * @param composite decoded composite
     * @param visible exclusive visible type count
     * @return the first undefined unsigned index, or {@code -1}
     */
    private long checkComposite(@NotNull final CompositeType composite, final int visible) {
        return switch (composite) {
            case final FuncType function -> {
                long unknown = checkTypes(function.params(), visible);
                if (unknown < 0) {
                    unknown = checkTypes(function.results(), visible);
                }
                yield unknown;
            }
            case final StructType structure -> checkFields(structure.fields(), visible);
            case final ArrayType array -> checkStorage(array.element().storage(), visible);
        };
    }

    /**
     * Returns the first undefined indexed reference in a value-type list.
     *
     * @param types value types in declaration order
     * @param visible exclusive visible type count
     * @return the first undefined unsigned index, or {@code -1}
     */
    private long checkTypes(@NotNull final List<ValType> types, final int visible) {
        for (final ValType type : types) {
            final long unknown = checkValType(type, visible);
            if (unknown >= 0) {
                return unknown;
            }
        }
        return -1;
    }

    /**
     * Returns the first undefined indexed reference in aggregate fields.
     *
     * @param fields aggregate fields in declaration order
     * @param visible exclusive visible type count
     * @return the first undefined unsigned index, or {@code -1}
     */
    private long checkFields(@NotNull final List<FieldType> fields, final int visible) {
        for (final FieldType field : fields) {
            final long unknown = checkStorage(field.storage(), visible);
            if (unknown >= 0) {
                return unknown;
            }
        }
        return -1;
    }

    /**
     * Returns an undefined indexed reference from one field storage type.
     *
     * @param storage packed or value storage
     * @param visible exclusive visible type count
     * @return the undefined unsigned index, or {@code -1}
     */
    private long checkStorage(@NotNull final StorageType storage, final int visible) {
        return switch (storage) {
            case final StorageType.Packed _ -> -1;
            case final StorageType.Value value -> checkValType(value.type(), visible);
        };
    }

    /**
     * Returns an undefined indexed reference from one value type.
     *
     * @param type candidate value type
     * @param visible exclusive visible type count
     * @return the undefined unsigned index, or {@code -1}
     */
    long checkValType(@NotNull final ValType type, final int visible) {
        if (type instanceof final RefType reference
                && reference.heapType() instanceof final HeapType.Indexed indexed) {
            final long index = this.module.typeIndex(indexed.type());
            if (index < 0 || index >= visible) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Maps a decoder-owned handle to its raw unsigned type index.
     *
     * @param handle decoded type handle
     * @return raw unsigned index, or {@code -1} for a foreign handle
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    long typeIndex(@NotNull final TypeHandle handle) {
        return this.module.typeIndex(Objects.requireNonNull(handle, "handle"));
    }

    /**
     * Creates the structural canonical key of one recursion group.
     *
     * @param group decoded recursion group
     * @param first first flattened group index
     * @param visible exclusive visible group index
     * @return content-comparable key
     */
    @NotNull
    private GroupKey groupKey(@NotNull final DecodedRecGroup group, final int first, final int visible) {
        final ByteSink key = new ByteSink();
        key.u32(group.types().size());
        for (final DecodedType type : group.types()) {
            key.u8(type.isFinal() ? 1 : 0).u32(type.supertypes().size());
            for (final TypeHandle supertype : type.supertypes()) {
                writeTypeReference(key, this.module.typeIndex(supertype), first, visible);
            }
            writeComposite(key, type.composite(), first, visible);
        }
        return new GroupKey(key.toByteArray());
    }

    /**
     * Writes one composite into a prefix-free structural key.
     *
     * @param key destination key bytes
     * @param type decoded composite
     * @param first first flattened group index
     * @param visible exclusive visible group index
     */
    private void writeComposite(@NotNull final ByteSink key,
            @NotNull final CompositeType type,
            final int first,
            final int visible) {
        switch (type) {
            case final FuncType function -> {
                key.u8(0x60).u32(function.params().size());
                for (final ValType parameter : function.params()) {
                    writeValType(key, parameter, first, visible);
                }
                key.u32(function.results().size());
                for (final ValType result : function.results()) {
                    writeValType(key, result, first, visible);
                }
            }
            case final StructType structure -> {
                key.u8(0x5F).u32(structure.fields().size());
                for (final FieldType field : structure.fields()) {
                    writeField(key, field, first, visible);
                }
            }
            case final ArrayType array -> {
                key.u8(0x5E);
                writeField(key, array.element(), first, visible);
            }
        }
    }

    /**
     * Writes one aggregate field into a structural key.
     *
     * @param key destination key bytes
     * @param field decoded field
     * @param first first flattened group index
     * @param visible exclusive visible group index
     */
    private void writeField(@NotNull final ByteSink key,
            @NotNull final FieldType field,
            final int first,
            final int visible) {
        switch (field.storage()) {
            case final StorageType.Packed packed -> key.u8(packed.type().byteCode());
            case final StorageType.Value value -> writeValType(key, value.type(), first, visible);
        }
        key.u8(field.mutability() == Mutability.CONST ? 0 : 1);
    }

    /**
     * Writes one value type using long-form references for canonical stability.
     *
     * @param key destination key bytes
     * @param type decoded value type
     * @param first first flattened group index
     * @param visible exclusive visible group index
     * @throws IllegalStateException if a decoded type contains the stack-only bottom marker
     */
    private void writeValType(@NotNull final ByteSink key,
            @NotNull final ValType type,
            final int first,
            final int visible) {
        switch (type) {
            case final NumType numeric -> key.u8(numeric.byteCode());
            case final VecType vector -> key.u8(vector.byteCode());
            case final RefType reference -> {
                key.u8(reference.nullable() ? 0x63 : 0x64);
                writeHeapType(key, reference.heapType(), first, visible);
            }
            case ValType.Bottom.INSTANCE -> throw new IllegalStateException(
                    "decoded type contains the stack-only bottom marker");
        }
    }

    /**
     * Writes one abstract heap type or indexed reference into a structural key.
     *
     * @param key destination key bytes
     * @param type decoded heap type
     * @param first first flattened group index
     * @param visible exclusive visible group index
     */
    private void writeHeapType(@NotNull final ByteSink key,
            @NotNull final HeapType type,
            final int first,
            final int visible) {
        switch (type) {
            case final AbsHeapType abstractType -> key.u8(0).u8(abstractType.byteCode());
            case final HeapType.Indexed indexed ->
                    writeTypeReference(key, this.module.typeIndex(indexed.type()), first, visible);
        }
    }

    /**
     * Writes a local position, earlier canonical id or undefined raw index.
     *
     * @param key destination key bytes
     * @param index raw resolved type index
     * @param first first flattened group index
     * @param visible exclusive visible group index
     */
    private void writeTypeReference(@NotNull final ByteSink key,
            final long index,
            final int first,
            final int visible) {
        if (index >= first && index < visible) {
            key.u8(1).u32(index - first);
        } else if (index >= 0 && index < first) {
            key.u8(2).u32(this.canonical[(int) index]);
        } else {
            key.u8(3).u32(index < 0 ? 0xFFFF_FFFFL : index);
        }
    }

    /**
     * Tests WebAssembly value-type subtyping over canonical decoded definitions.
     *
     * @param sub actual type
     * @param sup expected type
     * @return whether {@code sub} is usable as {@code sup}
     * @throws NullPointerException if either type is {@code null}
     */
    boolean matches(@NotNull final ValType sub, @NotNull final ValType sup) {
        Objects.requireNonNull(sub, "sub");
        Objects.requireNonNull(sup, "sup");
        if (sub == ValType.Bottom.INSTANCE) {
            return true;
        }
        if (sub instanceof final RefType subReference && sup instanceof final RefType supReference) {
            return (!subReference.nullable() || supReference.nullable())
                    && matchesHeap(subReference.heapType(), supReference.heapType());
        }
        return sub.equals(sup);
    }

    /**
     * Tests heap-type subtyping without comparing decoder handles for indexed equality.
     *
     * @param sub actual heap type
     * @param sup expected heap type
     * @return whether {@code sub} is below {@code sup}
     */
    private boolean matchesHeap(@NotNull final HeapType sub, @NotNull final HeapType sup) {
        if (sub instanceof final AbsHeapType subAbstract && sup instanceof final AbsHeapType supAbstract) {
            return HeapLattice.matchesAbstract(subAbstract, supAbstract);
        }
        if (sub instanceof final HeapType.Indexed subIndexed && sup instanceof final AbsHeapType supAbstract) {
            final int subIndex = definedIndex(subIndexed);
            return subIndex >= 0 && HeapLattice.definedMatchesAbstract(this.kinds[subIndex], supAbstract);
        }
        if (sub instanceof final AbsHeapType subAbstract && sup instanceof final HeapType.Indexed supIndexed) {
            final int supIndex = definedIndex(supIndexed);
            return supIndex >= 0 && HeapLattice.abstractMatchesDefined(subAbstract, this.kinds[supIndex]);
        }
        final int subIndex = definedIndex((HeapType.Indexed) sub);
        final int supIndex = definedIndex((HeapType.Indexed) sup);
        if (subIndex < 0 || supIndex < 0) {
            return false;
        }
        int steps = this.depths[subIndex] - this.depths[supIndex];
        if (steps < 0) {
            return false;
        }
        int current = subIndex;
        while (steps > 0 && current >= 0) {
            current = this.superIndices[current];
            steps--;
        }
        return current >= 0 && this.canonical[current] == this.canonical[supIndex];
    }

    /**
     * Maps one decoder-owned indexed heap to a defined array position.
     *
     * @param indexed indexed heap type
     * @return defined index, or {@code -1}
     */
    private int definedIndex(@NotNull final HeapType.Indexed indexed) {
        final long index = this.module.typeIndex(indexed.type());
        return index >= 0 && index < this.composites.length && this.composites[(int) index] != null
                ? (int) index
                : -1;
    }

    /**
     * Tests kind-specific composite subtyping for one declared edge.
     *
     * @param sub subtype composite
     * @param sup supertype composite
     * @return whether the declared edge is valid
     */
    private boolean matchesComposite(@NotNull final CompositeType sub, @NotNull final CompositeType sup) {
        if (sub instanceof final FuncType subFunction && sup instanceof final FuncType supFunction) {
            return matchesFunction(subFunction, supFunction);
        }
        if (sub instanceof final StructType subStructure && sup instanceof final StructType supStructure) {
            if (subStructure.fields().size() < supStructure.fields().size()) {
                return false;
            }
            for (int index = 0; index < supStructure.fields().size(); index++) {
                if (!matchesField(subStructure.fields().get(index), supStructure.fields().get(index))) {
                    return false;
                }
            }
            return true;
        }
        if (sub instanceof final ArrayType subArray && sup instanceof final ArrayType supArray) {
            return matchesField(subArray.element(), supArray.element());
        }
        return false;
    }

    /**
     * Tests covariance for immutable fields and invariance for mutable fields.
     *
     * @param sub subtype field
     * @param sup supertype field
     * @return whether the field relation is valid
     */
    private boolean matchesField(@NotNull final FieldType sub, @NotNull final FieldType sup) {
        if (sub.mutability() != sup.mutability() || !matchesStorage(sub.storage(), sup.storage())) {
            return false;
        }
        return sub.mutability() == Mutability.CONST || matchesStorage(sup.storage(), sub.storage());
    }

    /**
     * Tests packed identity or value-type subtyping between two field storage positions.
     *
     * @param sub subtype storage
     * @param sup supertype storage
     * @return whether the storage relation is valid
     */
    private boolean matchesStorage(@NotNull final StorageType sub, @NotNull final StorageType sup) {
        if (sub instanceof final StorageType.Packed subPacked
                && sup instanceof final StorageType.Packed supPacked) {
            return subPacked.type() == supPacked.type();
        }
        if (sub instanceof final StorageType.Value subValue
                && sup instanceof final StorageType.Value supValue) {
            return matches(subValue.type(), supValue.type());
        }
        return false;
    }

    /**
     * Tests function parameter contravariance and result covariance.
     *
     * @param sub subtype function
     * @param sup supertype function
     * @return whether the function relation is valid
     */
    private boolean matchesFunction(@NotNull final FuncType sub, @NotNull final FuncType sup) {
        if (sub.params().size() != sup.params().size() || sub.results().size() != sup.results().size()) {
            return false;
        }
        for (int index = 0; index < sub.params().size(); index++) {
            if (!matches(sup.params().get(index), sub.params().get(index))) {
                return false;
            }
        }
        for (int index = 0; index < sub.results().size(); index++) {
            if (!matches(sub.results().get(index), sup.results().get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns a function composite by unsigned type index.
     *
     * @param index raw unsigned type index
     * @return function type, or {@code null} for an undefined or differently shaped type
     */
    @Nullable
    FuncType functionType(final long index) {
        return composite(index) instanceof final FuncType function ? function : null;
    }

    /**
     * Returns a structure composite by unsigned type index.
     *
     * @param index raw unsigned type index
     * @return structure type, or {@code null} for an undefined or differently shaped type
     */
    @Nullable
    StructType structType(final long index) {
        return composite(index) instanceof final StructType structure ? structure : null;
    }

    /**
     * Returns an array composite by unsigned type index.
     *
     * @param index raw unsigned type index
     * @return array type, or {@code null} for an undefined or differently shaped type
     */
    @Nullable
    ArrayType arrayType(final long index) {
        return composite(index) instanceof final ArrayType array ? array : null;
    }

    /**
     * Returns one composite or {@code null} for an undefined unsigned index.
     *
     * @param index raw unsigned type index
     * @return defined composite or {@code null}
     */
    @Nullable
    private CompositeType composite(final long index) {
        return index >= 0 && index < this.composites.length ? this.composites[(int) index] : null;
    }

    /**
     * Builds a reference to one defined decoded type.
     *
     * @param index defined flattened type index
     * @param nullable whether null is accepted
     * @return reference carrying the decoder-owned stable handle
     * @throws IllegalArgumentException if {@code index} is undefined
     */
    @NotNull
    RefType reference(final long index, final boolean nullable) {
        if (index < 0 || index >= this.handles.length) {
            throw new IllegalArgumentException("undefined type index " + index);
        }
        return new RefType(nullable, new HeapType.Indexed(this.handles[(int) index]));
    }

    /**
     * Converts field storage to its operand-stack value type.
     *
     * @param storage packed or value storage
     * @return {@code i32} for packed storage or the full value type
     * @throws NullPointerException if {@code storage} is {@code null}
     */
    @NotNull
    static ValType unpack(@NotNull final StorageType storage) {
        return switch (Objects.requireNonNull(storage, "storage")) {
            case final StorageType.Packed _ -> NumType.I32;
            case final StorageType.Value value -> value.type();
        };
    }

    /**
     * Reports whether one field storage position has a default value.
     *
     * @param storage packed or value storage
     * @return whether default construction is valid
     * @throws NullPointerException if {@code storage} is {@code null}
     */
    static boolean isDefaultable(@NotNull final StorageType storage) {
        return switch (Objects.requireNonNull(storage, "storage")) {
            case final StorageType.Packed _ -> true;
            case final StorageType.Value value -> value.type().isDefaultable();
        };
    }

    /**
     * Returns the root of the hierarchy containing one heap type.
     *
     * @param heap abstract or defined heap type
     * @return {@code any}, {@code func}, {@code extern} or {@code exn}
     * @throws NullPointerException if {@code heap} is {@code null}
     * @throws IllegalArgumentException if an indexed heap type is undefined
     */
    @NotNull
    AbsHeapType topOf(@NotNull final HeapType heap) {
        return switch (Objects.requireNonNull(heap, "heap")) {
            case final AbsHeapType abstractType -> HeapLattice.top(abstractType);
            case final HeapType.Indexed indexed -> {
                final int index = definedIndex(indexed);
                if (index < 0) {
                    throw new IllegalArgumentException("undefined indexed heap type");
                }
                yield HeapLattice.top(this.kinds[index]);
            }
        };
    }

    /**
     * Returns the smallest index of the structurally equal canonical definition.
     *
     * @param index defined flattened type index
     * @return canonical flattened index
     */
    int canonicalId(final int index) {
        return this.canonical[index];
    }

    /**
     * Returns the number of flattened type definitions.
     *
     * @return type count
     */
    int size() {
        return this.composites.length;
    }

    /**
     * Compares a recursion-group key by structural bytes and caches its content hash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class GroupKey implements Comparable<GroupKey> {

        /**
         * Prefix-free structural bytes.
         */
        private final byte @NotNull [] bytes;

        /**
         * Cached content hash.
         */
        private final int hashCode;

        /**
         * Creates one immutable content key.
         *
         * @param bytes complete key bytes
         */
        GroupKey(@NotNull final byte @NotNull [] bytes) {
            this.bytes = bytes;
            this.hashCode = Arrays.hashCode(bytes);
        }

        /**
         * Compares structural key bytes.
         *
         * @param other candidate key
         * @return whether both keys carry equal bytes
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other
                    || other instanceof final GroupKey that && Arrays.equals(this.bytes, that.bytes);
        }

        /**
         * Returns the cached structural content hash.
         *
         * @return deterministic content hash
         */
        @Override
        public int hashCode() {
            return this.hashCode;
        }

        /**
         * Orders keys by their complete structural bytes to retain logarithmic hash-bin lookup under collisions.
         *
         * @param other key to compare
         * @return a negative, zero or positive value according to the byte ordering
         * @throws NullPointerException if {@code other} is {@code null}
         */
        @Override
        public int compareTo(@NotNull final GroupKey other) {
            return Arrays.compare(this.bytes, Objects.requireNonNull(other, "other").bytes);
        }
    }
}

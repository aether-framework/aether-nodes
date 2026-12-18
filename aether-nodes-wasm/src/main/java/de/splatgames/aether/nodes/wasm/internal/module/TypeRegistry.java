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

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import de.splatgames.aether.nodes.wasm.debug.NameMap;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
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
import de.splatgames.aether.nodes.wasm.type.RecGroupBuilder;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.StorageType;
import de.splatgames.aether.nodes.wasm.type.StructType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * Owns canonical defined types, recursion groups, feature checks and binary type encoding for one module builder.
 *
 * <p>Canonical keys distinguish references to positions in the same recursion group from references to earlier
 * committed type indices. The registry is confined to its module state and is not thread-safe.
 *
 * <p>Its canonical keys and subtype rules mirror {@code TypeContext}; a type-system rule changed in one is changed in
 * the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeRegistry {

    /**
     * Largest subtype-chain depth accepted by web engines.
     */
    static final int MAX_SUBTYPE_DEPTH = 63;

    /**
     * Identifier used to reject handles from another module builder.
     */
    private final long builderId;

    /**
     * Explicit WebAssembly feature profile.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Cross-kind serial source owned by the module state.
     */
    @NotNull
    private final IntSupplier serials;

    /**
     * Monitor shared with module-state reads of open recursion-group handles.
     */
    @NotNull
    private final Object lock;

    /**
     * Canonical groups in first-registration order.
     */
    @NotNull
    private final LinkedHashMap<GroupKey, Group> canonicalGroups = new LinkedHashMap<>();

    /**
     * Committed canonical type definitions in type-index order.
     */
    @NotNull
    private final List<TypeInfo> typesByIndex = new ArrayList<>();

    /**
     * Explicit recursion-group names parallel to canonical type indices; interned types carry {@code null}.
     */
    @NotNull
    private final List<String> explicitNamesByIndex = new ArrayList<>();

    /**
     * Owned committed handles, including aliases, by builder-local serial.
     */
    @NotNull
    private final Map<Integer, TypeInfo> committedBySerial = new HashMap<>();

    /**
     * Handles reserved by currently open drafts, used for actionable lifecycle failures.
     */
    @NotNull
    private final Map<Integer, GroupDraft> openBySerial = new HashMap<>();

    /**
     * Creates an empty type space for one module builder.
     *
     * @param builderId the owning builder identifier
     * @param features the enabled feature set
     * @param serials the shared cross-kind serial source
     * @throws NullPointerException if {@code features} or {@code serials} is {@code null}
     */
    public TypeRegistry(final long builderId,
            @NotNull final WasmFeatures features,
            @NotNull final IntSupplier serials) {
        this(builderId, features, serials, new Object());
    }

    /**
     * Creates an empty type space using the module-state monitor for every open-draft access.
     *
     * @param builderId the owning builder identifier
     * @param features the enabled feature set
     * @param serials the shared cross-kind serial source
     * @param lock the monitor guarding module state and open-draft lookups
     * @throws NullPointerException if {@code features}, {@code serials} or {@code lock} is {@code null}
     */
    public TypeRegistry(final long builderId,
            @NotNull final WasmFeatures features,
            @NotNull final IntSupplier serials,
            @NotNull final Object lock) {
        this.builderId = builderId;
        this.features = Objects.requireNonNull(features, "features");
        this.serials = Objects.requireNonNull(serials, "serials");
        this.lock = Objects.requireNonNull(lock, "lock");
    }

    /**
     * Returns the identity-stable canonical handle for a function type.
     *
     * @param type the function type to validate and intern
     * @return the first handle registered for the canonical singleton group
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if a declared position is bottom
     * @throws WasmBuildException if a referenced type is invalid, a feature is disabled or a counter is exhausted
     */
    @NotNull
    public TypeHandle internFunctionType(@NotNull final FuncType type) {
        Objects.requireNonNull(type, "type");
        requireFuncType(type, type.toString());
        final GroupKey key = singletonKey(type);
        final Group existing = this.canonicalGroups.get(key);
        if (existing != null) {
            return existing.types().getFirst().handle();
        }

        ensureTypeCapacity(1);
        final TypeHandle handle = new TypeHandle(this.builderId, nextSerial(), type.toString());
        final int index = this.typesByIndex.size();
        final TypeInfo info = new TypeInfo(handle, type, true, -1, 0, index);
        final Group group = new Group(index, List.of(info));
        this.canonicalGroups.put(key, group);
        this.typesByIndex.add(info);
        this.explicitNamesByIndex.add(null);
        this.committedBySerial.put(handle.serial(), info);
        return handle;
    }

    /**
     * Opens an uncommitted recursion group.
     *
     * @return a new owner-thread-confined draft
     * @throws WasmBuildException if garbage collection is disabled
     */
    @NotNull
    GroupDraft openGroup() {
        requireFeature("a recursion group", WasmFeature.GC);
        return new GroupDraft();
    }

    /**
     * Canonicalizes and atomically commits one completed recursion-group draft.
     *
     * @param draft the open draft created by this registry
     * @return the draft handles in reservation order, including aliases
     * @throws NullPointerException if {@code draft} is {@code null}
     * @throws IllegalStateException if the draft is closed
     * @throws WasmBuildException if the group is invalid, called from another thread or belongs to another registry
     */
    @NotNull
    @Unmodifiable
    List<TypeHandle> commitGroup(@NotNull final GroupDraft draft) {
        Objects.requireNonNull(draft, "draft");
        draft.requireOpenAndOwner();
        if (draft.registry != this) {
            throw WasmBuildException.of("the recursion group belongs to another WasmModuleBuilder");
        }
        try {
            draft.requireComplete();
            for (int index = 0; index < draft.definitions.size(); index++) {
                final Definition definition = draft.definitions.get(index);
                requireCompositeInDraft(definition.type(), draft.handles.get(index).toString(), draft);
            }

            final GroupKey key = groupKey(draft);
            final Group existing = this.canonicalGroups.get(key);
            if (existing != null) {
                for (int index = 0; index < draft.handles.size(); index++) {
                    this.committedBySerial.put(
                            draft.handles.get(index).serial(), existing.types().get(index));
                }
                return List.copyOf(draft.handles);
            }

            ensureTypeCapacity(draft.handles.size());
            validateNewGroup(draft);
            final int firstIndex = this.typesByIndex.size();
            final List<TypeInfo> infos = new ArrayList<>(draft.handles.size());
            for (int index = 0; index < draft.handles.size(); index++) {
                final Definition definition = draft.definitions.get(index);
                final int superIndex = definition.supertypes().isEmpty()
                        ? -1
                        : provisionalIndex(definition.supertypes().getFirst(), draft, firstIndex);
                final int depth = superIndex < 0 ? 0 : depthAtInfos(superIndex, infos, firstIndex) + 1;
                infos.add(new TypeInfo(
                        draft.handles.get(index),
                        definition.type(),
                        definition.isFinal(),
                        superIndex,
                        depth,
                        firstIndex + index));
            }
            final Group group = new Group(firstIndex, List.copyOf(infos));
            this.canonicalGroups.put(key, group);
            for (final TypeInfo info : infos) {
                this.typesByIndex.add(info);
                this.explicitNamesByIndex.add(info.handle().debugName());
                this.committedBySerial.put(info.handle().serial(), info);
            }
            return List.copyOf(draft.handles);
        } finally {
            closeDraft(draft);
        }
    }

    /**
     * Checks a value type in a declaration position against ownership and enabled features.
     *
     * @param type the value type to check
     * @param subject the declaration named in an actionable failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is bottom
     * @throws WasmBuildException if a handle is invalid or a feature is disabled
     */
    void requireValType(@NotNull final ValType type, @NotNull final String subject) {
        requireValTypeInternal(type, subject, null);
    }

    /**
     * Checks a table or element-segment reference type and its feature gates.
     *
     * @param type the element type
     * @param subject the declaration named in an actionable failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if a handle is invalid or a feature is disabled
     */
    void requireElementType(@NotNull final RefType type, @NotNull final String subject) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(subject, "subject");
        final boolean funcref = type.nullable() && type.heapType() == AbsHeapType.FUNC;
        if (!funcref) {
            requireFeature(subject, WasmFeature.REFERENCE_TYPES);
        }
        if (!type.nullable() || type.heapType() instanceof HeapType.Indexed) {
            requireFeature(subject, WasmFeature.FUNCTION_REFERENCES);
        }
        requireHeapFeatures(type.heapType(), subject, null, false);
    }

    /**
     * Checks a {@code ref.null} heap type and its feature gates.
     *
     * @param type the heap type
     * @param subject the expression named in an actionable failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if a handle is invalid or a feature is disabled
     */
    public void requireHeapType(@NotNull final HeapType type, @NotNull final String subject) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(subject, "subject");
        requireFeature(subject, WasmFeature.REFERENCE_TYPES);
        if (type instanceof HeapType.Indexed) {
            requireFeature(subject, WasmFeature.FUNCTION_REFERENCES);
        }
        requireHeapFeatures(type, subject, null, false);
    }

    /**
     * Checks every value position and result arity of a function type.
     *
     * @param type the function type
     * @param subject the declaration named in an actionable failure
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a position is bottom
     * @throws WasmBuildException if a handle is invalid or a feature is disabled
     */
    void requireFuncType(@NotNull final FuncType type, @NotNull final String subject) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(subject, "subject");
        int index = 0;
        for (final ValType parameter : type.params()) {
            requireValType(parameter, "parameter " + index + " of " + subject);
            index++;
        }
        index = 0;
        for (final ValType result : type.results()) {
            requireValType(result, "result " + index + " of " + subject);
            index++;
        }
        if (type.results().size() > 1) {
            requireFeature(subject, WasmFeature.MULTI_VALUE);
        }
    }

    /**
     * Returns the committed composite assigned to an owned type handle.
     *
     * @param type the owned committed handle
     * @return the canonical composite
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the handle is foreign, open or undefined
     */
    @NotNull
    public CompositeType composite(@NotNull final TypeHandle type) {
        return requireInfo(type).type();
    }

    /**
     * Returns the canonical type index assigned to an owned handle or alias.
     *
     * @param type the owned committed handle
     * @return the non-negative type index
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if the handle is foreign, open or undefined
     */
    public int typeIndex(@NotNull final TypeHandle type) {
        return requireInfo(type).index();
    }

    /**
     * Checks WebAssembly value-type subtyping.
     *
     * @param sub the candidate subtype
     * @param sup the candidate supertype
     * @return {@code true} when {@code sub} matches {@code sup}
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if an indexed heap type is foreign, open or undefined
     */
    public boolean matches(@NotNull final ValType sub, @NotNull final ValType sup) {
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
     * Checks WebAssembly heap-type subtyping.
     *
     * @param sub the candidate heap subtype
     * @param sup the candidate heap supertype
     * @return {@code true} when {@code sub} matches {@code sup}
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if an indexed type is foreign, open or undefined
     */
    boolean matchesHeap(@NotNull final HeapType sub, @NotNull final HeapType sup) {
        Objects.requireNonNull(sub, "sub");
        Objects.requireNonNull(sup, "sup");
        return matchesHeapInternal(sub, sup, null, this.typesByIndex.size());
    }

    /**
     * Returns the root of the reference hierarchy containing one heap type.
     *
     * @param type the abstract or indexed heap type
     * @return the hierarchy root
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws WasmBuildException if an indexed type is foreign, open or undefined
     */
    @NotNull
    AbsHeapType topHeapType(@NotNull final HeapType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case final AbsHeapType abstractType -> HeapLattice.top(abstractType);
            case final HeapType.Indexed indexed ->
                    HeapLattice.top(HeapLattice.DefinedKind.of(requireInfo(indexed.type()).type()));
        };
    }

    /**
     * Converts an aggregate storage type to its operand-stack representation.
     *
     * @param storage the packed or value storage type
     * @return {@code i32} for packed storage or the declared value type
     * @throws NullPointerException if {@code storage} is {@code null}
     */
    @NotNull
    public static ValType unpack(@NotNull final StorageType storage) {
        Objects.requireNonNull(storage, "storage");
        return switch (storage) {
            case final StorageType.Packed _ -> NumType.I32;
            case final StorageType.Value value -> value.type();
        };
    }

    /**
     * Reports whether one aggregate storage position has a WebAssembly default value.
     *
     * @param storage the packed or value storage type
     * @return {@code true} for packed storage or a defaultable value type
     * @throws NullPointerException if {@code storage} is {@code null}
     */
    public static boolean isDefaultable(@NotNull final StorageType storage) {
        Objects.requireNonNull(storage, "storage");
        return switch (storage) {
            case final StorageType.Packed _ -> true;
            case final StorageType.Value value -> value.type().isDefaultable();
        };
    }

    /**
     * Encodes one value type in binary format.
     *
     * @param sink the destination section payload
     * @param type the value type to encode
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code type} is bottom
     * @throws WasmBuildException if an indexed type is foreign, open or undefined
     */
    public void encodeValType(@NotNull final ByteSink sink, @NotNull final ValType type) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(type, "type");
        switch (type) {
            case final NumType numeric -> sink.u8(numeric.byteCode());
            case final VecType vector -> sink.u8(vector.byteCode());
            case final RefType reference -> encodeRefType(sink, reference);
            case ValType.Bottom.INSTANCE -> throw new IllegalArgumentException("bot is not a declarable value type");
        }
    }

    /**
     * Encodes one reference type, using an abstract nullable shorthand where available.
     *
     * @param sink the destination section payload
     * @param type the reference type
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if an indexed type is foreign, open or undefined
     */
    public void encodeRefType(@NotNull final ByteSink sink, @NotNull final RefType type) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(type, "type");
        if (type.nullable() && type.heapType() instanceof final AbsHeapType abstractType) {
            sink.u8(abstractType.byteCode());
            return;
        }
        sink.u8(type.nullable() ? 0x63 : 0x64);
        encodeHeapType(sink, type.heapType());
    }

    /**
     * Encodes one abstract heap byte or signed 33-bit canonical type index.
     *
     * @param sink the destination section payload
     * @param type the heap type
     * @throws NullPointerException if an argument is {@code null}
     * @throws WasmBuildException if an indexed type is foreign, open or undefined
     */
    public void encodeHeapType(@NotNull final ByteSink sink, @NotNull final HeapType type) {
        Objects.requireNonNull(sink, "sink");
        Objects.requireNonNull(type, "type");
        switch (type) {
            case final AbsHeapType abstractType -> sink.u8(abstractType.byteCode());
            case final HeapType.Indexed indexed -> sink.s33(typeIndex(indexed.type()));
        }
    }

    /**
     * Writes the complete type-section payload in canonical group order.
     *
     * @param payload the empty or appendable section payload
     * @throws NullPointerException if {@code payload} is {@code null}
     */
    public void writeTypeSection(@NotNull final ByteSink payload) {
        Objects.requireNonNull(payload, "payload");
        if (this.canonicalGroups.isEmpty()) {
            return;
        }
        payload.u32(this.canonicalGroups.size());
        for (final Group group : this.canonicalGroups.values()) {
            if (group.types().size() != 1) {
                payload.u8(0x4E).u32(group.types().size());
            }
            for (final TypeInfo type : group.types()) {
                writeSubtype(payload, type);
            }
        }
    }

    /**
     * Returns the number of canonical recursion groups.
     *
     * @return the non-negative group count
     */
    public int groupCount() {
        return this.canonicalGroups.size();
    }

    /**
     * Returns the number of canonical defined types.
     *
     * @return the non-negative type count
     */
    int typeCount() {
        return this.typesByIndex.size();
    }

    /**
     * Returns non-empty names explicitly reserved for canonical recursion-group types.
     *
     * <p>Ordinary interned function types and recursion groups aliased to an earlier canonical group do not contribute
     * names.
     *
     * @return immutable names in increasing type-index order
     */
    @NotNull
    public NameMap typeNames() {
        final NameMap.Builder names = NameMap.builder();
        for (int index = 0; index < this.explicitNamesByIndex.size(); index++) {
            final String name = this.explicitNamesByIndex.get(index);
            if (name != null && !name.isEmpty()) {
                names.add(index, name);
            }
        }
        return names.build();
    }

    /**
     * Returns recursion-group positions and sizes in type-section order.
     *
     * @return an unmodifiable freshly allocated group-info list
     */
    @NotNull
    @Unmodifiable
    List<GroupInfo> groups() {
        final List<GroupInfo> result = new ArrayList<>(this.canonicalGroups.size());
        for (final Group group : this.canonicalGroups.values()) {
            result.add(new GroupInfo(group.firstTypeIndex(), group.types().size()));
        }
        return List.copyOf(result);
    }

    /**
     * Returns canonical composites in type-index order.
     *
     * @return an unmodifiable freshly allocated composite list
     */
    @NotNull
    @Unmodifiable
    List<CompositeType> definedComposites() {
        final List<CompositeType> result = new ArrayList<>(this.typesByIndex.size());
        for (final TypeInfo info : this.typesByIndex) {
            result.add(info.type());
        }
        return List.copyOf(result);
    }

    /**
     * Creates the canonical singleton key for an ordinary interned function type.
     *
     * @param type the validated function type
     * @return the content key
     */
    @NotNull
    private GroupKey singletonKey(@NotNull final FuncType type) {
        final ByteSink key = new ByteSink();
        key.u32(1).u8(1).u32(0);
        writeKeyFuncType(key, type, null);
        return new GroupKey(key.toByteArray());
    }

    /**
     * Creates the canonical key for a complete draft.
     *
     * @param draft the complete draft
     * @return the content key
     */
    @NotNull
    private GroupKey groupKey(@NotNull final GroupDraft draft) {
        final ByteSink key = new ByteSink();
        key.u32(draft.handles.size());
        for (final Definition definition : draft.definitions) {
            key.u8(definition.isFinal() ? 1 : 0).u32(definition.supertypes().size());
            for (final TypeHandle supertype : definition.supertypes()) {
                writeKeyTypeReference(key, supertype, draft);
            }
            writeKeyComposite(key, definition.type(), draft);
        }
        return new GroupKey(key.toByteArray());
    }

    /**
     * Writes one composite into a prefix-free canonical key.
     *
     * @param key the key sink
     * @param type the composite type
     * @param draft the optional open draft whose references become local positions
     */
    private void writeKeyComposite(@NotNull final ByteSink key,
            @NotNull final CompositeType type,
            @Nullable final GroupDraft draft) {
        switch (type) {
            case final FuncType function -> writeKeyFuncType(key, function, draft);
            case final StructType structure -> {
                key.u8(0x5F).u32(structure.fields().size());
                for (final FieldType field : structure.fields()) {
                    writeKeyField(key, field, draft);
                }
            }
            case final ArrayType array -> {
                key.u8(0x5E);
                writeKeyField(key, array.element(), draft);
            }
        }
    }

    /**
     * Writes one aggregate field into a prefix-free canonical key.
     *
     * @param key the key sink
     * @param field the aggregate field
     * @param draft the optional open draft
     */
    private void writeKeyField(@NotNull final ByteSink key,
            @NotNull final FieldType field,
            @Nullable final GroupDraft draft) {
        switch (field.storage()) {
            case final StorageType.Packed packed -> key.u8(packed.type().byteCode());
            case final StorageType.Value value -> writeKeyValType(key, value.type(), draft);
        }
        key.u8(field.mutability() == Mutability.CONST ? 0 : 1);
    }

    /**
     * Writes one function composite into a prefix-free canonical key.
     *
     * @param key the key sink
     * @param type the function type
     * @param draft the optional open draft whose references become local positions
     */
    private void writeKeyFuncType(@NotNull final ByteSink key,
            @NotNull final FuncType type,
            @Nullable final GroupDraft draft) {
        key.u8(0x60).u32(type.params().size());
        for (final ValType parameter : type.params()) {
            writeKeyValType(key, parameter, draft);
        }
        key.u32(type.results().size());
        for (final ValType result : type.results()) {
            writeKeyValType(key, result, draft);
        }
    }

    /**
     * Writes one value type into a canonical key using long-form references.
     *
     * @param key the key sink
     * @param type the value type
     * @param draft the optional open draft
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom type
     */
    private void writeKeyValType(@NotNull final ByteSink key,
            @NotNull final ValType type,
            @Nullable final GroupDraft draft) {
        switch (type) {
            case final NumType numeric -> key.u8(numeric.byteCode());
            case final VecType vector -> key.u8(vector.byteCode());
            case final RefType reference -> {
                key.u8(reference.nullable() ? 0x63 : 0x64);
                writeKeyHeapType(key, reference.heapType(), draft);
            }
            case ValType.Bottom.INSTANCE -> throw new IllegalArgumentException("bot is not a declarable value type");
        }
    }

    /**
     * Writes one heap type into a canonical key.
     *
     * @param key the key sink
     * @param type the heap type
     * @param draft the optional open draft
     */
    private void writeKeyHeapType(@NotNull final ByteSink key,
            @NotNull final HeapType type,
            @Nullable final GroupDraft draft) {
        switch (type) {
            case final AbsHeapType abstractType -> key.u8(0).u8(abstractType.byteCode());
            case final HeapType.Indexed indexed -> writeKeyTypeReference(key, indexed.type(), draft);
        }
    }

    /**
     * Writes a local-position or canonical-global type reference into a key.
     *
     * @param key the key sink
     * @param handle the referenced type handle
     * @param draft the optional draft providing local positions
     */
    private void writeKeyTypeReference(@NotNull final ByteSink key,
            @NotNull final TypeHandle handle,
            @Nullable final GroupDraft draft) {
        if (draft != null) {
            final Integer local = draft.positions.get(handle.serial());
            if (local != null && handle.builderId() == this.builderId) {
                key.u8(1).u32(local);
                return;
            }
        }
        key.u8(2).u32(typeIndex(handle));
    }

    /**
     * Validates subtype constraints that are meaningful only for a new canonical group.
     *
     * @param draft the complete draft
     */
    private void validateNewGroup(@NotNull final GroupDraft draft) {
        final int firstIndex = this.typesByIndex.size();
        final List<Integer> depths = new ArrayList<>(draft.handles.size());
        for (int index = 0; index < draft.definitions.size(); index++) {
            final Definition definition = draft.definitions.get(index);
            if (definition.supertypes().isEmpty()) {
                depths.add(0);
                continue;
            }
            final TypeHandle superHandle = definition.supertypes().getFirst();
            final boolean superFinal = finalAt(superHandle, draft);
            if (superFinal) {
                throw WasmBuildException.of(
                        superHandle + " is final and cannot be a supertype of " + draft.handles.get(index));
            }
            final CompositeType supertype = compositeAt(superHandle, draft);
            if (!matchesComposite(definition.type(), supertype, draft, firstIndex)) {
                throw WasmBuildException.of(
                        draft.handles.get(index) + " does not match its supertype " + superHandle);
            }
            final int superIndex = provisionalIndex(superHandle, draft, firstIndex);
            final int depth = depthAt(superIndex, depths, firstIndex) + 1;
            if (depth > MAX_SUBTYPE_DEPTH) {
                throw WasmBuildException.of(
                        draft.handles.get(index) + " has subtype depth " + depth
                                + "; the maximum is " + MAX_SUBTYPE_DEPTH);
            }
            depths.add(depth);
        }
    }

    /**
     * Checks kind-specific composite subtyping for one declared supertype edge.
     *
     * @param sub the proposed subtype
     * @param sup the declared supertype
     * @param draft the group being validated
     * @param firstIndex the provisional first type index
     * @return whether the composites match
     */
    private boolean matchesComposite(@NotNull final CompositeType sub,
            @NotNull final CompositeType sup,
            @NotNull final GroupDraft draft,
            final int firstIndex) {
        if (sub instanceof final FuncType subFunction && sup instanceof final FuncType supFunction) {
            return matchesFunction(subFunction, supFunction, draft, firstIndex);
        }
        if (sub instanceof final StructType subStructure && sup instanceof final StructType supStructure) {
            if (subStructure.fields().size() < supStructure.fields().size()) {
                return false;
            }
            for (int index = 0; index < supStructure.fields().size(); index++) {
                if (!matchesField(
                        subStructure.fields().get(index), supStructure.fields().get(index), draft, firstIndex)) {
                    return false;
                }
            }
            return true;
        }
        if (sub instanceof final ArrayType subArray && sup instanceof final ArrayType supArray) {
            return matchesField(subArray.element(), supArray.element(), draft, firstIndex);
        }
        return false;
    }

    /**
     * Checks covariance for immutable fields and invariance for mutable fields.
     *
     * @param sub the proposed subtype field
     * @param sup the declared supertype field
     * @param draft the group being validated
     * @param firstIndex the provisional first type index
     * @return whether the fields match
     */
    private boolean matchesField(@NotNull final FieldType sub,
            @NotNull final FieldType sup,
            @NotNull final GroupDraft draft,
            final int firstIndex) {
        if (sub.mutability() != sup.mutability()) {
            return false;
        }
        if (!matchesStorageInternal(sub.storage(), sup.storage(), draft, firstIndex)) {
            return false;
        }
        return sub.mutability() == Mutability.CONST
                || matchesStorageInternal(sup.storage(), sub.storage(), draft, firstIndex);
    }

    /**
     * Checks storage subtyping while draft-local type handles have provisional indices.
     *
     * @param sub the candidate subtype storage
     * @param sup the candidate supertype storage
     * @param draft the group being validated
     * @param firstIndex the provisional first type index
     * @return whether the storage types match
     */
    private boolean matchesStorageInternal(@NotNull final StorageType sub,
            @NotNull final StorageType sup,
            @Nullable final GroupDraft draft,
            final int firstIndex) {
        if (sub instanceof final StorageType.Packed subPacked
                && sup instanceof final StorageType.Packed supPacked) {
            return subPacked.type() == supPacked.type();
        }
        if (sub instanceof final StorageType.Value subValue
                && sup instanceof final StorageType.Value supValue) {
            return draft == null
                    ? matches(subValue.type(), supValue.type())
                    : matchesInternal(subValue.type(), supValue.type(), draft, firstIndex);
        }
        return false;
    }

    /**
     * Checks function-type contravariance in parameters and covariance in results.
     *
     * @param sub the proposed subtype
     * @param sup the declared supertype
     * @param draft the group being validated
     * @param firstIndex the provisional first type index
     * @return whether the function composites match
     */
    private boolean matchesFunction(@NotNull final FuncType sub,
            @NotNull final FuncType sup,
            @NotNull final GroupDraft draft,
            final int firstIndex) {
        if (sub.params().size() != sup.params().size() || sub.results().size() != sup.results().size()) {
            return false;
        }
        for (int index = 0; index < sub.params().size(); index++) {
            if (!matchesInternal(sup.params().get(index), sub.params().get(index), draft, firstIndex)) {
                return false;
            }
        }
        for (int index = 0; index < sub.results().size(); index++) {
            if (!matchesInternal(sub.results().get(index), sup.results().get(index), draft, firstIndex)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Checks value subtyping while draft-local handles have provisional indices.
     *
     * @param sub the candidate subtype
     * @param sup the candidate supertype
     * @param draft the open draft
     * @param firstIndex the provisional first type index
     * @return whether the value types match
     */
    private boolean matchesInternal(@NotNull final ValType sub,
            @NotNull final ValType sup,
            @NotNull final GroupDraft draft,
            final int firstIndex) {
        if (sub == ValType.Bottom.INSTANCE) {
            return true;
        }
        if (sub instanceof final RefType subReference && sup instanceof final RefType supReference) {
            return (!subReference.nullable() || supReference.nullable())
                    && matchesHeapInternal(
                            subReference.heapType(), supReference.heapType(), draft, firstIndex);
        }
        return sub.equals(sup);
    }

    /**
     * Checks abstract and indexed heap subtyping with optional provisional draft indices.
     *
     * @param sub the candidate heap subtype
     * @param sup the candidate heap supertype
     * @param draft the optional open draft
     * @param firstIndex the draft's provisional first index
     * @return whether the heap types match
     */
    private boolean matchesHeapInternal(@NotNull final HeapType sub,
            @NotNull final HeapType sup,
            @Nullable final GroupDraft draft,
            final int firstIndex) {
        if (sub instanceof final AbsHeapType subAbstract && sup instanceof final AbsHeapType supAbstract) {
            return HeapLattice.matchesAbstract(subAbstract, supAbstract);
        }
        if (sub instanceof final HeapType.Indexed subIndexed
                && sup instanceof final AbsHeapType supAbstract) {
            final int subIndex = provisionalIndex(subIndexed.type(), draft, firstIndex);
            return HeapLattice.definedMatchesAbstract(kindAt(subIndex, draft, firstIndex), supAbstract);
        }
        if (sub instanceof final AbsHeapType subAbstract
                && sup instanceof final HeapType.Indexed supIndexed) {
            final int supIndex = provisionalIndex(supIndexed.type(), draft, firstIndex);
            return HeapLattice.abstractMatchesDefined(subAbstract, kindAt(supIndex, draft, firstIndex));
        }
        final HeapType.Indexed subIndexed = (HeapType.Indexed) sub;
        final HeapType.Indexed supIndexed = (HeapType.Indexed) sup;
        int current = provisionalIndex(subIndexed.type(), draft, firstIndex);
        final int target = provisionalIndex(supIndexed.type(), draft, firstIndex);
        if (draft == null || current < firstIndex && target < firstIndex) {
            int steps = this.typesByIndex.get(current).depth() - this.typesByIndex.get(target).depth();
            if (steps < 0) {
                return false;
            }
            while (steps > 0 && current >= 0) {
                current = this.typesByIndex.get(current).superIndex();
                steps--;
            }
            return current == target;
        }
        for (int depth = 0; depth <= MAX_SUBTYPE_DEPTH && current >= 0; depth++) {
            if (current == target) {
                return true;
            }
            current = superIndexAt(current, draft, firstIndex);
        }
        return false;
    }

    /**
     * Returns the composite kind of a canonical or provisional type index.
     *
     * @param index the canonical or provisional type index
     * @param draft the optional open draft
     * @param firstIndex the draft's provisional first index
     * @return the defined composite kind
     */
    @NotNull
    private HeapLattice.DefinedKind kindAt(final int index,
            @Nullable final GroupDraft draft,
            final int firstIndex) {
        if (draft != null && index >= firstIndex) {
            return HeapLattice.DefinedKind.of(draft.definitions.get(index - firstIndex).type());
        }
        return HeapLattice.DefinedKind.of(this.typesByIndex.get(index).type());
    }

    /**
     * Checks one composite while references to the supplied draft remain legal.
     *
     * @param type the composite type
     * @param subject the declaration subject
     * @param draft the open draft
     */
    private void requireCompositeInDraft(@NotNull final CompositeType type,
            @NotNull final String subject,
            @NotNull final GroupDraft draft) {
        switch (type) {
            case final FuncType function -> requireFuncTypeInDraft(function, subject, draft);
            case final StructType structure -> {
                for (int index = 0; index < structure.fields().size(); index++) {
                    requireStorageInDraft(
                            structure.fields().get(index).storage(), "field " + index + " of " + subject, draft);
                }
            }
            case final ArrayType array -> requireStorageInDraft(
                    array.element().storage(), "the element of " + subject, draft);
        }
    }

    /**
     * Checks one function type while references to the supplied draft remain legal.
     *
     * @param type the function type
     * @param subject the declaration subject
     * @param draft the open draft
     */
    private void requireFuncTypeInDraft(@NotNull final FuncType type,
            @NotNull final String subject,
            @NotNull final GroupDraft draft) {
        int index = 0;
        for (final ValType parameter : type.params()) {
            requireValTypeInternal(parameter, "parameter " + index + " of " + subject, draft);
            index++;
        }
        index = 0;
        for (final ValType result : type.results()) {
            requireValTypeInternal(result, "result " + index + " of " + subject, draft);
            index++;
        }
        if (type.results().size() > 1) {
            requireFeature(subject, WasmFeature.MULTI_VALUE);
        }
    }

    /**
     * Checks a storage type whose value reference may name the supplied draft.
     *
     * @param storage the storage type
     * @param subject the declaration subject
     * @param draft the open draft
     */
    private void requireStorageInDraft(@NotNull final StorageType storage,
            @NotNull final String subject,
            @NotNull final GroupDraft draft) {
        if (storage instanceof final StorageType.Value value) {
            requireValTypeInternal(value.type(), subject, draft);
        }
    }

    /**
     * Checks one value type with optional access to an open recursion group.
     *
     * @param type the value type
     * @param subject the declaration subject
     * @param draft the optional open draft
     * @throws NullPointerException if {@code type} or {@code subject} is {@code null}
     * @throws IllegalArgumentException if {@code type} is the stack-only bottom type
     */
    private void requireValTypeInternal(@NotNull final ValType type,
            @NotNull final String subject,
            @Nullable final GroupDraft draft) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(subject, "subject");
        switch (type) {
            case final NumType _ -> {
            }
            case final VecType _ -> requireFeature(subject, WasmFeature.SIMD);
            case final RefType reference -> {
                requireFeature(subject, WasmFeature.REFERENCE_TYPES);
                if (!reference.nullable() || reference.heapType() instanceof HeapType.Indexed) {
                    requireFeature(subject, WasmFeature.FUNCTION_REFERENCES);
                }
                requireHeapFeatures(reference.heapType(), subject, draft, false);
            }
            case ValType.Bottom.INSTANCE ->
                    throw new IllegalArgumentException("bot is not a declarable value type");
        }
    }

    /**
     * Checks heap-type-specific features and indexed-handle ownership.
     *
     * @param type the heap type
     * @param subject the declaration subject
     * @param draft the optional open draft
     * @param referenceChecked whether reference and function-reference gates were already checked
     * @throws NullPointerException if {@code type} is {@code null}
     */
    private void requireHeapFeatures(@NotNull final HeapType type,
            @NotNull final String subject,
            @Nullable final GroupDraft draft,
            final boolean referenceChecked) {
        Objects.requireNonNull(type, "type");
        if (type instanceof final HeapType.Indexed indexed) {
            if (!referenceChecked) {
                requireFeature(subject, WasmFeature.FUNCTION_REFERENCES);
            }
            requireTypeInContext(indexed.type(), draft);
            return;
        }
        final AbsHeapType abstractType = (AbsHeapType) type;
        switch (abstractType) {
            case ANY, EQ, I31, STRUCT, ARRAY, NONE, NOFUNC, NOEXTERN ->
                    requireFeature(subject, WasmFeature.GC);
            case EXN, NOEXN -> requireFeature(subject, WasmFeature.EXCEPTIONS);
            default -> {
            }
        }
    }

    /**
     * Requires a feature without mutating the registry.
     *
     * @param subject the construct needing the feature
     * @param feature the required feature
     */
    private void requireFeature(@NotNull final String subject, @NotNull final WasmFeature feature) {
        if (!this.features.has(feature)) {
            throw WasmBuildException.of(
                    subject + " requires the " + feature + " feature, which is not enabled");
        }
    }

    /**
     * Requires an indexed handle to be committed or local to the supplied draft.
     *
     * @param handle the referenced type handle
     * @param draft the optional draft
     */
    private void requireTypeInContext(@NotNull final TypeHandle handle,
            @Nullable final GroupDraft draft) {
        requireOwnership(handle);
        if (draft != null && draft.positions.containsKey(handle.serial())) {
            return;
        }
        requireInfo(handle);
    }

    /**
     * Returns committed metadata after ownership and lifecycle checks.
     *
     * @param handle the type handle
     * @return the canonical metadata
     */
    @NotNull
    private TypeInfo requireInfo(@NotNull final TypeHandle handle) {
        requireOwnership(handle);
        final TypeInfo info = this.committedBySerial.get(handle.serial());
        if (info != null) {
            return info;
        }
        if (this.openBySerial.containsKey(handle.serial())) {
            throw WasmBuildException.of(
                    handle + " is not defined yet: its recursion group is still open");
        }
        throw WasmBuildException.of(handle + " is not defined in this module");
    }

    /**
     * Checks that a type handle belongs to this module builder.
     *
     * @param handle the handle to check
     * @throws NullPointerException if {@code handle} is {@code null}
     */
    private void requireOwnership(@NotNull final TypeHandle handle) {
        Objects.requireNonNull(handle, "type");
        if (handle.builderId() != this.builderId) {
            throw WasmBuildException.of(handle + " belongs to another WasmModuleBuilder");
        }
    }

    /**
     * Returns a canonical or provisional type index.
     *
     * @param handle the type handle
     * @param draft the optional open draft
     * @param firstIndex the provisional first index
     * @return the canonical or provisional index
     */
    private int provisionalIndex(@NotNull final TypeHandle handle,
            @Nullable final GroupDraft draft,
            final int firstIndex) {
        requireOwnership(handle);
        if (draft != null) {
            final Integer position = draft.positions.get(handle.serial());
            if (position != null) {
                return firstIndex + position;
            }
        }
        return requireInfo(handle).index();
    }

    /**
     * Returns the supertype index of a canonical or provisional type.
     *
     * @param index the canonical or provisional index
     * @param draft the optional open draft
     * @param firstIndex the provisional first index
     * @return the supertype index, or {@code -1}
     */
    private int superIndexAt(final int index, @Nullable final GroupDraft draft, final int firstIndex) {
        if (draft != null && index >= firstIndex) {
            final Definition definition = draft.definitions.get(index - firstIndex);
            return definition.supertypes().isEmpty()
                    ? -1
                    : provisionalIndex(definition.supertypes().getFirst(), draft, firstIndex);
        }
        return this.typesByIndex.get(index).superIndex();
    }

    /**
     * Returns whether an existing or draft-local supertype is final.
     *
     * @param handle the candidate supertype
     * @param draft the open draft
     * @return the final flag
     */
    private boolean finalAt(@NotNull final TypeHandle handle, @NotNull final GroupDraft draft) {
        final Integer position = draft.positions.get(handle.serial());
        if (handle.builderId() == this.builderId && position != null) {
            return draft.definitions.get(position).isFinal();
        }
        return requireInfo(handle).isFinal();
    }

    /**
     * Returns a composite for an existing or draft-local handle.
     *
     * @param handle the type handle
     * @param draft the open draft
     * @return the composite type
     */
    @NotNull
    private CompositeType compositeAt(@NotNull final TypeHandle handle, @NotNull final GroupDraft draft) {
        final Integer position = draft.positions.get(handle.serial());
        if (handle.builderId() == this.builderId && position != null) {
            return draft.definitions.get(position).type();
        }
        return requireInfo(handle).type();
    }

    /**
     * Returns the depth of a canonical or newly prepared type.
     *
     * @param index the canonical or provisional index
     * @param newDepths depths already computed for the new group
     * @param firstIndex the group's first index
     * @return the non-negative subtype depth
     */
    private int depthAt(final int index,
            @NotNull final List<Integer> newDepths,
            final int firstIndex) {
        return index < firstIndex
                ? this.typesByIndex.get(index).depth()
                : newDepths.get(index - firstIndex);
    }

    /**
     * Returns the depth of a canonical or newly prepared type-info sequence.
     *
     * @param index the canonical or provisional index
     * @param newInfos metadata already prepared for the new group
     * @param firstIndex the group's first index
     * @return the non-negative subtype depth
     */
    private int depthAtInfos(final int index,
            @NotNull final List<TypeInfo> newInfos,
            final int firstIndex) {
        return index < firstIndex
                ? this.typesByIndex.get(index).depth()
                : newInfos.get(index - firstIndex).depth();
    }

    /**
     * Writes one subtype in binary type-section form.
     *
     * @param sink the type-section payload
     * @param type the canonical type metadata
     */
    private void writeSubtype(@NotNull final ByteSink sink, @NotNull final TypeInfo type) {
        if (type.isFinal() && type.superIndex() < 0) {
            writeComposite(sink, type.type());
            return;
        }
        sink.u8(type.isFinal() ? 0x4F : 0x50);
        if (type.superIndex() < 0) {
            sink.u32(0);
        } else {
            sink.u32(1).u32(type.superIndex());
        }
        writeComposite(sink, type.type());
    }

    /**
     * Writes one composite in binary form.
     *
     * @param sink the type-section payload
     * @param type the composite type
     */
    private void writeComposite(@NotNull final ByteSink sink, @NotNull final CompositeType type) {
        switch (type) {
            case final FuncType function -> writeFunctionType(sink, function);
            case final StructType structure -> {
                sink.u8(0x5F).u32(structure.fields().size());
                for (final FieldType field : structure.fields()) {
                    writeField(sink, field);
                }
            }
            case final ArrayType array -> {
                sink.u8(0x5E);
                writeField(sink, array.element());
            }
        }
    }

    /**
     * Writes one aggregate field in binary form.
     *
     * @param sink the type-section payload
     * @param field the aggregate field
     */
    private void writeField(@NotNull final ByteSink sink, @NotNull final FieldType field) {
        switch (field.storage()) {
            case final StorageType.Packed packed -> sink.u8(packed.type().byteCode());
            case final StorageType.Value value -> encodeValType(sink, value.type());
        }
        sink.u8(field.mutability() == Mutability.CONST ? 0 : 1);
    }

    /**
     * Writes one function composite in binary form.
     *
     * @param sink the type-section payload
     * @param type the function type
     */
    private void writeFunctionType(@NotNull final ByteSink sink, @NotNull final FuncType type) {
        sink.u8(0x60).u32(type.params().size());
        for (final ValType parameter : type.params()) {
            encodeValType(sink, parameter);
        }
        sink.u32(type.results().size());
        for (final ValType result : type.results()) {
            encodeValType(sink, result);
        }
    }

    /**
     * Ensures adding a group cannot overflow the signed index space.
     *
     * @param additional the number of canonical types to add
     */
    private void ensureTypeCapacity(final int additional) {
        if ((long) this.typesByIndex.size() + additional > Integer.MAX_VALUE) {
            throw WasmBuildException.of(
                    "the module cannot hold more than 2147483647 types");
        }
    }

    /**
     * Obtains a non-negative builder-local serial and catches supplier overflow.
     *
     * @return the next serial
     */
    private int nextSerial() {
        final int serial = this.serials.getAsInt();
        if (serial < 0) {
            throw WasmBuildException.of(
                    "the module cannot hold more than 2147483647 handles");
        }
        return serial;
    }

    /**
     * Closes a draft and removes each reservation from the open-handle lookup.
     *
     * @param draft the draft to close
     */
    private void closeDraft(@NotNull final GroupDraft draft) {
        synchronized (this.lock) {
            if (!draft.open) {
                return;
            }
            draft.open = false;
            for (final TypeHandle handle : draft.handles) {
                this.openBySerial.remove(handle.serial());
            }
        }
    }

    /**
     * Carries the first index and size of one canonical recursion group.
     *
     * @param firstTypeIndex the first canonical type index
     * @param size the number of types in the group
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record GroupInfo(int firstTypeIndex, int size) {
    }

    /**
     * Implements an owner-thread-confined provisional recursion group.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    final class GroupDraft implements RecGroupBuilder {

        /**
         * Registry that created the draft.
         */
        @NotNull
        private final TypeRegistry registry = TypeRegistry.this;

        /**
         * Thread allowed to reserve and define entries.
         */
        @NotNull
        private final Thread owner = Thread.currentThread();

        /**
         * Reserved handles in final position order.
         */
        @NotNull
        private final List<TypeHandle> handles = new ArrayList<>();

        /**
         * Serial-to-position lookup for reservations.
         */
        @NotNull
        private final Map<Integer, Integer> positions = new HashMap<>();

        /**
         * Definitions parallel to handles; {@code null} means not defined yet.
         */
        @NotNull
        private final List<Definition> definitions = new ArrayList<>();

        /**
         * Whether the user callback may still use the draft.
         */
        private boolean open = true;

        /**
         * Creates an empty draft on the current owner thread.
         */
        private GroupDraft() {
        }

        /**
         * Reserves the next group position.
         *
         * @param debugName the arbitrary type debug name
         * @return the new owned type handle
         * @throws NullPointerException if {@code debugName} is {@code null}
         */
        @NotNull
        @Override
        public TypeHandle reserve(@NotNull final String debugName) {
            synchronized (TypeRegistry.this.lock) {
                requireOpenAndOwner();
                Objects.requireNonNull(debugName, "debugName");
                if (this.handles.size() == Integer.MAX_VALUE) {
                    throw WasmBuildException.of(
                            "the module cannot hold more than 2147483647 types in a recursion group");
                }
                final TypeHandle handle = new TypeHandle(
                        TypeRegistry.this.builderId, TypeRegistry.this.nextSerial(), debugName);
                this.positions.put(handle.serial(), this.handles.size());
                this.handles.add(handle);
                this.definitions.add(null);
                TypeRegistry.this.openBySerial.put(handle.serial(), this);
                return handle;
            }
        }

        /**
         * Defines one reserved position after immediate structural checks.
         *
         * @param handle the reserved handle
         * @param isFinal whether the type is final
         * @param supertypes zero or one earlier supertype
         * @param type the composite type
         * @throws NullPointerException if a reference argument or a supertype element is {@code null}
         */
        @Override
        public void define(@NotNull final TypeHandle handle,
                final boolean isFinal,
                @NotNull final List<TypeHandle> supertypes,
                @NotNull final CompositeType type) {
            requireOpenAndOwner();
            Objects.requireNonNull(handle, "handle");
            final List<TypeHandle> superCopy = List.copyOf(supertypes);
            Objects.requireNonNull(type, "type");
            TypeRegistry.this.requireOwnership(handle);
            final Integer position = this.positions.get(handle.serial());
            if (position == null) {
                throw WasmBuildException.of(handle + " was not reserved by this recursion group");
            }
            if (this.definitions.get(position) != null) {
                throw WasmBuildException.of(handle + " was already defined in this recursion group");
            }
            if (superCopy.size() > 1) {
                throw WasmBuildException.of(handle + " has more than one supertype");
            }
            for (final TypeHandle supertype : superCopy) {
                TypeRegistry.this.requireOwnership(supertype);
                final Integer superPosition = this.positions.get(supertype.serial());
                if (superPosition != null && superPosition >= position) {
                    throw WasmBuildException.of(
                            "supertype " + supertype + " must be declared before subtype " + handle);
                }
                if (superPosition == null) {
                    TypeRegistry.this.requireInfo(supertype);
                }
            }
            this.definitions.set(position, new Definition(isFinal, superCopy, type));
        }

        /**
         * Closes the draft without committing it; repeated calls have no effect.
         */
        void close() {
            TypeRegistry.this.closeDraft(this);
        }

        /**
         * Checks lifecycle before thread confinement so closed drafts fail deterministically.
         *
         * @throws IllegalStateException if the recursion-group builder is closed
         */
        private void requireOpenAndOwner() {
            if (!this.open) {
                throw new IllegalStateException("the recursion group builder is closed");
            }
            final Thread current = Thread.currentThread();
            if (current != this.owner) {
                throw WasmBuildException.of(
                        "the recursion group builder is confined to thread " + this.owner.getName()
                                + "; called from thread " + current.getName());
            }
        }

        /**
         * Requires every reservation to have exactly one definition.
         */
        private void requireComplete() {
            for (int index = 0; index < this.handles.size(); index++) {
                if (this.definitions.get(index) == null) {
                    throw WasmBuildException.of(
                            this.handles.get(index) + " was reserved but not defined");
                }
            }
        }
    }

    /**
     * Stores one complete draft definition.
     *
     * @param isFinal whether the type is final
     * @param supertypes zero or one earlier supertype
     * @param type the composite type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Definition(boolean isFinal,
            @NotNull List<TypeHandle> supertypes,
            @NotNull CompositeType type) {

        /**
         * Snapshots the supertype list and requires the composite.
         *
         * @throws NullPointerException if a component or list element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Definition {
            supertypes = List.copyOf(supertypes);
            Objects.requireNonNull(type, "type");
        }
    }

    /**
     * Stores canonical metadata for one type index.
     *
     * @param handle the first handle registered for the canonical position
     * @param type the canonical composite
     * @param isFinal whether the type is final
     * @param superIndex the supertype index, or {@code -1}
     * @param depth the subtype-chain depth
     * @param index the canonical type index
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record TypeInfo(@NotNull TypeHandle handle,
            @NotNull CompositeType type,
            boolean isFinal,
            int superIndex,
            int depth,
            int index) {
    }

    /**
     * Stores one canonical group's position and definitions.
     *
     * @param firstTypeIndex the group's first type index
     * @param types the canonical definitions in group order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Group(int firstTypeIndex, @NotNull List<TypeInfo> types) {
    }

    /**
     * Compares a canonical group key by encoded structural content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class GroupKey {

        /**
         * Prefix-free canonical structural bytes.
         */
        private final byte[] bytes;

        /**
         * Takes ownership of freshly encoded key bytes.
         *
         * @param bytes the canonical key bytes
         * @throws NullPointerException if {@code bytes} is {@code null}
         */
        private GroupKey(@NotNull final byte[] bytes) {
            this.bytes = Objects.requireNonNull(bytes, "bytes");
        }

        /**
         * Compares canonical key bytes by content.
         *
         * @param other the candidate key
         * @return {@code true} when the encoded structures are equal
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return this == other
                    || other instanceof final GroupKey that && Arrays.equals(this.bytes, that.bytes);
        }

        /**
         * Hashes canonical key bytes in order.
         *
         * @return the deterministic content hash
         */
        @Override
        public int hashCode() {
            return Arrays.hashCode(this.bytes);
        }
    }
}

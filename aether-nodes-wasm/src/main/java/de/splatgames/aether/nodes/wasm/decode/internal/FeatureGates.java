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

package de.splatgames.aether.nodes.wasm.decode.internal;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.wasm.WasmCodes;
import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import de.splatgames.aether.nodes.wasm.feature.WasmFeature;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import de.splatgames.aether.nodes.wasm.type.VecType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Applies encoding-level WebAssembly feature gates while binary types and instructions are read.
 *
 * <p>Count- and index-dependent validity remains outside decoding. Gates apply to the binary encoding rather than
 * only its decoded value: the {@code 0x63}/{@code 0x64} long-form reference prefixes require function references even
 * when their heap type resolves to base {@code funcref}. The gate vocabulary intentionally mirrors the builder checks
 * in {@code TypeRegistry} and {@code BodyEncoder}; changes to one side require checking the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FeatureGates {

    /**
     * Explicit feature set selected by the caller.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Creates a gate checker for one immutable feature profile.
     *
     * @param features the selected feature set
     * @throws NullPointerException if {@code features} is {@code null}
     */
    FeatureGates(@NotNull final WasmFeatures features) {
        this.features = Objects.requireNonNull(features, "features");
    }

    /**
     * Requires one feature for a named construct.
     *
     * @param feature the required feature
     * @param construct the bounded diagnostic construct phrase
     * @param offset the module-absolute construct offset
     * @throws DecodeFailure if the feature is disabled
     */
    void require(@NotNull final WasmFeature feature, @NotNull final String construct, final int offset) {
        if (!this.features.has(feature)) {
            throw new DecodeFailure(new WasmProblem(
                    WasmCodes.FEATURE_REQUIRED,
                    offset,
                    List.of(Arg.text("construct", construct), Arg.code("feature", feature.name()))));
        }
    }

    /**
     * Requires either full bulk memory or its Lime copy/fill subset.
     *
     * @param construct the instruction phrase
     * @param offset the module-absolute opcode offset
     * @throws DecodeFailure if both alternatives are disabled
     */
    void requireBulkMemoryOpt(@NotNull final String construct, final int offset) {
        if (!this.features.has(WasmFeature.BULK_MEMORY)
                && !this.features.has(WasmFeature.BULK_MEMORY_OPT)) {
            require(WasmFeature.BULK_MEMORY_OPT, construct, offset);
        }
    }

    /**
     * Requires either full bulk memory or its Lime copy/fill subset for one instruction without rendering its name
     * while the selected profile enables it.
     *
     * @param name the canonical instruction mnemonic
     * @param offset the module-absolute opcode offset
     * @throws DecodeFailure if both alternatives are disabled
     */
    void requireBulkMemoryOptInstruction(@NotNull final String name, final int offset) {
        if (!this.features.has(WasmFeature.BULK_MEMORY)
                && !this.features.has(WasmFeature.BULK_MEMORY_OPT)) {
            requireInstruction(WasmFeature.BULK_MEMORY_OPT, name, offset);
        }
    }

    /**
     * Requires one instruction feature without rendering the diagnostic construct for enabled features.
     *
     * @param feature the required feature
     * @param name the canonical instruction mnemonic
     * @param offset the module-absolute opcode offset
     * @throws DecodeFailure if the feature is disabled
     */
    void requireInstruction(@NotNull final WasmFeature feature, @NotNull final String name, final int offset) {
        if (!this.features.has(feature)) {
            require(feature, "instruction " + name, offset);
        }
    }

    /**
     * Requires either reference types or the narrow overlong-call-indirect feature.
     *
     * @param construct the table-index encoding phrase
     * @param offset the module-absolute encoding offset
     * @throws DecodeFailure if both alternatives are disabled
     */
    void requireCallIndirectTableIndex(@NotNull final String construct, final int offset) {
        if (!this.features.has(WasmFeature.REFERENCE_TYPES)
                && !this.features.has(WasmFeature.CALL_INDIRECT_OVERLONG)) {
            require(WasmFeature.CALL_INDIRECT_OVERLONG, construct, offset);
        }
    }

    /**
     * Applies all encoding gates introduced by one value type.
     *
     * @param type the decoded non-bottom value type
     * @param offset the type's first byte
     * @throws DecodeFailure if a required feature is disabled
     */
    void requireValueType(@NotNull final ValType type, final int offset) {
        if (type == VecType.V128) {
            require(WasmFeature.SIMD, "value type v128", offset);
        } else if (type instanceof RefType reference) {
            requireReferenceType(reference, false, offset);
        }
    }

    /**
     * Applies element/table-type gates, with nullable {@code funcref} available in the base grammar.
     *
     * @param type the decoded table or element reference type
     * @param offset the type's first byte
     * @throws DecodeFailure if a required feature is disabled
     */
    void requireElementType(@NotNull final RefType type, final int offset) {
        requireReferenceType(type, true, offset);
    }

    /**
     * Applies reference and heap gates for one reference type.
     *
     * @param type the decoded reference type
     * @param elementContext whether nullable abstract {@code func} is the base element shorthand
     * @param offset the type's first byte
     * @throws DecodeFailure if a required feature is disabled
     */
    private void requireReferenceType(@NotNull final RefType type, final boolean elementContext, final int offset) {
        final HeapType heap = type.heapType();
        final boolean baseFuncref = elementContext && type.nullable() && heap == AbsHeapType.FUNC;
        if (!baseFuncref) {
            requireReferenceFeature(WasmFeature.REFERENCE_TYPES, type, offset);
        }
        if (!type.nullable() || heap instanceof HeapType.Indexed) {
            requireReferenceFeature(WasmFeature.FUNCTION_REFERENCES, type, offset);
        }
        requireHeapType(heap, offset);
    }

    /**
     * Requires one reference-type feature without rendering the type when the selected profile enables it.
     *
     * @param feature the required feature
     * @param type the decoded reference type
     * @param offset the type's first byte
     * @throws DecodeFailure if the feature is disabled
     */
    private void requireReferenceFeature(@NotNull final WasmFeature feature, @NotNull final RefType type,
                                         final int offset) {
        if (!this.features.has(feature)) {
            require(feature, "reference type " + BoundedText.of(type.toString()), offset);
        }
    }

    /**
     * Requires one indexed-heap feature without rendering the heap type when the selected profile enables it.
     *
     * @param feature the required feature
     * @param heap the decoded indexed heap type
     * @param offset the heap type's first byte
     * @throws DecodeFailure if the feature is disabled
     */
    private void requireReferenceFeature(@NotNull final WasmFeature feature, @NotNull final HeapType heap,
                                         final int offset) {
        if (!this.features.has(feature)) {
            require(feature, "reference type " + BoundedText.of(heap.toString()), offset);
        }
    }

    /**
     * Applies proposal gates introduced by abstract and indexed heap types.
     *
     * @param heap the decoded heap type
     * @param offset the heap type's first byte
     * @throws DecodeFailure if a required feature is disabled
     */
    void requireHeapType(@NotNull final HeapType heap, final int offset) {
        if (heap instanceof HeapType.Indexed) {
            requireReferenceFeature(WasmFeature.FUNCTION_REFERENCES, heap, offset);
            return;
        }
        final AbsHeapType abstractType = (AbsHeapType) heap;
        switch (abstractType) {
            case ANY, EQ, I31, STRUCT, ARRAY, NONE, NOFUNC, NOEXTERN ->
                    require(WasmFeature.GC, "reference type " + abstractType, offset);
            case EXN, NOEXN -> require(WasmFeature.EXCEPTIONS, "reference type " + abstractType, offset);
            case FUNC, EXTERN -> {
                // The base reference-types proposal introduces these heap types.
            }
            default -> throw new AssertionError("unhandled abstract heap type " + abstractType);
        }
    }
}

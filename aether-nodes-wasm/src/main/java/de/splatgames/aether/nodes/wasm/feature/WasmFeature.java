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

package de.splatgames.aether.nodes.wasm.feature;

/**
 * Names independently selectable standardized WebAssembly language features.
 *
 * <p>Declaration order is stable and determines {@link WasmFeatures#asSet()} and textual order. New standardized
 * features may be appended in later releases, so source-compatible switches require a {@code default} branch. The enum
 * is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WasmFeatures
 */
public enum WasmFeature {
    /**
     * Enables the mutable-globals proposal for imported and exported mutable globals.
     */
    MUTABLE_GLOBALS,
    /**
     * Enables the sign-extension-operations proposal.
     */
    SIGN_EXTENSION,
    /**
     * Enables the nontrapping-float-to-int-conversions proposal.
     */
    NON_TRAPPING_FLOAT_TO_INT,
    /**
     * Enables the multi-value proposal for function and block result arity.
     */
    MULTI_VALUE,
    /**
     * Enables the reference-types proposal.
     */
    REFERENCE_TYPES,
    /**
     * Enables the complete bulk-memory-operations proposal.
     */
    BULK_MEMORY,
    /**
     * Enables Lime's bulk-memory subset containing only {@code memory.copy} and {@code memory.fill}; either this
     * feature or {@link #BULK_MEMORY} accepts those instructions.
     */
    BULK_MEMORY_OPT,
    /**
     * Enables Lime's reference-types subset for an overlong LEB table index on {@code call_indirect}; either this
     * feature or {@link #REFERENCE_TYPES} accepts that encoding.
     */
    CALL_INDIRECT_OVERLONG,
    /**
     * Enables the fixed-width SIMD proposal.
     */
    SIMD,
    /**
     * Enables the relaxed-SIMD proposal. Its operations are also subject to {@link #SIMD}, which introduces
     * {@code v128}.
     */
    RELAXED_SIMD,
    /**
     * Enables the tail-call proposal. {@code return_call_ref} additionally requires
     * {@link #FUNCTION_REFERENCES}.
     */
    TAIL_CALL,
    /**
     * Enables the extended-constant-expressions proposal.
     */
    EXTENDED_CONST,
    /**
     * Enables the typed function-references proposal.
     */
    FUNCTION_REFERENCES,
    /**
     * Enables the garbage-collection proposal and its recursive aggregate types.
     */
    GC,
    /**
     * Enables the multiple-memories proposal.
     */
    MULTI_MEMORY,
    /**
     * Enables the standardized exception-handling proposal, excluding legacy exception opcodes.
     */
    EXCEPTIONS,
    /**
     * Enables the memory64 proposal.
     */
    MEMORY64,
    /**
     * Controls whether recorded branch hints are written as the {@code metadata.code.branch_hint} custom section;
     * placement of hints is checked either way.
     */
    BRANCH_HINTING
}

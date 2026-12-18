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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;

/**
 * Defines implementation limits from the WebAssembly JavaScript interface.
 *
 * <p>These bounds are host implementation limits, not the core type-validity rules. A module builder checks them as
 * warnings by default and can promote them to errors. Decoding and validation use this profile by default so inputs can
 * be bounded before expensive work. Memory and table validity still follows the limits represented by their type
 * values.
 *
 * <p>The predefined profile is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WasmLimits {

    /**
     * Shared exact JavaScript-interface profile.
     */
    @NotNull
    private static final WasmLimits JS_API = new WasmLimits(
            1_073_741_824L,
            1_000_000,
            1_000_000,
            1_000_000,
            63,
            1_000_000,
            1_000_000,
            1_000_000,
            1_000_000,
            1_000_000,
            100_000,
            100_000,
            10_000_000L,
            10_000_000L,
            100,
            65_536L,
            137_438_953_471L,
            1_000,
            1_000,
            7_654_321,
            50_000,
            10_000,
            10_000);

    /**
     * Maximum encoded module size in bytes.
     */
    private final long maxModuleBytes;
    /**
     * Maximum number of types.
     */
    private final int maxTypes;
    /**
     * Maximum number of recursive type groups.
     */
    private final int maxRecGroups;
    /**
     * Maximum number of types in one recursive group.
     */
    private final int maxRecGroupSize;
    /**
     * Maximum subtype depth, with a root type at depth zero.
     */
    private final int maxSubtypeDepth;
    /**
     * Maximum number of defined functions.
     */
    private final int maxFunctions;
    /**
     * Maximum number of imports.
     */
    private final int maxImports;
    /**
     * Maximum number of exports.
     */
    private final int maxExports;
    /**
     * Maximum number of globals.
     */
    private final int maxGlobals;
    /**
     * Maximum number of exception tags.
     */
    private final int maxTags;
    /**
     * Maximum number of data segments.
     */
    private final int maxDataSegments;
    /**
     * Maximum number of tables, including imports.
     */
    private final int maxTables;
    /**
     * Maximum entries in one table.
     */
    private final long maxTableSize;
    /**
     * Maximum entries in any table initialization.
     */
    private final long maxTableInitEntries;
    /**
     * Maximum number of memories, including imports.
     */
    private final int maxMemories;
    /**
     * Maximum 32-bit memory pages.
     */
    private final long maxMemoryPages32;
    /**
     * Maximum 64-bit memory pages.
     */
    private final long maxMemoryPages64;
    /**
     * Maximum function or block parameter count.
     */
    private final int maxParams;
    /**
     * Maximum function or block result count.
     */
    private final int maxResults;
    /**
     * Maximum function-body size including local declarations.
     */
    private final int maxFunctionBodyBytes;
    /**
     * Maximum locals including parameters.
     */
    private final int maxLocals;
    /**
     * Maximum fields in one structure.
     */
    private final int maxStructFields;
    /**
     * Maximum operands of one fixed-array constructor.
     */
    private final int maxArrayNewFixed;

    /**
     * Creates one complete implementation-limit profile.
     *
     * @param maxModuleBytes maximum encoded module bytes
     * @param maxTypes maximum types
     * @param maxRecGroups maximum recursive groups
     * @param maxRecGroupSize maximum types per recursive group
     * @param maxSubtypeDepth maximum subtype depth
     * @param maxFunctions maximum defined functions
     * @param maxImports maximum imports
     * @param maxExports maximum exports
     * @param maxGlobals maximum globals
     * @param maxTags maximum exception tags
     * @param maxDataSegments maximum data segments
     * @param maxTables maximum tables including imports
     * @param maxTableSize maximum entries per table
     * @param maxTableInitEntries maximum entries per table initialization
     * @param maxMemories maximum memories including imports
     * @param maxMemoryPages32 maximum 32-bit memory pages
     * @param maxMemoryPages64 maximum 64-bit memory pages
     * @param maxParams maximum function or block parameters
     * @param maxResults maximum function or block results
     * @param maxFunctionBodyBytes maximum function-body bytes including local declarations
     * @param maxLocals maximum locals including parameters
     * @param maxStructFields maximum fields per structure
     * @param maxArrayNewFixed maximum fixed-array operands
     */
    private WasmLimits(final long maxModuleBytes,
            final int maxTypes,
            final int maxRecGroups,
            final int maxRecGroupSize,
            final int maxSubtypeDepth,
            final int maxFunctions,
            final int maxImports,
            final int maxExports,
            final int maxGlobals,
            final int maxTags,
            final int maxDataSegments,
            final int maxTables,
            final long maxTableSize,
            final long maxTableInitEntries,
            final int maxMemories,
            final long maxMemoryPages32,
            final long maxMemoryPages64,
            final int maxParams,
            final int maxResults,
            final int maxFunctionBodyBytes,
            final int maxLocals,
            final int maxStructFields,
            final int maxArrayNewFixed) {
        this.maxModuleBytes = maxModuleBytes;
        this.maxTypes = maxTypes;
        this.maxRecGroups = maxRecGroups;
        this.maxRecGroupSize = maxRecGroupSize;
        this.maxSubtypeDepth = maxSubtypeDepth;
        this.maxFunctions = maxFunctions;
        this.maxImports = maxImports;
        this.maxExports = maxExports;
        this.maxGlobals = maxGlobals;
        this.maxTags = maxTags;
        this.maxDataSegments = maxDataSegments;
        this.maxTables = maxTables;
        this.maxTableSize = maxTableSize;
        this.maxTableInitEntries = maxTableInitEntries;
        this.maxMemories = maxMemories;
        this.maxMemoryPages32 = maxMemoryPages32;
        this.maxMemoryPages64 = maxMemoryPages64;
        this.maxParams = maxParams;
        this.maxResults = maxResults;
        this.maxFunctionBodyBytes = maxFunctionBodyBytes;
        this.maxLocals = maxLocals;
        this.maxStructFields = maxStructFields;
        this.maxArrayNewFixed = maxArrayNewFixed;
    }

    /**
     * Returns the exact WebAssembly JavaScript-interface implementation limits.
     *
     * @return the shared immutable JavaScript-interface profile
     */
    @NotNull
    @Contract(pure = true)
    public static WasmLimits jsApi() {
        return JS_API;
    }

    /**
     * Returns the maximum encoded module size in bytes.
     *
     * @return the maximum encoded module size in bytes
     */
    public long maxModuleBytes() {
        return this.maxModuleBytes;
    }

    /**
     * Returns the maximum number of types.
     *
     * @return the maximum number of types
     */
    public int maxTypes() {
        return this.maxTypes;
    }

    /**
     * Returns the maximum number of recursive type groups.
     *
     * @return the maximum number of recursive type groups
     */
    public int maxRecGroups() {
        return this.maxRecGroups;
    }

    /**
     * Returns the maximum number of types in one recursive group.
     *
     * @return the maximum number of types in one recursive group
     */
    public int maxRecGroupSize() {
        return this.maxRecGroupSize;
    }

    /**
     * Returns the maximum subtype depth, where a type without a supertype has depth zero.
     *
     * @return the maximum subtype depth, where a type without a supertype has depth zero
     */
    public int maxSubtypeDepth() {
        return this.maxSubtypeDepth;
    }

    /**
     * Returns the maximum number of defined functions.
     *
     * @return the maximum number of defined functions
     */
    public int maxFunctions() {
        return this.maxFunctions;
    }

    /**
     * Returns the maximum number of imports.
     *
     * @return the maximum number of imports
     */
    public int maxImports() {
        return this.maxImports;
    }

    /**
     * Returns the maximum number of exports.
     *
     * @return the maximum number of exports
     */
    public int maxExports() {
        return this.maxExports;
    }

    /**
     * Returns the maximum number of globals.
     *
     * @return the maximum number of globals
     */
    public int maxGlobals() {
        return this.maxGlobals;
    }

    /**
     * Returns the maximum number of exception tags.
     *
     * @return the maximum number of exception tags
     */
    public int maxTags() {
        return this.maxTags;
    }

    /**
     * Returns the maximum number of data segments.
     *
     * @return the maximum number of data segments
     */
    public int maxDataSegments() {
        return this.maxDataSegments;
    }

    /**
     * Returns the maximum number of tables, including imported tables.
     *
     * @return the maximum number of tables, including imported tables
     */
    public int maxTables() {
        return this.maxTables;
    }

    /**
     * Returns the maximum number of entries in one table.
     *
     * @return the maximum number of entries in one table
     */
    public long maxTableSize() {
        return this.maxTableSize;
    }

    /**
     * Returns the maximum entries consumed by any one table initialization.
     *
     * @return the maximum entries consumed by any one table initialization
     */
    public long maxTableInitEntries() {
        return this.maxTableInitEntries;
    }

    /**
     * Returns the maximum number of memories, including imported memories.
     *
     * @return the maximum number of memories, including imported memories
     */
    public int maxMemories() {
        return this.maxMemories;
    }

    /**
     * Returns the maximum number of 64 KiB pages in a 32-bit memory.
     *
     * @return the maximum number of 64 KiB pages in a 32-bit memory
     */
    public long maxMemoryPages32() {
        return this.maxMemoryPages32;
    }

    /**
     * Returns the maximum number of 64 KiB pages in a 64-bit memory.
     *
     * @return the maximum number of 64 KiB pages in a 64-bit memory
     */
    public long maxMemoryPages64() {
        return this.maxMemoryPages64;
    }

    /**
     * Returns the maximum parameter count of a function or block type.
     *
     * @return the maximum parameter count of a function or block type
     */
    public int maxParams() {
        return this.maxParams;
    }

    /**
     * Returns the maximum result count of a function or block type.
     *
     * @return the maximum result count of a function or block type
     */
    public int maxResults() {
        return this.maxResults;
    }

    /**
     * Returns the maximum encoded function-body bytes, including local declarations.
     *
     * @return the maximum encoded function-body bytes, including local declarations
     */
    public int maxFunctionBodyBytes() {
        return this.maxFunctionBodyBytes;
    }

    /**
     * Returns the maximum locals in a function, including parameters.
     *
     * @return the maximum locals in a function, including parameters
     */
    public int maxLocals() {
        return this.maxLocals;
    }

    /**
     * Returns the maximum field count of one structure type.
     *
     * @return the maximum field count of one structure type
     */
    public int maxStructFields() {
        return this.maxStructFields;
    }

    /**
     * Returns the maximum operand count of one fixed-array constructor.
     *
     * @return the maximum operand count of one fixed-array constructor
     */
    public int maxArrayNewFixed() {
        return this.maxArrayNewFixed;
    }

    /**
     * Compares every limit in accessor order.
     *
     * @param other the candidate profile
     * @return {@code true} for another profile with every same limit
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WasmLimits limits)) {
            return false;
        }
        return this.maxModuleBytes == limits.maxModuleBytes
                && this.maxTypes == limits.maxTypes
                && this.maxRecGroups == limits.maxRecGroups
                && this.maxRecGroupSize == limits.maxRecGroupSize
                && this.maxSubtypeDepth == limits.maxSubtypeDepth
                && this.maxFunctions == limits.maxFunctions
                && this.maxImports == limits.maxImports
                && this.maxExports == limits.maxExports
                && this.maxGlobals == limits.maxGlobals
                && this.maxTags == limits.maxTags
                && this.maxDataSegments == limits.maxDataSegments
                && this.maxTables == limits.maxTables
                && this.maxTableSize == limits.maxTableSize
                && this.maxTableInitEntries == limits.maxTableInitEntries
                && this.maxMemories == limits.maxMemories
                && this.maxMemoryPages32 == limits.maxMemoryPages32
                && this.maxMemoryPages64 == limits.maxMemoryPages64
                && this.maxParams == limits.maxParams
                && this.maxResults == limits.maxResults
                && this.maxFunctionBodyBytes == limits.maxFunctionBodyBytes
                && this.maxLocals == limits.maxLocals
                && this.maxStructFields == limits.maxStructFields
                && this.maxArrayNewFixed == limits.maxArrayNewFixed;
    }

    /**
     * Hashes every limit deterministically in accessor order.
     *
     * @return the array-style hash of all 23 values
     */
    @Override
    public int hashCode() {
        return Arrays.hashCode(new long[]{
                this.maxModuleBytes,
                this.maxTypes,
                this.maxRecGroups,
                this.maxRecGroupSize,
                this.maxSubtypeDepth,
                this.maxFunctions,
                this.maxImports,
                this.maxExports,
                this.maxGlobals,
                this.maxTags,
                this.maxDataSegments,
                this.maxTables,
                this.maxTableSize,
                this.maxTableInitEntries,
                this.maxMemories,
                this.maxMemoryPages32,
                this.maxMemoryPages64,
                this.maxParams,
                this.maxResults,
                this.maxFunctionBodyBytes,
                this.maxLocals,
                this.maxStructFields,
                this.maxArrayNewFixed
        });
    }

    /**
     * Returns the predefined profile name or a complete accessor-order field dump.
     *
     * @return {@code WasmLimits[js-api]} for the predefined profile
     */
    @NotNull
    @Override
    public String toString() {
        if (this.equals(JS_API)) {
            return "WasmLimits[js-api]";
        }
        return "WasmLimits[maxModuleBytes=" + this.maxModuleBytes
                + ", maxTypes=" + this.maxTypes
                + ", maxRecGroups=" + this.maxRecGroups
                + ", maxRecGroupSize=" + this.maxRecGroupSize
                + ", maxSubtypeDepth=" + this.maxSubtypeDepth
                + ", maxFunctions=" + this.maxFunctions
                + ", maxImports=" + this.maxImports
                + ", maxExports=" + this.maxExports
                + ", maxGlobals=" + this.maxGlobals
                + ", maxTags=" + this.maxTags
                + ", maxDataSegments=" + this.maxDataSegments
                + ", maxTables=" + this.maxTables
                + ", maxTableSize=" + this.maxTableSize
                + ", maxTableInitEntries=" + this.maxTableInitEntries
                + ", maxMemories=" + this.maxMemories
                + ", maxMemoryPages32=" + this.maxMemoryPages32
                + ", maxMemoryPages64=" + this.maxMemoryPages64
                + ", maxParams=" + this.maxParams
                + ", maxResults=" + this.maxResults
                + ", maxFunctionBodyBytes=" + this.maxFunctionBodyBytes
                + ", maxLocals=" + this.maxLocals
                + ", maxStructFields=" + this.maxStructFields
                + ", maxArrayNewFixed=" + this.maxArrayNewFixed + ']';
    }
}

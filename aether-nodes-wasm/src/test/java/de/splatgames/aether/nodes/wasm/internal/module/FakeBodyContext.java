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

import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.handle.DataHandle;
import de.splatgames.aether.nodes.wasm.handle.ElemHandle;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import de.splatgames.aether.nodes.wasm.handle.GlobalHandle;
import de.splatgames.aether.nodes.wasm.handle.MemoryHandle;
import de.splatgames.aether.nodes.wasm.handle.TableHandle;
import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.handle.TypeHandle;
import de.splatgames.aether.nodes.wasm.internal.ByteSink;
import de.splatgames.aether.nodes.wasm.internal.HeapLattice;
import de.splatgames.aether.nodes.wasm.internal.body.BodyContext;
import de.splatgames.aether.nodes.wasm.type.AbsHeapType;
import de.splatgames.aether.nodes.wasm.type.CompositeType;
import de.splatgames.aether.nodes.wasm.type.HeapType;
import de.splatgames.aether.nodes.wasm.type.RefType;
import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Adapts a real type registry to body-encoder tests that do not resolve module handles.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FakeBodyContext implements BodyContext {

    /**
     * Enabled feature profile.
     */
    @NotNull
    private final WasmFeatures features;

    /**
     * Real type registry under test.
     */
    @NotNull
    private final TypeRegistry types;

    /**
     * Test-only composite handle returned without registering it in the real type registry.
     */
    @Nullable
    private TypeHandle testCompositeHandle;

    /**
     * Test-only composite paired with {@link #testCompositeHandle}.
     */
    @Nullable
    private CompositeType testComposite;

    /**
     * Test-only data-segment handle assigned index zero.
     */
    @Nullable
    private DataHandle testData;

    /**
     * Test-only element-segment handle assigned index zero.
     */
    @Nullable
    private ElemHandle testElement;

    /**
     * Reference type exposed by {@link #testElement}.
     */
    @Nullable
    private RefType testElementType;

    /**
     * Whether a successful instruction recorded data-index use.
     */
    private boolean dataIndexUsed;

    /**
     * Creates a context with a selected feature profile.
     *
     * @param features enabled features
     * @throws NullPointerException if {@code features} is {@code null}
     */
    public FakeBodyContext(@NotNull final WasmFeatures features) {
        this.features = Objects.requireNonNull(features, "features");
        final AtomicInteger serials = new AtomicInteger();
        this.types = new TypeRegistry(211, features, serials::incrementAndGet);
    }

    /**
     * Overrides one composite lookup for a defensive body-encoder test.
     *
     * @param handle identity returned by the override
     * @param composite composite paired with {@code handle}
     */
    public void setTestComposite(@NotNull final TypeHandle handle, @NotNull final CompositeType composite) {
        this.testCompositeHandle = Objects.requireNonNull(handle, "handle");
        this.testComposite = Objects.requireNonNull(composite, "composite");
    }

    /**
     * Assigns test data and element segments index zero.
     *
     * @param data data-segment identity
     * @param element element-segment identity
     * @param elementType element-segment reference type
     */
    public void setTestSegments(@NotNull final DataHandle data,
            @NotNull final ElemHandle element,
            @NotNull final RefType elementType) {
        this.testData = Objects.requireNonNull(data, "data");
        this.testElement = Objects.requireNonNull(element, "element");
        this.testElementType = Objects.requireNonNull(elementType, "elementType");
    }

    /**
     * Reports whether a successful instruction recorded data-index use.
     *
     * @return whether use was recorded
     */
    public boolean dataIndexUsed() {
        return this.dataIndexUsed;
    }

    /**
     * Returns the configured feature profile.
     *
     * @return immutable enabled features
     */
    @NotNull
    @Override
    public WasmFeatures features() {
        return this.features;
    }

    /**
     * Validates a value type through the real registry.
     *
     * @param type value type
     * @param subject diagnostic subject
     */
    @Override
    public void requireValType(@NotNull final ValType type, @NotNull final String subject) {
        this.types.requireValType(type, subject);
    }

    /**
     * Encodes a value type through the real registry.
     *
     * @param sink destination buffer
     * @param type value type
     */
    @Override
    public void encodeValType(@NotNull final ByteSink sink, @NotNull final ValType type) {
        this.types.encodeValType(sink, type);
    }

    /**
     * Tests value-type assignability through the real registry.
     *
     * @param sub actual type
     * @param sup expected type
     * @return whether the actual type matches
     */
    @Override
    public boolean matches(@NotNull final ValType sub, @NotNull final ValType sup) {
        if (sub instanceof final RefType subReference && sup instanceof final RefType supReference
                && (!subReference.nullable() || supReference.nullable())) {
            final HeapType subHeap = subReference.heapType();
            final HeapType supHeap = supReference.heapType();
            final boolean subTest = isTestHeap(subHeap);
            final boolean supTest = isTestHeap(supHeap);
            if (subTest && supTest) {
                return true;
            }
            if (subTest && supHeap instanceof final AbsHeapType supAbstract) {
                return HeapLattice.definedMatchesAbstract(testKind(), supAbstract);
            }
            if (supTest && subHeap instanceof final AbsHeapType subAbstract) {
                return HeapLattice.abstractMatchesDefined(subAbstract, testKind());
            }
        }
        return this.types.matches(sub, sup);
    }

    /**
     * Resolves a composite through the real registry or the defensive test override.
     *
     * @param type symbolic type handle
     * @return canonical composite type
     */
    @NotNull
    @Override
    public CompositeType composite(@NotNull final TypeHandle type) {
        if (type.equals(this.testCompositeHandle)) {
            return Objects.requireNonNull(this.testComposite, "testComposite");
        }
        return this.types.composite(type);
    }

    /**
     * Resolves the hierarchy root through the registry or the defensive composite override.
     *
     * @param type abstract or indexed heap type
     * @return hierarchy root
     */
    @NotNull
    @Override
    public AbsHeapType topHeapType(@NotNull final HeapType type) {
        if (type instanceof final HeapType.Indexed indexed && indexed.type().equals(this.testCompositeHandle)) {
            return HeapLattice.top(HeapLattice.DefinedKind.of(
                    Objects.requireNonNull(this.testComposite, "testComposite")));
        }
        return this.types.topHeapType(type);
    }

    /**
     * Rejects a function-handle lookup in the fake.
     *
     * @param function function handle
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public TypeHandle functionTypeHandle(@NotNull final FuncHandle function) {
        throw unsupportedHandles();
    }

    /**
     * Resolves the configured element segment and rejects every other handle.
     *
     * @param segment element-segment handle
     * @return configured element reference type
     * @throws UnsupportedOperationException if the handle is not configured
     */
    @NotNull
    @Override
    public RefType elementType(@NotNull final ElemHandle segment) {
        if (segment.equals(this.testElement)) {
            return Objects.requireNonNull(this.testElementType, "testElementType");
        }
        throw unsupportedHandles();
    }

    /**
     * Validates a heap type through the real registry.
     *
     * @param type heap type
     * @param subject diagnostic subject
     */
    @Override
    public void requireHeapType(@NotNull final HeapType type, @NotNull final String subject) {
        this.types.requireHeapType(type, subject);
    }

    /**
     * Encodes a heap type through the real registry.
     *
     * @param sink destination buffer
     * @param type heap type
     */
    @Override
    public void encodeHeapType(@NotNull final ByteSink sink, @NotNull final HeapType type) {
        this.types.encodeHeapType(sink, type);
    }

    /**
     * Rejects a function-index lookup in the fake.
     *
     * @param function symbolic function handle
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public int functionIndex(@NotNull final FuncHandle function) {
        throw unsupportedHandles();
    }

    /**
     * Rejects a table-index lookup in the fake.
     *
     * @param table symbolic table handle
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public int tableIndex(@NotNull final TableHandle table) {
        throw unsupportedHandles();
    }

    /**
     * Rejects a memory-index lookup in the fake.
     *
     * @param memory symbolic memory handle
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public int memoryIndex(@NotNull final MemoryHandle memory) {
        throw unsupportedHandles();
    }

    /**
     * Rejects a global-index lookup in the fake.
     *
     * @param global symbolic global handle
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public int globalIndex(@NotNull final GlobalHandle global) {
        throw unsupportedHandles();
    }

    /**
     * Rejects a tag-index lookup in the fake.
     *
     * @param tag symbolic tag handle
     * @return never returns normally
     * @throws UnsupportedOperationException always
     */
    @Override
    public int tagIndex(@NotNull final TagHandle tag) {
        throw unsupportedHandles();
    }

    /**
     * Resolves a canonical type index through the real registry or the defensive test override.
     *
     * @param type symbolic type handle
     * @return canonical type index
     */
    @Override
    public int typeIndex(@NotNull final TypeHandle type) {
        if (type.equals(this.testCompositeHandle)) {
            return 0;
        }
        return this.types.typeIndex(type);
    }

    /**
     * Resolves the configured data segment and rejects every other handle.
     *
     * @param data symbolic data-segment handle
     * @return zero for the configured segment
     * @throws UnsupportedOperationException if the handle is not configured
     */
    @Override
    public int dataIndex(@NotNull final DataHandle data) {
        if (data.equals(this.testData)) {
            return 0;
        }
        throw unsupportedHandles();
    }

    /**
     * Resolves the configured element segment and rejects every other handle.
     *
     * @param element symbolic element-segment handle
     * @return zero for the configured segment
     * @throws UnsupportedOperationException if the handle is not configured
     */
    @Override
    public int elemIndex(@NotNull final ElemHandle element) {
        if (element.equals(this.testElement)) {
            return 0;
        }
        throw unsupportedHandles();
    }

    /**
     * Rejects module reference registration in the fake.
     *
     * @param function referenced function
     * @throws UnsupportedOperationException always
     */
    @Override
    public void declareBodyReference(@NotNull final FuncHandle function) {
        throw unsupportedHandles();
    }

    /**
     * Records successful use of a data index by the instruction under test.
     */
    @Override
    public void recordDataIndexUse() {
        this.dataIndexUsed = true;
    }

    /**
     * Reports whether one heap type names the configured test composite.
     *
     * @param type candidate heap type
     * @return whether the indexed identity is the override
     */
    private boolean isTestHeap(@NotNull final HeapType type) {
        return type instanceof final HeapType.Indexed indexed
                && indexed.type().equals(this.testCompositeHandle);
    }

    /**
     * Returns the configured test composite's defined kind.
     *
     * @return function, structure or array kind
     */
    @NotNull
    private HeapLattice.DefinedKind testKind() {
        return HeapLattice.DefinedKind.of(Objects.requireNonNull(this.testComposite, "testComposite"));
    }

    /**
     * Creates the stable unsupported-handle failure used by fake-only tests.
     *
     * @return a new unsupported-operation exception
     */
    @NotNull
    private static UnsupportedOperationException unsupportedHandles() {
        return new UnsupportedOperationException("handle lookups are tested through WasmModuleBuilder");
    }
}

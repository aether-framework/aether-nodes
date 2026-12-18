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

package de.splatgames.aether.nodes.wasm;

import de.splatgames.aether.nodes.wasm.code.CodeBuilder;
import de.splatgames.aether.nodes.wasm.handle.FuncHandle;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Separates a function declaration from its exactly-once body encoding.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmDeferredFunction :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final DeferredFunction run = module.deferredFunction("run", FuncType.empty());
 * module.exportFunction("run", run.handle());
 * run.encode(code -> {
 *     code.newLocal(NumType.I32, "counter");
 *     code.mark(Span.of(0, 4, 9));
 * });
 * final WasmBinary binary = module.build();
 * final FunctionLayout layout = binary.functions().getFirst();
 * return binary.size() + " " + layout.bodyStart() + ".." + layout.bodyEnd() + " " + binary.spanAt(34);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * The {@link #handle()} is available immediately for exports and references. {@link #encode(Consumer)} accepts one
 * body exactly once; a callback failure propagates unchanged and permanently leaves the body failed.
 *
 * <h2>Thread safety</h2>
 * Different deferred functions may encode concurrently. Calls racing for one function are serialized so exactly one
 * callback starts. The callback and its {@link CodeBuilder} run on the calling thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DeferredFunction {

    /**
     * Symbolic handle of the pending function.
     */
    @NotNull
    private final FuncHandle handle;

    /**
     * Encodes a supplied body into the pending function entry.
     */
    @NotNull
    private final Consumer<Consumer<CodeBuilder>> encoder;

    /**
     * Creates a deferred body capability for one owned function entry.
     *
     * @param handle symbolic handle of the pending function
     * @param encoder action that encodes a body into the pending entry of the owning module
     * @throws NullPointerException if an argument is {@code null}
     */
    @ApiStatus.Internal
    public DeferredFunction(@NotNull final FuncHandle handle,
            @NotNull final Consumer<Consumer<CodeBuilder>> encoder) {
        this.handle = Objects.requireNonNull(handle, "handle");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
    }

    /**
     * Returns the declared function handle before or after body encoding.
     *
     * @return the immutable index-bearing symbolic handle
     */
    @NotNull
    public FuncHandle handle() {
        return this.handle;
    }

    /**
     * Encodes the function body exactly once on the calling thread.
     *
     * @param body body callback
     * @throws NullPointerException if {@code body} is {@code null}
     * @throws IllegalStateException if module build or encoding of the body has already started
     * @throws WasmBuildException if body construction violates a WebAssembly contract
     */
    public void encode(@NotNull final Consumer<CodeBuilder> body) {
        this.encoder.accept(Objects.requireNonNull(body, "body"));
    }

    /**
     * Returns a bounded description containing the symbolic function reference.
     *
     * @return text in the form {@code DeferredFunction[func $name]}
     */
    @NotNull
    @Override
    public String toString() {
        return "DeferredFunction[" + this.handle + ']';
    }
}

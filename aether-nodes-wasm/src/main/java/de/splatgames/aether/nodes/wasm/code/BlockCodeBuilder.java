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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.WasmBuildException;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Builds the nested body of one structured WebAssembly instruction.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=wasmCodeBuilder :
 * final WasmModuleBuilder module = WasmModuleBuilder.create();
 * final FuncHandle sum = module.function("sum",
 *         FuncType.of(List.of(NumType.I32), List.of(NumType.I32)), code -> {
 *             final Local n = code.param(0);
 *             final Local total = code.newLocal(NumType.I32, "total");
 *             code.block(BlockType.empty(), exit -> exit.loop(BlockType.empty(), again -> again
 *                     .localGet(n).i32Eqz().brIf(exit.breakLabel())
 *                     .localGet(total).localGet(n).i32Add().localSet(total)
 *                     .localGet(n).i32Const(1).i32Sub().localSet(n)
 *                     .br(again.breakLabel())));
 *             code.localGet(total);
 *         });
 * module.exportFunction("sum", sum);
 * return HexFormat.ofDelimiter(" ").formatHex(module.build().bytes());
 * }
 * <!-- @formatter:on -->
 *
 * <p>The break label belongs to the structured instruction whose callback received the builder. Branching to it leaves
 * a block, conditional or exception region, while a loop label restarts the loop. For a {@code tryTable} callback it
 * targets the {@code try_table} itself and carries that instruction's result types. The catch clauses of that same
 * {@code try_table} cannot target this label because their targets resolve before the callback and its label exist.
 * A nested {@code tryTable} may target an enclosing {@code try_table} label. A label is valid only while its structured
 * instruction remains open.
 *
 * <p>The lifecycle and thread-confinement rules of {@link CodeBuilder} apply.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Label
 */
@ApiStatus.NonExtendable
public interface BlockCodeBuilder extends CodeBuilder {

    /**
     * Returns the branch target of the enclosing structured instruction.
     *
     * @return the body-owned label
     * @throws WasmBuildException if the builder is called from another thread
     * @throws IllegalStateException if the structured-instruction callback has ended
     */
    @NotNull
    Label breakLabel();
}

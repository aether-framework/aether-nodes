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

package de.splatgames.aether.nodes.wasm.decode.module;

import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Iterator;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Represents a checked WebAssembly expression as a retained byte range with lazy instruction iteration.
 *
 * <p>Each iterator re-decodes one instruction per {@link Iterator#next()} call and allocates no instruction list. The
 * bytes were copied by {@link WasmReader} and checked eagerly, so an iteration failure indicates a broken internal
 * contract and becomes {@link IllegalStateException}. Iteration performs work linear in the expression's byte length
 * and
 * does not poll cancellation. Independent iterators can be used concurrently. Equality is by object identity. Instances
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DecodedInstruction
 */
public final class DecodedExpression implements Iterable<DecodedInstruction> {

    /**
     * Inclusive first instruction offset.
     */
    private final int offset;

    /**
     * Exclusive offset after the final end instruction.
     */
    private final int end;

    /**
     * Checked instruction count including the final end.
     */
    private final int instructionCount;

    /**
     * Source of fresh lazy iterators over the checked instructions.
     */
    @NotNull
    private final Supplier<Iterator<DecodedInstruction>> instructions;

    /**
     * Creates one retained expression after eager structural checking.
     *
     * @param offset the inclusive first instruction offset
     * @param end the exclusive offset after the final end
     * @param instructionCount the positive instruction count including the final end
     * @param instructions the source of fresh lazy iterators over the checked instructions
     * @throws NullPointerException if {@code instructions} is {@code null}
     * @throws IllegalArgumentException if the range or count is invalid
     */
    @ApiStatus.Internal
    public DecodedExpression(final int offset,
            final int end,
            final int instructionCount,
            @NotNull final Supplier<Iterator<DecodedInstruction>> instructions) {
        if (offset < 0 || end <= offset || instructionCount <= 0) {
            throw new IllegalArgumentException("decoded expression range and instruction count must be valid");
        }
        this.offset = offset;
        this.end = end;
        this.instructionCount = instructionCount;
        this.instructions = Objects.requireNonNull(instructions, "instructions");
    }

    /**
     * Returns the module-absolute first instruction byte.
     *
     * @return the module-absolute first instruction byte
     */
    @Contract(pure = true)
    public int offset() {
        return this.offset;
    }

    /**
     * Returns the exclusive module-absolute offset after the final end instruction.
     *
     * @return the exclusive module-absolute offset after the final end instruction
     */
    @Contract(pure = true)
    public int end() {
        return this.end;
    }

    /**
     * Returns the checked instruction count including the final end.
     *
     * @return the checked instruction count including the final end
     */
    @Contract(pure = true)
    public int instructionCount() {
        return this.instructionCount;
    }

    /**
     * Returns a fresh lazy iterator beginning at the first instruction.
     *
     * @return a new independent iterator
     */
    @NotNull
    @Override
    public Iterator<DecodedInstruction> iterator() {
        return this.instructions.get();
    }

    /**
     * Returns a bounded byte-range and instruction-count summary.
     *
     * @return a bounded byte-range and instruction-count summary
     */
    @NotNull
    @Override
    public String toString() {
        return "DecodedExpression[offset=" + this.offset + ", end=" + this.end
                + ", instructions=" + this.instructionCount + ']';
    }
}

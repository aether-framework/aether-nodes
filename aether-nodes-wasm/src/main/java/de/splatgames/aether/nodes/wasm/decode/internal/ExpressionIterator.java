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

import de.splatgames.aether.nodes.wasm.decode.module.DecodedInstruction;
import org.jetbrains.annotations.NotNull;

import java.util.Iterator;
import java.util.NoSuchElementException;

/**
 * Re-decodes one checked instruction per step over an immutable byte range.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExpressionIterator implements Iterator<DecodedInstruction> {

    /**
     * Cursor bounded to the checked expression range.
     */
    @NotNull
    private final ByteReader reader;

    /**
     * Stateless no-poll instruction decoder.
     */
    @NotNull
    private final InstructionReader instructionReader;

    /**
     * Number of instructions not yet returned.
     */
    private int remaining;

    /**
     * Creates one independent lazy iterator.
     *
     * @param reader the expression-range cursor
     * @param instructionReader the stateless instruction decoder
     * @param remaining the checked instruction count
     */
    public ExpressionIterator(@NotNull final ByteReader reader, @NotNull final InstructionReader instructionReader,
                              final int remaining) {
        this.reader = reader;
        this.instructionReader = instructionReader;
        this.remaining = remaining;
    }

    /**
     * Reports whether another checked instruction remains.
     *
     * @return {@code true} until the recorded count is exhausted
     */
    @Override
    public boolean hasNext() {
        return this.remaining != 0;
    }

    /**
     * Re-decodes and returns the next checked instruction.
     *
     * @return a fresh immutable instruction
     * @throws NoSuchElementException if the iterator is exhausted
     * @throws IllegalStateException if retained bytes violate the earlier checked contract
     */
    @NotNull
    @Override
    public DecodedInstruction next() {
        if (this.remaining == 0) {
            throw new NoSuchElementException("decoded expression iterator is exhausted");
        }
        try {
            final DecodedInstruction instruction = this.instructionReader.instruction(this.reader);
            this.remaining--;
            return instruction;
        } catch (final DecodeFailure failure) {
            throw new IllegalStateException(
                    "retained decoded expression bytes violate the checked decoder contract",
                    failure);
        }
    }

    /**
     * Rejects mutation of the immutable decoded expression.
     *
     * @throws UnsupportedOperationException always
     */
    @Override
    public void remove() {
        throw new UnsupportedOperationException("decoded expression iterators are immutable");
    }
}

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

import de.splatgames.aether.nodes.wasm.decode.WasmProblem;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Carries one already-bound decoding problem between checked read sites and the decoder boundary.
 *
 * <p>The exception is stackless because malformed bytes are an ordinary result, not a Java failure. It never escapes
 * the
 * public reader.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DecodeFailure extends RuntimeException {

    /**
     * Serialization identifier for the internal stackless carrier.
     */
    private static final long serialVersionUID = 1L;

    /**
     * Terminal problem represented by this control transfer.
     */
    @NotNull
    private final WasmProblem problem;

    /**
     * Creates one stackless failure carrier.
     *
     * @param problem the terminal decoding problem
     * @throws NullPointerException if {@code problem} is {@code null}
     */
    DecodeFailure(@NotNull final WasmProblem problem) {
        super(null, null, false, false);
        this.problem = Objects.requireNonNull(problem, "problem");
    }

    /**
     * Returns the terminal decoding problem.
     *
     * @return the non-null problem converted at the reader boundary
     */
    @NotNull
    WasmProblem problem() {
        return this.problem;
    }
}

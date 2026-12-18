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

package de.splatgames.aether.nodes.analysis.unify;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * Identifies an inference variable by its zero-based table index.
 *
 * <p>A handle carries no table identity. A table rejects an index outside its current size, but it cannot detect a
 * handle from another table when that handle's index is valid locally. Callers therefore keep variables with the table
 * that created them.
 *
 * <p>Instances are immutable and thread-safe. Their hash is the index, so distinct indices have distinct hashes.
 *
 * @param index the non-negative variable index
 * @author Erik Pförtner
 * @since 0.1.0
 * @see UnificationTable#newVar(int)
 */
public record InferenceVar(@Range(from = 0, to = Integer.MAX_VALUE) int index) {

    /**
     * Validates that the index can address a table slot.
     *
     * @throws IllegalArgumentException if {@code index} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public InferenceVar {
        if (index < 0) {
            throw new IllegalArgumentException("index must not be negative: " + index);
        }
    }

    /**
     * Returns the compact variable spelling used in diagnostics and debug output.
     *
     * @return a question mark followed by the decimal index
     */
    @NotNull
    @Override
    public String toString() {
        return "?" + this.index;
    }
}

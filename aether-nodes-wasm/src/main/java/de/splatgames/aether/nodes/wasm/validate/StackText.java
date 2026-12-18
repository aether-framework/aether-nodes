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

package de.splatgames.aether.nodes.wasm.validate;

import de.splatgames.aether.nodes.wasm.type.ValType;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.StringJoiner;

/**
 * Renders a bounded operand-stack suffix for validation diagnostics.
 *
 * <p>Mirrors the stack rendering of {@code WasmBuildException}; a formatting change in one is applied to the other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StackText {

    /**
     * Maximum number of topmost entries included in one detail.
     */
    private static final int MAX_ENTRIES = 16;

    /**
     * Prevents construction of the stateless renderer.
     */
    private StackText() {
    }

    /**
     * Renders at most the top sixteen entries while preserving bottom-first order.
     *
     * @param stack the operand stack to render
     * @return the bounded bracketed rendering
     * @throws NullPointerException if {@code stack} or an element is {@code null}
     */
    @NotNull
    static String render(@NotNull final List<ValType> stack) {
        final List<ValType> checked = List.copyOf(stack);
        final int first = Math.max(0, checked.size() - MAX_ENTRIES);
        final StringJoiner values = new StringJoiner(" ");
        for (int index = first; index < checked.size(); index++) {
            values.add(checked.get(index).toString());
        }
        if (first > 0) {
            return "[... " + values + "]";
        }
        return "[" + values + "]";
    }
}

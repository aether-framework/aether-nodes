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

package de.splatgames.aether.nodes.combinator;

import org.jetbrains.annotations.NotNull;

/**
 * Supplies the concrete package-owned facade for syntax that consumes on every success.
 *
 * @param <T> the successful value type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SyntaxForm<T> extends Syntax<T> {

    /**
     * Wraps one immutable non-nullable graph node.
     *
     * @param node the graph node
     * @throws NullPointerException if {@code node} is {@code null}
     */
    SyntaxForm(@NotNull final Node node) {
        super(node);
    }
}

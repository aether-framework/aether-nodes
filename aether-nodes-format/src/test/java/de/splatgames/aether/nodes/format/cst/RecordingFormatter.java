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

package de.splatgames.aether.nodes.format.cst;

import de.splatgames.aether.nodes.format.Doc;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Records post-order callback nodes before delegating to another test formatter.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RecordingFormatter implements NodeFormatter {

    /**
     * Formatter producing the actual documents.
     */
    @NotNull
    private final NodeFormatter delegate;

    /**
     * Callback nodes in observed order.
     */
    @NotNull
    private final List<SyntaxNode> calls = new ArrayList<>();

    /**
     * Creates an empty recording around a delegate.
     *
     * @param delegate formatter invoked after recording
     * @throws NullPointerException if {@code delegate} is {@code null}
     */
    RecordingFormatter(@NotNull final NodeFormatter delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    /**
     * Records and delegates one callback.
     *
     * @param node current node
     * @param context active context
     * @return delegate document
     */
    @NotNull
    @Override
    public Doc format(@NotNull final SyntaxNode node, @NotNull final FormatContext context) {
        this.calls.add(node);
        return this.delegate.format(node, context);
    }

    /**
     * Returns an immutable snapshot of recorded nodes.
     *
     * @return callback nodes in observed order
     */
    @NotNull
    @Unmodifiable
    List<SyntaxNode> calls() {
        return List.copyOf(this.calls);
    }
}

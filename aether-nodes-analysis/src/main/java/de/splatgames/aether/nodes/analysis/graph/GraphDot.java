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

package de.splatgames.aether.nodes.analysis.graph;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Symbol;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;

/**
 * Writes deterministic Graphviz DOT without exposing rendering details on {@link ScopeGraph}.
 *
 * <p>The escaping deliberately duplicates {@code query.GraphDump.appendEscaped}: backslashes and quotes are escaped,
 * every supported line ending becomes {@code \n}, and other C0 controls plus DEL become {@code ?}. Both copies must
 * change together because the query helper is package-private in another module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphDot {

    /**
     * Prevents construction of the static writer container.
     */
    private GraphDot() {
    }

    /**
     * Writes one complete graph in scope, declaration and CSR edge order.
     *
     * @param <S> the symbol type
     * @param <L> the label enum
     * @param graph the graph to render
     * @param out the destination
     * @throws IOException if the destination rejects output
     */
    static <S extends Symbol, L extends Enum<L>> void write(@NotNull final ScopeGraph<S, L> graph,
            @NotNull final Appendable out) throws IOException {
        final GraphStore<S, L> store = graph.store();
        final DeclarationIndex<S> declarations = store.declarations();
        out.append("digraph scopes {\n");
        for (int scope = 0; scope < store.scopeCount(); scope++) {
            out.append("  s").append(Integer.toString(scope)).append(" [label=\"")
                    .append(Integer.toString(scope));
            final String debugName = graph.debugName(store.scopeId(scope));
            if (debugName != null) {
                out.append(' ');
                appendEscaped(debugName, out);
            }
            for (int declaration = declarations.start(scope);
                 declaration < declarations.end(scope);
                 declaration++) {
                out.append("\\n");
                appendEscaped(namespaceName(declarations.namespace(declaration)), out);
                out.append(' ');
                final Name name = declarations.name(declaration);
                appendEscaped(name.text(), out);
                final int context = declarations.context(declaration);
                if (context != 0) {
                    out.append(" #").append(Integer.toString(context));
                }
            }
            out.append("\"];\n");
        }
        for (int scope = 0; scope < store.scopeCount(); scope++) {
            for (int edge = store.edgeStart(scope); edge < store.edgeEnd(scope); edge++) {
                out.append("  s").append(Integer.toString(scope))
                        .append(" -> s").append(Integer.toString(store.edgeTarget(edge)))
                        .append(" [label=\"");
                appendEscaped(store.label(store.edgeLabel(edge)).name(), out);
                out.append("\"];\n");
            }
        }
        out.append("}\n");
    }

    /**
     * Reads a namespace debug name while containing user callback failures.
     *
     * @param namespace the user namespace
     * @return its non-null name, or {@code ?} on null or runtime failure
     */
    @NotNull
    private static String namespaceName(@NotNull final Namespace namespace) {
        try {
            final String name = namespace.name();
            return name == null ? "?" : name;
        } catch (final RuntimeException ignored) {
            return "?";
        }
    }

    /**
     * Appends DOT-string-safe text with normalized line breaks and bounded control rendering.
     *
     * @param text the text to escape
     * @param out the destination
     * @throws IOException if the destination rejects output
     */
    private static void appendEscaped(@Nullable final String text, @NotNull final Appendable out) throws IOException {
        if (text == null) {
            out.append('?');
            return;
        }
        for (int index = 0; index < text.length(); index++) {
            final char value = text.charAt(index);
            switch (value) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\r' -> {
                    if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                        index++;
                    }
                    out.append("\\n");
                }
                case '\n' -> out.append("\\n");
                default -> out.append(value < 0x20 || value == 0x7F ? '?' : value);
            }
        }
    }
}

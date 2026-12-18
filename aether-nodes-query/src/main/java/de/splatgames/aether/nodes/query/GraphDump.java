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

package de.splatgames.aether.nodes.query;

import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Renders retained incremental query slots and their dependency targets as deterministic Graphviz DOT.
 *
 * <p>Each slot state is sampled at most once. Query tables are visited by definition index, retained query slots by
 * creation sequence and dependency-only targets by first reference. The renderer never follows dependencies
 * recursively.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GraphDump {

    /**
     * Maximum input-key text retained before an ellipsis.
     */
    private static final int MAX_KEY_LENGTH = 200;

    /**
     * Prevents construction of the static renderer.
     */
    private GraphDump() {
    }

    /**
     * Writes one deterministic graph from point-in-time slot state samples.
     *
     * @param out the destination
     * @param revision the revision sampled before rendering began
     * @param tables per-definition query tables indexed by definition creation order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IOException if {@code out} throws
     */
    static void write(@NotNull final Appendable out, final long revision,
                      @NotNull final ConcurrentHashMap<Object, QuerySlot>[] tables) throws IOException {
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(tables, "tables");
        final ArrayList<Node> nodes = new ArrayList<>();
        final IdentityHashMap<EngineSlot, Integer> ids = new IdentityHashMap<>();
        final IdentityHashMap<EngineSlot, Object> observed = new IdentityHashMap<>();

        for (final ConcurrentHashMap<Object, QuerySlot> table : tables) {
            if (table == null) {
                continue;
            }
            final ArrayList<QuerySlot> ordered = new ArrayList<>(table.values());
            ordered.sort(Comparator.comparingLong(slot -> slot.sequence));
            for (final QuerySlot slot : ordered) {
                final Object state = slot.state();
                observed.put(slot, state);
                if (state instanceof Memo || state instanceof Running) {
                    addNode(nodes, ids, slot, state);
                }
            }
        }

        for (int index = 0; index < nodes.size(); index++) {
            final Node source = nodes.get(index);
            if (!(source.slot() instanceof QuerySlot) || !(source.state() instanceof Memo memo)) {
                continue;
            }
            for (final EngineSlot dependency : memo.deps) {
                if (ids.containsKey(dependency)) {
                    continue;
                }
                final Object state;
                if (observed.containsKey(dependency)) {
                    state = observed.get(dependency);
                } else if (dependency instanceof QuerySlot querySlot) {
                    state = querySlot.state();
                    observed.put(dependency, state);
                } else {
                    state = ((InputSlot) dependency).state();
                    observed.put(dependency, state);
                }
                addNode(nodes, ids, dependency, state);
            }
        }

        out.append("digraph queries {\n");
        out.append("  label=\"revision ").append(Long.toString(revision)).append("\";\n");
        for (int index = 0; index < nodes.size(); index++) {
            out.append("  n").append(Integer.toString(index)).append(" [label=\"");
            appendEscaped(out, label(nodes.get(index)));
            out.append("\"];\n");
        }
        for (int sourceIndex = 0; sourceIndex < nodes.size(); sourceIndex++) {
            final Node source = nodes.get(sourceIndex);
            if (!(source.slot() instanceof QuerySlot) || !(source.state() instanceof Memo memo)) {
                continue;
            }
            for (final EngineSlot dependency : memo.deps) {
                out.append("  n").append(Integer.toString(sourceIndex)).append(" -> n")
                        .append(Integer.toString(Objects.requireNonNull(ids.get(dependency), "dependency id")))
                        .append(";\n");
            }
        }
        out.append("}\n");
    }

    /**
     * Appends one identity-addressed node and assigns its stable output id.
     *
     * @param nodes output-ordered nodes
     * @param ids assigned identity ids
     * @param slot the emitted slot
     * @param state the sampled state, possibly {@code null}
     */
    private static void addNode(@NotNull final ArrayList<Node> nodes,
                                @NotNull final IdentityHashMap<EngineSlot, Integer> ids,
                                @NotNull final EngineSlot slot, @Nullable final Object state) {
        ids.put(slot, nodes.size());
        nodes.add(new Node(slot, state));
    }

    /**
     * Builds one unescaped two-line node label.
     *
     * @param node the sampled node
     * @return the description and state details separated by one line feed
     */
    @NotNull
    private static String label(@NotNull final Node node) {
        if (node.slot() instanceof QuerySlot querySlot) {
            return queryDescription(querySlot) + '\n' + queryState(node.state());
        }
        final InputSlot inputSlot = (InputSlot) node.slot();
        final String description = inputSlot.input().name() + "(" + boundedKey(inputSlot.key) + ")";
        final InputInfo info = QueryRuntime.inputInfo(inputSlot, Objects.requireNonNull(node.state(), "input state"));
        return description + '\n' + inputState(info);
    }

    /**
     * Invokes a query description while containing ordinary user callback failures.
     *
     * @param slot the query slot to describe
     * @return the user description or a bounded name-only fallback
     */
    @NotNull
    @SuppressWarnings("unchecked") // A slot is constructed only with keys accepted by its definition table.
    private static String queryDescription(@NotNull final QuerySlot slot) {
        final QueryDef<Object, ?> query = (QueryDef<Object, ?>) slot.query();
        try {
            return query.describe(slot.key);
        } catch (final RuntimeException ignored) {
            return query.name() + "(?)";
        }
    }

    /**
     * Formats one query state sample.
     *
     * @param state the sampled memo, claim or {@code null}
     * @return the literal state details
     */
    @NotNull
    private static String queryState(@Nullable final Object state) {
        if (state instanceof Memo memo) {
            final String status = memo.evicted() ? "EVICTED" : "MEMO";
            return status + " changed=" + memo.changedAt
                    + " verified=" + memo.verifiedAt()
                    + " durability=" + durability(memo.durability)
                    + (memo.untracked ? " untracked" : "");
        }
        return state instanceof Running ? "RUNNING" : "EMPTY";
    }

    /**
     * Formats one input state sample without exposing the value.
     *
     * @param info literal sampled metadata
     * @return the status and permitted revision details
     * @throws IllegalStateException if the sampled state word is unknown
     */
    @NotNull
    private static String inputState(@NotNull final InputInfo info) {
        return switch (info.state()) {
            case "SET", "LOADED", "LOADED_ABSENT" -> info.state()
                    + " changed=" + info.changedAt()
                    + " durability=" + durability(info.durability());
            case "UNLOADED", "ABSENT" -> info.state() + " changed=" + info.changedAt();
            case "LOADING" -> "LOADING";
            default -> throw new IllegalStateException("unknown input state: " + info.state());
        };
    }

    /**
     * Resolves one validated durability ordinal to its stable enum name.
     *
     * @param ordinal the stored durability ordinal
     * @return {@code LOW}, {@code MEDIUM} or {@code HIGH}
     */
    @NotNull
    private static String durability(final int ordinal) {
        return Durability.values()[ordinal].name();
    }

    /**
     * Bounds an input key's text without splitting a surrogate pair.
     *
     * <p>A failing key string conversion renders as {@code ?}, keeping graph export available for diagnostics.
     *
     * @param key the structural input key
     * @return the complete or ellipsized key text, or {@code ?} when conversion fails
     */
    @NotNull
    private static String boundedKey(@NotNull final Object key) {
        final String text;
        try {
            text = String.valueOf(key);
        } catch (final RuntimeException ignored) {
            return "?";
        }
        if (text.length() <= MAX_KEY_LENGTH) {
            return text;
        }
        int end = MAX_KEY_LENGTH;
        if (Character.isHighSurrogate(text.charAt(end - 1)) && Character.isLowSurrogate(text.charAt(end))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Appends Graphviz quoted-string escapes with normalized line endings.
     *
     * @param out the destination
     * @param text the unescaped label
     * @throws IOException if {@code out} throws
     */
    private static void appendEscaped(@NotNull final Appendable out, @NotNull final String text) throws IOException {
        for (int index = 0; index < text.length(); index++) {
            final char current = text.charAt(index);
            if (current == '\\') {
                out.append("\\\\");
            } else if (current == '"') {
                out.append("\\\"");
            } else if (current == '\r') {
                if (index + 1 < text.length() && text.charAt(index + 1) == '\n') {
                    index++;
                }
                out.append("\\n");
            } else if (current == '\n') {
                out.append("\\n");
            } else if (current < 0x20 || current == 0x7f) {
                out.append('?');
            } else {
                out.append(current);
            }
        }
    }

    /**
     * Retains one slot and its single point-in-time state sample.
     *
     * @param slot the emitted query or input slot
     * @param state the sampled state, possibly {@code null} for an empty query slot
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Node(@NotNull EngineSlot slot, @Nullable Object state) {

        /**
         * Validates the non-null slot.
         *
         * @throws NullPointerException if {@code slot} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        private Node {
            Objects.requireNonNull(slot, "slot");
        }
    }
}

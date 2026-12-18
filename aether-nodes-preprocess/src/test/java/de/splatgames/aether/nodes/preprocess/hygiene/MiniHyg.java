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

package de.splatgames.aether.nodes.preprocess.hygiene;

import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.hygiene.Hygiene;
import de.splatgames.aether.nodes.source.hygiene.SyntaxContext;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Resolves a tiny block language directly over token locations and the core hygiene hook.
 *
 * <p>Items declared by {@code fn NAME ;} are global and order-independent. Locals declared by
 * {@code let NAME = ... ;} become visible after the semicolon through the enclosing block. Every other identifier is a
 * reference except the {@code fn}, {@code let}, and {@code int} keywords. The fixture deliberately has no dependency on
 * the analysis module.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniHyg {

    /**
     * Prevents construction of the fixture namespace.
     */
    private MiniHyg() {
    }

    /**
     * Resolves every reference to its declaration-name token index.
     *
     * @param tokens preprocessed tokens including EOF
     * @param table location-to-context table for the token lineage
     * @param hygiene namespace normalization hook, or {@link Hygiene#NONE}
     * @return sorted reference-index to declaration-index mappings, using {@code -1} for unresolved names
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static TreeMap<Integer, Integer> resolve(@NotNull final TokenInput tokens,
            @NotNull final HygieneTable table,
            @NotNull final Hygiene hygiene) {
        Objects.requireNonNull(tokens, "tokens");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(hygiene, "hygiene");
        final int count = tokens.size() - 1;
        final boolean[] declarations = new boolean[tokens.size()];
        final Map<Key, Integer> items = new HashMap<>();
        for (int index = 0; index + 1 < count; index++) {
            if (tokens.textEquals(index, "fn") && isIdentifier(tokens, index + 1)) {
                final int declaration = index + 1;
                declarations[declaration] = true;
                items.put(key(tokens, table, hygiene, declaration, Namespace.ITEM), declaration);
            } else if (tokens.textEquals(index, "let") && isIdentifier(tokens, index + 1)) {
                declarations[index + 1] = true;
            }
        }

        final ArrayList<Map<Key, Integer>> scopes = new ArrayList<>();
        scopes.add(new HashMap<>());
        final TreeMap<Integer, Integer> result = new TreeMap<>();
        int pendingLocal = -1;
        for (int index = 0; index < count; index++) {
            final String spelling = tokens.text(index);
            if (spelling.equals("{")) {
                scopes.add(new HashMap<>());
            } else if (spelling.equals("}")) {
                if (scopes.size() > 1) {
                    scopes.removeLast();
                }
            } else if (spelling.equals("let") && index + 1 < count && declarations[index + 1]) {
                pendingLocal = index + 1;
            } else if (spelling.equals(";") && pendingLocal >= 0) {
                scopes.getLast().put(key(tokens, table, hygiene, pendingLocal, Namespace.LOCAL), pendingLocal);
                pendingLocal = -1;
            } else if (isIdentifier(tokens, index)
                    && !declarations[index]
                    && !isKeyword(spelling)) {
                final Key localKey = key(tokens, table, hygiene, index, Namespace.LOCAL);
                int declaration = -1;
                for (int scope = scopes.size() - 1; scope >= 0 && declaration < 0; scope--) {
                    declaration = scopes.get(scope).getOrDefault(localKey, -1);
                }
                if (declaration < 0) {
                    declaration = items.getOrDefault(
                            key(tokens, table, hygiene, index, Namespace.ITEM),
                            -1);
                }
                result.put(index, declaration);
            }
        }
        return result;
    }

    /**
     * Builds one namespace-specific lookup key.
     *
     * @param tokens token input
     * @param table location-to-context table
     * @param hygiene normalization hook
     * @param index name token index
     * @param namespace lookup namespace
     * @return the spelling and normalized binding context
     */
    @NotNull
    private static Key key(@NotNull final TokenInput tokens,
            @NotNull final HygieneTable table,
            @NotNull final Hygiene hygiene,
            final int index,
            @NotNull final Namespace namespace) {
        final int context = table.contextOf(tokens, index);
        final int binding = hygiene == Hygiene.NONE
                ? SyntaxContext.ROOT
                : hygiene.normalize(context, namespace);
        return new Key(tokens.text(index), binding);
    }

    /**
     * Reports whether a token has the fixture's identifier kind.
     *
     * @param tokens token input
     * @param index token index
     * @return whether the token spelling starts as an identifier
     */
    private static boolean isIdentifier(@NotNull final TokenInput tokens, final int index) {
        final String spelling = tokens.text(index);
        if (spelling.isEmpty()) {
            return false;
        }
        final char first = spelling.charAt(0);
        return first == '_' || Character.isLetter(first);
    }

    /**
     * Reports whether a spelling is reserved by the fixture grammar.
     *
     * @param spelling token spelling
     * @return whether the spelling is {@code fn}, {@code let}, or {@code int}
     */
    private static boolean isKeyword(@NotNull final String spelling) {
        return spelling.equals("fn") || spelling.equals("let") || spelling.equals("int");
    }

    /**
     * Combines the exact spelling with a namespace-normalized context.
     *
     * @param spelling identifier spelling
     * @param context normalized binding context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Key(@NotNull String spelling, int context) {
    }

    /**
     * Defines local and global-item lookup namespaces.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Namespace {
        /**
         * Block-local variables and labels.
         */
        LOCAL,
        /**
         * Global order-independent items.
         */
        ITEM
    }
}

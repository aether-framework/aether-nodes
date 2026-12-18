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

package de.splatgames.aether.nodes.preprocess.token;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Supplies a deliberately small independent token-macro oracle for differential tests.
 *
 * <p>The implementation uses mutable-list replacement rather than the production frame/task engine. It supports
 * object-like, fixed-arity, and variadic function-like definitions, parameter pre-expansion, stringization, identifier
 * pasting, placemarkers, optional variadic groups, balanced configured parentheses, and a value hide set on every
 * token. Invalid arity, unterminated calls, invalid operator placement, or a finite step/depth limit produce an error
 * result that differential tests skip.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Reference {

    /**
     * Finite independent expansion-step bound.
     */
    private static final int MAX_STEPS = 10_000;
    /**
     * Finite independent recursive pre-expansion bound.
     */
    private static final int MAX_DEPTH = 64;
    /**
     * Internal placemarker spelling.
     */
    @NotNull private static final String PLACEMARKER = "\u0000";

    /**
     * Prevents construction of the oracle holder.
     */
    private Reference() {
    }

    /**
     * Expands one token list under an immutable definition list.
     *
     * @param definitions definitions in lookup order
     * @param input input token spellings
     * @return expanded spellings or an error marker
     */
    @NotNull
    static Result expand(@NotNull final List<Macro> definitions, @NotNull final List<String> input) {
        Objects.requireNonNull(definitions, "definitions");
        Objects.requireNonNull(input, "input");
        final Map<String, Macro> macros = new HashMap<>();
        for (final Macro macro : definitions) {
            macros.put(macro.name(), macro);
        }
        final ArrayList<Row> rows = new ArrayList<>(input.size());
        for (final String token : input) {
            rows.add(new Row(Objects.requireNonNull(token, "token"), Set.of()));
        }
        final Counter counter = new Counter();
        if (!expandRows(rows, macros, counter, 0)) {
            return Result.failure();
        }
        return Result.success(rows.stream().map(Row::text).toList());
    }

    /**
     * Iteratively replaces invocations in one mutable logical stream.
     *
     * @param rows mutable stream
     * @param macros definitions by name
     * @param counter shared finite step counter
     * @param depth recursive pre-expansion depth
     * @return whether expansion completed without an oracle error
     */
    private static boolean expandRows(@NotNull final ArrayList<Row> rows,
            @NotNull final Map<String, Macro> macros,
            @NotNull final Counter counter,
            final int depth) {
        if (depth > MAX_DEPTH) {
            return false;
        }
        int index = 0;
        while (index < rows.size()) {
            final Row nameRow = rows.get(index);
            final Macro macro = macros.get(nameRow.text());
            if (macro == null || nameRow.hidden().contains(macro.name())) {
                index++;
                continue;
            }
            final Invocation invocation;
            final List<List<Row>> arguments;
            if (macro.parameters() == null) {
                invocation = new Invocation(index + 1, List.of());
                arguments = List.of();
            } else {
                invocation = collect(rows, index + 1);
                if (invocation == null) {
                    index++;
                    continue;
                }
                if (invocation.end() < 0) {
                    return false;
                }
                arguments = normalizeArguments(macro, invocation.arguments());
                if (arguments == null) {
                    return false;
                }
            }
            if (++counter.steps > MAX_STEPS) {
                return false;
            }
            final List<Row> replacement = substitute(macro, arguments, macros, counter, depth);
            if (replacement == null) {
                return false;
            }
            final Set<String> invocationHide = union(nameRow.hidden(), macro.name());
            final ArrayList<Row> painted = new ArrayList<>(replacement.size());
            for (final Row row : replacement) {
                painted.add(new Row(row.text(), union(row.hidden(), invocationHide)));
            }
            rows.subList(index, invocation.end()).clear();
            rows.addAll(index, painted);
        }
        return true;
    }

    /**
     * Collects one balanced parenthesized invocation.
     *
     * @param rows logical stream
     * @param open expected opener index
     * @return invocation arguments and exclusive end, or {@code null} when no complete call follows
     */
    @Nullable
    private static Invocation collect(@NotNull final List<Row> rows, final int open) {
        if (open >= rows.size() || !rows.get(open).text().equals("(")) {
            return null;
        }
        final ArrayList<List<Row>> arguments = new ArrayList<>();
        ArrayList<Row> current = new ArrayList<>();
        int depth = 1;
        boolean saw = false;
        for (int index = open + 1; index < rows.size(); index++) {
            final Row row = rows.get(index);
            if (row.text().equals("(")) {
                depth++;
                current.add(row);
                saw = true;
            } else if (row.text().equals(")")) {
                depth--;
                if (depth == 0) {
                    if (saw) {
                        arguments.add(List.copyOf(current));
                    }
                    return new Invocation(index + 1, List.copyOf(arguments));
                }
                current.add(row);
                saw = true;
            } else if (depth == 1 && row.text().equals(",")) {
                arguments.add(List.copyOf(current));
                current = new ArrayList<>();
                saw = true;
            } else {
                current.add(row);
                saw = true;
            }
        }
        return new Invocation(-1, List.of());
    }

    /**
     * Normalizes syntactic arguments into fixed slots plus one combined variadic slot.
     *
     * @param macro invoked function-like macro
     * @param syntactic syntactically separated arguments
     * @return normalized raw arguments, or {@code null} for an arity mismatch
     */
    @Nullable
    private static List<List<Row>> normalizeArguments(@NotNull final Macro macro,
            @NotNull final List<List<Row>> syntactic) {
        final List<String> parameters = Objects.requireNonNull(macro.parameters(), "parameters");
        List<List<Row>> found = syntactic;
        if (found.isEmpty() && !parameters.isEmpty()) {
            found = List.of(List.of());
        }
        if (!macro.variadic()) {
            return found.size() == parameters.size() ? found : null;
        }
        if (found.size() < parameters.size()) {
            return null;
        }
        final ArrayList<List<Row>> normalized = new ArrayList<>(parameters.size() + 1);
        for (int index = 0; index < parameters.size(); index++) {
            normalized.add(found.get(index));
        }
        final ArrayList<Row> variadic = new ArrayList<>();
        for (int index = parameters.size(); index < found.size(); index++) {
            if (!variadic.isEmpty()) {
                variadic.add(new Row(",", Set.of()));
            }
            variadic.addAll(found.get(index));
        }
        normalized.add(List.copyOf(variadic));
        return List.copyOf(normalized);
    }

    /**
     * Substitutes one replacement list, including pre-expansion and operators.
     *
     * @param macro invoked macro
     * @param arguments raw arguments
     * @param macros definitions by name
     * @param counter shared finite step counter
     * @param depth current recursive depth
     * @return substituted rows, or {@code null} after an oracle error
     */
    @Nullable
    private static List<Row> substitute(@NotNull final Macro macro,
            @NotNull final List<List<Row>> arguments,
            @NotNull final Map<String, Macro> macros,
            @NotNull final Counter counter,
            final int depth) {
        final List<String> parameters = macro.parameters();
        if (parameters == null) {
            return literalRows(macro.body());
        }
        final Map<String, Integer> parameterIndices = new HashMap<>();
        for (int index = 0; index < parameters.size(); index++) {
            parameterIndices.put(parameters.get(index), index);
        }
        if (macro.variadic()) {
            parameterIndices.put("__VA_ARGS__", parameters.size());
        }
        final List<List<Row>> expanded = new ArrayList<>(arguments.size());
        for (final List<Row> argument : arguments) {
            final ArrayList<Row> copy = copyRows(argument);
            if (!expandRows(copy, macros, counter, depth + 1)) {
                return null;
            }
            expanded.add(List.copyOf(copy));
        }
        return substituteBody(
                macro.body(), macro.variadic(), parameterIndices, arguments, expanded);
    }

    /**
     * Substitutes one body or optional-group item list and applies its internal paste operators.
     *
     * @param body replacement token spellings
     * @param variadic whether optional groups and the variadic parameter are enabled
     * @param parameterIndices parameter-name lookup
     * @param arguments normalized raw arguments
     * @param expanded independently pre-expanded arguments
     * @return substituted rows, or {@code null} for malformed operator syntax
     */
    @Nullable
    private static List<Row> substituteBody(@NotNull final List<String> body,
            final boolean variadic,
            @NotNull final Map<String, Integer> parameterIndices,
            @NotNull final List<List<Row>> arguments,
            @NotNull final List<List<Row>> expanded) {
        final ArrayList<Row> substituted = new ArrayList<>();
        for (int index = 0; index < body.size(); index++) {
            final String token = body.get(index);
            if (token.equals("#")) {
                if (index + 1 >= body.size()) {
                    return null;
                }
                final String operand = body.get(++index);
                final Integer parameter = parameterIndices.get(operand);
                if (parameter != null) {
                    substituted.add(new Row(stringize(arguments.get(parameter)), Set.of()));
                    continue;
                }
                if (!operand.equals("__VA_OPT__") || !variadic
                        || index + 1 >= body.size() || !body.get(index + 1).equals("(")) {
                    return null;
                }
                final int close = groupEnd(body, index + 1);
                if (close < 0) {
                    return null;
                }
                final List<Row> group = optionalRows(
                        body.subList(index + 2, close), parameterIndices, arguments, expanded);
                if (group == null) {
                    return null;
                }
                substituted.add(new Row(stringize(group), Set.of()));
                index = close;
                continue;
            }
            if (token.equals("__VA_OPT__")) {
                if (!variadic || index + 1 >= body.size() || !body.get(index + 1).equals("(")) {
                    return null;
                }
                final int close = groupEnd(body, index + 1);
                if (close < 0) {
                    return null;
                }
                final boolean adjacent = index > 0 && body.get(index - 1).equals("##")
                        || close + 1 < body.size() && body.get(close + 1).equals("##");
                final List<Row> group = optionalRows(
                        body.subList(index + 2, close), parameterIndices, arguments, expanded);
                if (group == null) {
                    return null;
                }
                if (group.isEmpty() && adjacent) {
                    substituted.add(new Row(PLACEMARKER, Set.of()));
                } else {
                    substituted.addAll(group);
                }
                index = close;
                continue;
            }
            if (token.equals("##")) {
                substituted.add(new Row(token, Set.of()));
                continue;
            }
            final Integer parameter = parameterIndices.get(token);
            if (parameter == null) {
                substituted.add(new Row(token, Set.of()));
                continue;
            }
            final boolean pasteAdjacent = index > 0 && body.get(index - 1).equals("##")
                    || index + 1 < body.size() && body.get(index + 1).equals("##");
            final List<Row> selected = pasteAdjacent ? arguments.get(parameter) : expanded.get(parameter);
            if (selected.isEmpty() && pasteAdjacent) {
                substituted.add(new Row(PLACEMARKER, Set.of()));
            } else {
                substituted.addAll(copyRows(selected));
            }
        }
        return paste(substituted);
    }

    /**
     * Expands one optional group when its pre-expanded variadic argument is non-empty.
     *
     * @param body optional-group body
     * @param parameterIndices parameter-name lookup
     * @param arguments normalized raw arguments
     * @param expanded independently pre-expanded arguments
     * @return substituted group rows, or {@code null} for malformed nested syntax
     */
    @Nullable
    private static List<Row> optionalRows(@NotNull final List<String> body,
            @NotNull final Map<String, Integer> parameterIndices,
            @NotNull final List<List<Row>> arguments,
            @NotNull final List<List<Row>> expanded) {
        final List<Row> variadic = expanded.get(expanded.size() - 1);
        if (variadic.isEmpty()) {
            return List.of();
        }
        return substituteBody(body, true, parameterIndices, arguments, expanded);
    }

    /**
     * Finds the closing delimiter of one balanced replacement-list group.
     *
     * @param body complete replacement token list
     * @param open opening-parenthesis index
     * @return matching closing index, or {@code -1}
     */
    private static int groupEnd(@NotNull final List<String> body, final int open) {
        int depth = 1;
        for (int index = open + 1; index < body.size(); index++) {
            if (body.get(index).equals("(")) {
                depth++;
            } else if (body.get(index).equals(")") && --depth == 0) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Applies left-to-right paste operators and removes remaining placemarkers.
     *
     * @param input substituted rows containing operators
     * @return pasted rows, or {@code null} for malformed placement
     */
    @Nullable
    private static List<Row> paste(@NotNull final List<Row> input) {
        final ArrayList<Row> result = new ArrayList<>();
        int index = 0;
        while (index < input.size()) {
            final Row current = input.get(index);
            if (current.text().equals("##")) {
                return null;
            }
            result.add(current);
            index++;
            while (index < input.size() && input.get(index).text().equals("##")) {
                if (index + 1 >= input.size() || result.isEmpty()) {
                    return null;
                }
                final Row left = result.removeLast();
                final Row right = input.get(index + 1);
                final String combined;
                if (left.text().equals(PLACEMARKER)) {
                    combined = right.text();
                } else if (right.text().equals(PLACEMARKER)) {
                    combined = left.text();
                } else {
                    combined = left.text() + right.text();
                }
                result.add(new Row(combined, intersect(left.hidden(), right.hidden())));
                index += 2;
            }
        }
        result.removeIf(row -> row.text().equals(PLACEMARKER));
        return List.copyOf(result);
    }

    /**
     * Produces a C-style stringized spelling for a raw argument.
     *
     * @param argument raw argument rows
     * @return quoted escaped spelling
     */
    @NotNull
    private static String stringize(@NotNull final List<Row> argument) {
        final String joined = String.join(" ", argument.stream().map(Row::text).toList());
        return '"' + joined.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /**
     * Creates literal rows with empty hide sets.
     *
     * @param tokens literal spellings
     * @return copied rows
     */
    @NotNull
    private static List<Row> literalRows(@NotNull final List<String> tokens) {
        final ArrayList<Row> rows = new ArrayList<>(tokens.size());
        for (final String token : tokens) {
            rows.add(new Row(token, Set.of()));
        }
        return List.copyOf(rows);
    }

    /**
     * Copies rows and their immutable hide sets.
     *
     * @param rows source rows
     * @return mutable row copy
     */
    @NotNull
    private static ArrayList<Row> copyRows(@NotNull final List<Row> rows) {
        return new ArrayList<>(rows);
    }

    /**
     * Adds one name to an immutable hide set.
     *
     * @param source source hide set
     * @param name name to add
     * @return immutable union
     */
    @NotNull
    private static Set<String> union(@NotNull final Set<String> source, @NotNull final String name) {
        final HashSet<String> result = new HashSet<>(source);
        result.add(name);
        return Set.copyOf(result);
    }

    /**
     * Unions two immutable hide sets.
     *
     * @param first first hide set
     * @param second second hide set
     * @return immutable union
     */
    @NotNull
    private static Set<String> union(@NotNull final Set<String> first, @NotNull final Set<String> second) {
        final HashSet<String> result = new HashSet<>(first);
        result.addAll(second);
        return Set.copyOf(result);
    }

    /**
     * Intersects two immutable hide sets.
     *
     * @param first first hide set
     * @param second second hide set
     * @return immutable intersection
     */
    @NotNull
    private static Set<String> intersect(@NotNull final Set<String> first, @NotNull final Set<String> second) {
        final HashSet<String> result = new HashSet<>(first);
        result.retainAll(second);
        return Set.copyOf(result);
    }

    /**
     * One immutable oracle macro.
     *
     * @param name exact macro name
     * @param parameters fixed parameters, or {@code null} for object-like
     * @param variadic whether a function-like definition has a trailing variadic parameter
     * @param body replacement token spellings
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Macro(@NotNull String name,
            @Nullable List<String> parameters,
            boolean variadic,
            @NotNull List<String> body) {

        /**
         * Validates and snapshots one macro.
         */
        Macro {
            Objects.requireNonNull(name, "name");
            parameters = parameters == null ? null : List.copyOf(parameters);
            if (parameters == null && variadic) {
                throw new IllegalArgumentException("an object-like oracle macro cannot be variadic");
            }
            body = List.copyOf(Objects.requireNonNull(body, "body"));
        }
    }

    /**
     * One bounded oracle result.
     *
     * @param tokens expanded spellings, empty on error
     * @param error whether the oracle rejected or exhausted the case
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull List<String> tokens, boolean error) {

        /**
         * Validates and snapshots one result.
         */
        Result {
            tokens = List.copyOf(Objects.requireNonNull(tokens, "tokens"));
        }

        /**
         * Creates one successful result.
         *
         * @param tokens expanded token spellings
         * @return successful result
         */
        @NotNull
        private static Result success(@NotNull final List<String> tokens) {
            return new Result(tokens, false);
        }

        /**
         * Creates one failed result.
         *
         * @return failed result
         */
        @NotNull
        private static Result failure() {
            return new Result(List.of(), true);
        }
    }

    /**
     * One internal token value.
     *
     * @param text token spelling
     * @param hidden immutable hide set
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull String text, @NotNull Set<String> hidden) {

        /**
         * Validates one row.
         */
        private Row {
            Objects.requireNonNull(text, "text");
            hidden = Set.copyOf(Objects.requireNonNull(hidden, "hidden"));
        }
    }

    /**
     * One collected function invocation.
     *
     * @param end exclusive invocation end
     * @param arguments raw arguments
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Invocation(int end, @NotNull List<List<Row>> arguments) {

        /**
         * Validates one invocation.
         */
        private Invocation {
            arguments = List.copyOf(Objects.requireNonNull(arguments, "arguments"));
        }
    }

    /**
     * Mutable shared oracle step counter.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {
        /**
         * Charged expansion steps.
         */
        private int steps;
    }
}

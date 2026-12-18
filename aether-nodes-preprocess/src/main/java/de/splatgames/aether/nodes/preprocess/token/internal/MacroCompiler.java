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

package de.splatgames.aether.nodes.preprocess.token.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticBuilder;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.lex.TokenBuffer;
import de.splatgames.aether.nodes.lex.TokenFlags;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.token.FunctionMacro;
import de.splatgames.aether.nodes.preprocess.token.MacroDefinition;
import de.splatgames.aether.nodes.preprocess.token.ObjectMacro;
import de.splatgames.aether.nodes.preprocess.token.TokenSlice;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.IntSupplier;

/**
 * Compiles declarative macro bodies into session-local replacement-list programs.
 *
 * <p>Compilation is linear and iterative. Foreign token inputs are copied into a synthetic definition unit so shared
 * macro tables never lend source identities from another lineage to the active source map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MacroCompiler {

    /**
     * Flags retained from replacement-list tokens.
     */
    private static final int RETAINED_FLAGS = TokenFlags.LEXER_SETTABLE
            | TokenFlags.PRECEDED_BY_NEWLINE | TokenFlags.AT_LINE_START;

    /**
     * Prevents construction of the stateless compiler.
     */
    private MacroCompiler() {
        throw new AssertionError("no instances");
    }

    /**
     * Compiles one declarative definition without an external cancellation source.
     *
     * @param definition object-like or function-like definition
     * @param config immutable token-engine configuration
     * @param sources active source-map lineage
     * @param diagnostics diagnostic collector
     * @param fallback live fallback anchor
     * @param sequenceIds fresh source-sequence allocator
     * @return compiled definition, or {@code null} after reporting the first definition error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code definition} is procedural
     */
    @Nullable
    public static CompiledMacro compile(@NotNull final MacroDefinition definition,
            @NotNull final TokenEngineConfig config,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Span fallback,
            @NotNull final IntSupplier sequenceIds) {
        return compile(definition, config, sources, diagnostics, fallback, sequenceIds, Cancellation.none());
    }

    /**
     * Compiles one declarative definition with bounded-latency cancellation checks.
     *
     * @param definition object-like or function-like definition
     * @param config immutable token-engine configuration
     * @param sources active source-map lineage
     * @param diagnostics diagnostic collector
     * @param fallback live fallback anchor
     * @param sequenceIds fresh source-sequence allocator
     * @param cancellation cancellation source polled during proportional loops
     * @return compiled definition, or {@code null} after reporting the first definition error
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code definition} is procedural
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @Nullable
    public static CompiledMacro compile(@NotNull final MacroDefinition definition,
            @NotNull final TokenEngineConfig config,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Span fallback,
            @NotNull final IntSupplier sequenceIds,
            @NotNull final Cancellation cancellation) {
        return compile(definition, config, sources, diagnostics, fallback, sequenceIds, cancellation, false);
    }

    /**
     * Compiles a lazily used shared definition and reports a rejection at its invoking name.
     *
     * @param definition object-like or function-like definition
     * @param config immutable token-engine configuration
     * @param sources active source-map lineage
     * @param diagnostics diagnostic collector
     * @param fallback public invoking-name location
     * @param sequenceIds fresh source-sequence allocator
     * @param cancellation cancellation source polled during proportional loops
     * @return compiled definition, or {@code null} after reporting the first definition error
     */
    @Nullable
    static CompiledMacro compileAtInvocation(@NotNull final MacroDefinition definition,
            @NotNull final TokenEngineConfig config,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Span fallback,
            @NotNull final IntSupplier sequenceIds,
            @NotNull final Cancellation cancellation) {
        return compile(definition, config, sources, diagnostics, fallback, sequenceIds, cancellation, true);
    }

    /**
     * Compiles one definition with either direct-definition or lazy-invocation diagnostic anchoring.
     *
     * @param definition object-like or function-like definition
     * @param config immutable token-engine configuration
     * @param sources active source-map lineage
     * @param diagnostics diagnostic collector
     * @param fallback public invoking-name location
     * @param sequenceIds fresh source-sequence allocator
     * @param cancellation cancellation source polled during proportional loops
     * @param invocationAnchored whether a rejected definition reports at {@code fallback}
     * @return compiled definition, or {@code null} after reporting the first definition error
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if {@code definition} is procedural
     */
    @Nullable
    private static CompiledMacro compile(@NotNull final MacroDefinition definition,
            @NotNull final TokenEngineConfig config,
            @NotNull final SourceMap sources,
            @NotNull final Diagnostics diagnostics,
            @NotNull final Span fallback,
            @NotNull final IntSupplier sequenceIds,
            @NotNull final Cancellation cancellation,
            final boolean invocationAnchored) {
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(sources, "sources");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(fallback, "fallback");
        Objects.requireNonNull(sequenceIds, "sequenceIds");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final Poller poller = new Poller(cancellation);

        final FunctionMacro function;
        final TokenSlice body;
        final CompiledMacro.Kind macroKind;
        if (definition instanceof final FunctionMacro candidate) {
            function = candidate;
            body = candidate.body();
            macroKind = CompiledMacro.Kind.FUNCTION_MACRO;
        } else if (definition instanceof final ObjectMacro object) {
            function = null;
            body = object.body();
            macroKind = CompiledMacro.Kind.OBJECT_MACRO;
        } else {
            throw new IllegalArgumentException("procedural macros do not have declarative bodies");
        }

        final Span definitionSpan = usableSpan(definition.definition(), sources);
        final Map<String, Integer> parameters = new HashMap<>();
        final int namedParameters;
        final boolean variadic;
        if (function == null) {
            namedParameters = 0;
            variadic = false;
        } else {
            namedParameters = function.parameters().size();
            variadic = function.variadic();
            for (int index = 0; index < namedParameters; index++) {
                poller.operation();
                final String parameter = function.parameters().get(index);
                if (parameter.equals(config.variadicName())
                        || parameter.equals(config.optionalName())) {
                    reportDefinitionError(
                            diagnostics, PreprocessCodes.VARIADIC_NAME_MISUSE, fallback, definitionSpan, null,
                            definition.name(), invocationAnchored, Arg.code("name", parameter));
                    return null;
                }
                parameters.put(parameter, index);
            }
        }

        final List<CompiledMacro.BodyToken> bodyTokens = materialize(
                definition.name(), body, sources, poller);
        final Span errorDefinition = definitionSpan == null && !bodyTokens.isEmpty()
                ? bodyTokens.getFirst().spellingSpan() : definitionSpan;
        final int count = bodyTokens.size();
        final Preliminary[] preliminary = new Preliminary[count];
        final int[] parameterIndices = new int[count];
        Arrays.fill(parameterIndices, -1);

        for (int index = 0; index < count; index++) {
            poller.operation();
            final CompiledMacro.BodyToken token = bodyTokens.get(index);
            final String text = token.text();
            final boolean identifier = config.identifiers().contains(token.kind());
            final Integer parameter = identifier ? parameters.get(text) : null;
            if (parameter != null) {
                preliminary[index] = Preliminary.PARAMETER;
                parameterIndices[index] = parameter;
            } else if (identifier && variadic && text.equals(config.variadicName())) {
                preliminary[index] = Preliminary.PARAMETER;
                parameterIndices[index] = namedParameters;
            } else if (identifier && config.optionalName() != null && text.equals(config.optionalName())) {
                preliminary[index] = Preliminary.OPTIONAL_NAME;
            } else if (config.pasteKind() != null && token.kind() == config.pasteKind()) {
                preliminary[index] = Preliminary.PASTE;
            } else {
                preliminary[index] = Preliminary.TOKEN;
            }
        }

        for (int index = 0; index < count; index++) {
            poller.operation();
            final CompiledMacro.BodyToken token = bodyTokens.get(index);
            if (config.identifiers().contains(token.kind())
                    && (!variadic && token.text().equals(config.variadicName())
                    || !variadic && config.optionalName() != null && token.text().equals(config.optionalName()))) {
                reportDefinitionError(
                        diagnostics, PreprocessCodes.VARIADIC_NAME_MISUSE, fallback, errorDefinition,
                        token.spellingSpan(), definition.name(), invocationAnchored,
                        Arg.code("name", token.text()));
                return null;
            }
        }

        final boolean[] stringize = new boolean[count];
        if (function != null && config.stringizeKind() != null) {
            for (int index = 0; index < count; index++) {
                poller.operation();
                if (bodyTokens.get(index).kind() == config.stringizeKind()) {
                    if (index + 1 >= count
                            || preliminary[index + 1] != Preliminary.PARAMETER
                            && preliminary[index + 1] != Preliminary.OPTIONAL_NAME) {
                        reportDefinitionError(
                                diagnostics, PreprocessCodes.STRINGIZE_WITHOUT_PARAMETER, fallback,
                                errorDefinition, bodyTokens.get(index).spellingSpan(), definition.name(),
                                invocationAnchored, Arg.code("operator", bodyTokens.get(index).text()));
                        return null;
                    }
                    stringize[index] = true;
                }
            }
        }

        if (count > 0 && config.pasteKind() != null) {
            if (preliminary[0] == Preliminary.PASTE) {
                reportPasteAtEdge(
                        diagnostics, fallback, errorDefinition, definition.name(), invocationAnchored,
                        bodyTokens.getFirst());
                return null;
            }
            if (preliminary[count - 1] == Preliminary.PASTE) {
                reportPasteAtEdge(
                        diagnostics, fallback, errorDefinition, definition.name(), invocationAnchored,
                        bodyTokens.getLast());
                return null;
            }
        }

        final Group[] groups = new Group[count];
        if (variadic && config.optionalName() != null) {
            int index = 0;
            while (index < count) {
                poller.operation();
                if (preliminary[index] != Preliminary.OPTIONAL_NAME) {
                    index++;
                    continue;
                }
                final int open = index + 1;
                if (open >= count || bodyTokens.get(open).kind() != config.parentheses().open()) {
                    reportMalformedGroup(
                            diagnostics, fallback, errorDefinition, definition.name(), invocationAnchored,
                            bodyTokens.get(index), config.optionalName());
                    return null;
                }
                int depth = 1;
                int cursor = open + 1;
                while (cursor < count && depth > 0) {
                    poller.operation();
                    if (preliminary[cursor] == Preliminary.OPTIONAL_NAME) {
                        reportDefinitionError(
                                diagnostics, PreprocessCodes.NESTED_OPTIONAL_GROUP, fallback,
                                errorDefinition, bodyTokens.get(cursor).spellingSpan(), definition.name(),
                                invocationAnchored, Arg.code("name", config.optionalName()));
                        return null;
                    }
                    final SyntaxKind kind = bodyTokens.get(cursor).kind();
                    if (kind == config.parentheses().open()) {
                        depth++;
                    } else if (kind == config.parentheses().close()) {
                        depth--;
                    }
                    cursor++;
                }
                if (depth != 0) {
                    reportMalformedGroup(
                            diagnostics, fallback, errorDefinition, definition.name(), invocationAnchored,
                            bodyTokens.get(index), config.optionalName());
                    return null;
                }
                final int close = cursor - 1;
                if (open + 1 < close && preliminary[open + 1] == Preliminary.PASTE) {
                    reportPasteAtEdge(
                            diagnostics, fallback, errorDefinition, definition.name(), invocationAnchored,
                            bodyTokens.get(open + 1));
                    return null;
                }
                if (open + 1 < close && preliminary[close - 1] == Preliminary.PASTE) {
                    reportPasteAtEdge(
                            diagnostics, fallback, errorDefinition, definition.name(), invocationAnchored,
                            bodyTokens.get(close - 1));
                    return null;
                }
                groups[index] = new Group(open, close);
                index = close + 1;
            }
        }

        final List<CompiledMacro.Item> items = compileRange(
                0, count, preliminary, parameterIndices, stringize, groups, bodyTokens, poller);
        final int parameterCount = namedParameters + (variadic ? 1 : 0);
        final ExpansionNeeds needs = expansionNeeds(items, parameterCount, variadic ? namedParameters : -1,
                poller);
        return new CompiledMacro(
                definition, macroKind, sequenceIds.getAsInt(), definitionSpan, bodyTokens, items,
                namedParameters, variadic, needs.required(), needs.order());
    }

    /**
     * Materializes authoritative body spellings in the active source-map lineage.
     *
     * @param name macro name
     * @param body replacement-list slice
     * @param sources active source map
     * @param poller cumulative cancellation poller
     * @return significant body-token metadata
     */
    @NotNull
    private static List<CompiledMacro.BodyToken> materialize(@NotNull final String name,
            @NotNull final TokenSlice body,
            @NotNull final SourceMap sources,
            @NotNull final Poller poller) {
        return materializeTokens(
                name,
                body.tokens(),
                body.from(),
                body.to(),
                sources,
                poller::operation,
                poller::operation).bodyTokens();
    }

    /**
     * Materializes a token-input range with the same live-buffer and synthetic-text rules used by declarative bodies.
     *
     * <p>The scan callback preserves compiler polling across range and trivia walks. The token callback runs exactly
     * once for each significant materialized token, allowing procedural definition import to account one row per token.
     *
     * @param name macro name used in synthetic source metadata
     * @param input token input to materialize
     * @param from inclusive raw token index
     * @param to exclusive raw token index
     * @param sources active source map
     * @param scanOperation callback for proportional scan work
     * @param tokenOperation callback run once per significant result token
     * @return immutable materialized significant-token metadata
     */
    @NotNull
    static MaterializedTokens materializeTokens(@NotNull final String name,
            @NotNull final TokenInput input,
            final int from,
            final int to,
            @NotNull final SourceMap sources,
            @NotNull final Runnable scanOperation,
            @NotNull final Runnable tokenOperation) {
        int significantCount = 0;
        for (int index = from; index < to; index++) {
            scanOperation.run();
            if (!input.kind(index).isTrivia()) {
                significantCount++;
            }
        }
        final int[] significant = new int[significantCount];
        final int[] ordinalByRaw = new int[to - from];
        int significantIndex = 0;
        for (int index = from; index < to; index++) {
            scanOperation.run();
            if (!input.kind(index).isTrivia()) {
                significant[significantIndex] = index;
                ordinalByRaw[index - from] = significantIndex + 1;
                significantIndex++;
            }
        }
        final TokenBuffer buffer = input instanceof final TokenBuffer candidate ? candidate : null;
        final boolean live = buffer != null && sources.findUnit(buffer.unit().id()) == buffer.unit();
        final SourceUnit spellingUnit;
        final int[] starts = new int[significant.length];
        final int[] ends = new int[significant.length];
        if (live) {
            spellingUnit = Objects.requireNonNull(buffer, "buffer").unit();
            for (int ordinal = 0; ordinal < significant.length; ordinal++) {
                scanOperation.run();
                starts[ordinal] = input.start(significant[ordinal]);
                ends[ordinal] = input.end(significant[ordinal]);
            }
        } else {
            final StringBuilder text = new StringBuilder();
            int ordinal = 0;
            for (int index = from; index < to; index++) {
                scanOperation.run();
                if (index > from
                        && !input.kind(index - 1).isTrivia()
                        && !input.kind(index).isTrivia()
                        && (input.flags(index - 1) & TokenFlags.JOINT_WITH_NEXT) == 0) {
                    text.append(' ');
                }
                final boolean isSignificant = !input.kind(index).isTrivia();
                if (isSignificant) {
                    starts[ordinal] = text.length();
                }
                text.append(input.text(index));
                if (isSignificant) {
                    ends[ordinal++] = text.length();
                }
            }
            spellingUnit = sources.addSynthetic(
                    SourceText.of("<definition of " + name + '>', text.toString()),
                    "definition of macro " + name, null);
        }

        final List<CompiledMacro.BodyToken> bodyTokens = new ArrayList<>(significant.length);
        int previous = -1;
        for (int ordinal = 0; ordinal < significant.length; ordinal++) {
            tokenOperation.run();
            final int index = significant[ordinal];
            boolean spaceBefore = false;
            if (previous >= 0) {
                spaceBefore = (input.flags(previous) & TokenFlags.JOINT_WITH_NEXT) == 0;
                for (int gap = previous + 1; gap < index && !spaceBefore; gap++) {
                    scanOperation.run();
                    if (input.kind(gap).isTrivia()) {
                        spaceBefore = true;
                    }
                }
            }
            bodyTokens.add(new CompiledMacro.BodyToken(
                    input.kind(index), input.text(index), input.flags(index) & RETAINED_FLAGS, spaceBefore,
                    spellingUnit, starts[ordinal], ends[ordinal]));
            previous = index;
        }
        return new MaterializedTokens(from, ordinalByRaw, List.copyOf(bodyTokens));
    }

    /**
     * Holds direct raw-index lookup and authoritative token metadata for one materialized input range.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class MaterializedTokens {

        /**
         * Stores the first raw input index covered by the direct ordinal table.
         */
        private final int from;

        /**
         * Stores significant ordinals plus one by raw index; zero marks trivia.
         */
        private final int @NotNull [] ordinalByRaw;

        /**
         * Stores materialized body-token values in significant-token order.
         */
        @NotNull
        private final List<CompiledMacro.BodyToken> bodyTokens;

        /**
         * Captures freshly allocated immutable materialization metadata.
         *
         * @param from first raw input index
         * @param ordinalByRaw significant ordinals plus one by raw index
         * @param bodyTokens materialized token values
         */
        private MaterializedTokens(final int from,
                @NotNull final int @NotNull [] ordinalByRaw,
                @NotNull final List<CompiledMacro.BodyToken> bodyTokens) {
            this.from = from;
            this.ordinalByRaw = ordinalByRaw;
            this.bodyTokens = bodyTokens;
        }

        /**
         * Finds a significant raw token index in constant time.
         *
         * @param rawIndex the raw input index
         * @return its ordinal, or {@code -1} when the index is absent or trivia
         */
        int find(final int rawIndex) {
            final int offset = rawIndex - this.from;
            if (offset < 0 || offset >= this.ordinalByRaw.length) {
                return -1;
            }
            return this.ordinalByRaw[offset] - 1;
        }

        /**
         * Returns all materialized body-token values.
         *
         * @return immutable token metadata in significant-token order
         */
        @NotNull
        List<CompiledMacro.BodyToken> bodyTokens() {
            return this.bodyTokens;
        }

        /**
         * Returns one materialized body-token value.
         *
         * @param ordinal the significant ordinal
         * @return immutable token metadata
         */
        @NotNull
        CompiledMacro.BodyToken bodyToken(final int ordinal) {
            return this.bodyTokens.get(ordinal);
        }
    }

    /**
     * Compiles one top-level or non-nested group range.
     *
     * @param from inclusive body ordinal
     * @param to exclusive body ordinal
     * @param preliminary preliminary classifications
     * @param parameterIndices parameter indices
     * @param stringize stringize-operator marks
     * @param groups optional groups by name ordinal
     * @param body body-token metadata
     * @param poller cumulative cancellation poller
     * @return immutable compiled item list
     */
    @NotNull
    private static List<CompiledMacro.Item> compileRange(final int from,
            final int to,
            @NotNull final Preliminary[] preliminary,
            @NotNull final int[] parameterIndices,
            @NotNull final boolean[] stringize,
            @NotNull final Group[] groups,
            @NotNull final List<CompiledMacro.BodyToken> body,
            @NotNull final Poller poller) {
        final List<CompiledMacro.Item> items = new ArrayList<>(to - from);
        int index = from;
        while (index < to) {
            poller.operation();
            if (stringize[index]) {
                final int target = index + 1;
                final Group group = groups[target];
                if (group != null) {
                    final List<CompiledMacro.Item> nested = compileRange(
                            group.open() + 1, group.close(), preliminary, parameterIndices,
                            stringize, groups, body, poller);
                    items.add(CompiledMacro.Item.group(
                            CompiledMacro.ItemKind.STRINGIZE_GROUP, target, nested));
                    index = group.close() + 1;
                } else {
                    items.add(CompiledMacro.Item.simple(
                            CompiledMacro.ItemKind.STRINGIZE, index, parameterIndices[target]));
                    index += 2;
                }
                continue;
            }
            final Group group = groups[index];
            if (group != null) {
                final List<CompiledMacro.Item> nested = compileRange(
                        group.open() + 1, group.close(), preliminary, parameterIndices,
                        stringize, groups, body, poller);
                items.add(CompiledMacro.Item.group(CompiledMacro.ItemKind.GROUP, index, nested));
                index = group.close() + 1;
                continue;
            }
            final CompiledMacro.ItemKind itemKind = switch (preliminary[index]) {
                case PARAMETER -> CompiledMacro.ItemKind.PARAMETER;
                case PASTE -> CompiledMacro.ItemKind.PASTE;
                case TOKEN, OPTIONAL_NAME -> CompiledMacro.ItemKind.TOKEN;
            };
            items.add(CompiledMacro.Item.simple(itemKind, index, parameterIndices[index]));
            index++;
        }
        return List.copyOf(items);
    }

    /**
     * Computes parameter pre-expansion requirements without recursing by input depth.
     *
     * @param items top-level items
     * @param parameterCount total parameter count
     * @param variadicIndex variadic parameter index, or {@code -1}
     * @param poller cumulative cancellation poller
     * @return immutable requirement arrays
     */
    @NotNull
    private static ExpansionNeeds expansionNeeds(@NotNull final List<CompiledMacro.Item> items,
            final int parameterCount,
            final int variadicIndex,
            @NotNull final Poller poller) {
        final boolean[] required = new boolean[parameterCount];
        final boolean[] ordered = new boolean[parameterCount];
        final int[] order = new int[parameterCount];
        int orderSize = 0;
        boolean groupNeedsVariadic = false;
        for (int index = 0; index < items.size(); index++) {
            poller.operation();
            final CompiledMacro.Item item = items.get(index);
            if (item.kind() == CompiledMacro.ItemKind.PARAMETER
                    && !adjacentToPaste(items, index)) {
                final int parameter = item.parameterIndex();
                required[parameter] = true;
                if (!ordered[parameter]) {
                    ordered[parameter] = true;
                    order[orderSize++] = parameter;
                }
            } else if (item.kind() == CompiledMacro.ItemKind.GROUP
                    || item.kind() == CompiledMacro.ItemKind.STRINGIZE_GROUP) {
                groupNeedsVariadic = true;
                final List<CompiledMacro.Item> nested = item.groupItems();
                for (int nestedIndex = 0; nestedIndex < nested.size(); nestedIndex++) {
                    poller.operation();
                    final CompiledMacro.Item nestedItem = nested.get(nestedIndex);
                    if (nestedItem.kind() == CompiledMacro.ItemKind.PARAMETER
                            && !adjacentToPaste(nested, nestedIndex)) {
                        final int parameter = nestedItem.parameterIndex();
                        required[parameter] = true;
                        if (!ordered[parameter]) {
                            ordered[parameter] = true;
                            order[orderSize++] = parameter;
                        }
                    }
                }
            }
        }
        if (groupNeedsVariadic && variadicIndex >= 0) {
            required[variadicIndex] = true;
            if (!ordered[variadicIndex]) {
                order[orderSize++] = variadicIndex;
            }
        }
        return new ExpansionNeeds(required, Arrays.copyOf(order, orderSize));
    }

    /**
     * Reports whether a parameter item has a paste neighbor in its own item list.
     *
     * @param items containing item list
     * @param index parameter item index
     * @return {@code true} when the previous or next item is paste
     */
    private static boolean adjacentToPaste(@NotNull final List<CompiledMacro.Item> items, final int index) {
        return index > 0 && items.get(index - 1).kind() == CompiledMacro.ItemKind.PASTE
                || index + 1 < items.size() && items.get(index + 1).kind() == CompiledMacro.ItemKind.PASTE;
    }

    /**
     * Returns a definition span only when its complete range is live in the active lineage.
     *
     * @param span candidate span
     * @param sources active source map
     * @return usable span, or {@code null}
     */
    @Nullable
    private static Span usableSpan(@Nullable final Span span, @NotNull final SourceMap sources) {
        if (span == null) {
            return null;
        }
        final SourceUnit unit = sources.findUnit(span.unit());
        return unit != null && span.start() >= 0 && span.end() <= unit.length() ? span : null;
    }

    /**
     * Reports one deferred definition error at its first attempted invocation.
     *
     * @param diagnostics diagnostic collector
     * @param code definition error code
     * @param fallback public invoking-name location
     * @param definition usable definition location, or {@code null}
     * @param bodyAnchor precise invalid body location, or {@code null}
     * @param name defined macro name
     * @param invocationAnchored whether this is a deferred shared definition
     * @param arguments diagnostic message arguments
     * @return emitted diagnostic proof
     */
    @NotNull
    private static ErrorReported reportDefinitionError(@NotNull final Diagnostics diagnostics,
            @NotNull final PreprocessCodes code,
            @NotNull final Span fallback,
            @Nullable final Span definition,
            @Nullable final Span bodyAnchor,
            @NotNull final String name,
            final boolean invocationAnchored,
            @NotNull final Arg @NotNull ... arguments) {
        if (!invocationAnchored) {
            return diagnostics.error(code, bodyAnchor == null
                    ? definition == null ? fallback : definition : bodyAnchor, arguments);
        }
        final DiagnosticBuilder builder = diagnostics.build(code, fallback, code.template().bind(arguments));
        return definition == null
                ? builder.emit()
                : builder.note(definition, "in definition of macro " + name).emit();
    }

    /**
     * Reports a paste-at-edge error at the invocation that first needs the definition.
     *
     * @param diagnostics diagnostic collector
     * @param fallback public invoking-name location
     * @param definition usable definition location, or {@code null}
     * @param name defined macro name
     * @param invocationAnchored whether this is a deferred shared definition
     * @param token paste token
     */
    private static void reportPasteAtEdge(@NotNull final Diagnostics diagnostics,
            @NotNull final Span fallback,
            @Nullable final Span definition,
            @NotNull final String name,
            final boolean invocationAnchored,
            @NotNull final CompiledMacro.BodyToken token) {
        reportDefinitionError(
                diagnostics, PreprocessCodes.PASTE_AT_BODY_EDGE, fallback, definition, token.spellingSpan(), name,
                invocationAnchored, Arg.code("operator", token.text()));
    }

    /**
     * Reports a malformed optional-group error at the invocation that first needs the definition.
     *
     * @param diagnostics diagnostic collector
     * @param fallback public invoking-name location
     * @param definition usable definition location, or {@code null}
     * @param macroName defined macro name
     * @param invocationAnchored whether this is a deferred shared definition
     * @param token optional-name token
     * @param name configured optional-group name
     */
    private static void reportMalformedGroup(@NotNull final Diagnostics diagnostics,
            @NotNull final Span fallback,
            @Nullable final Span definition,
            @NotNull final String macroName,
            final boolean invocationAnchored,
            @NotNull final CompiledMacro.BodyToken token,
            @NotNull final String name) {
        reportDefinitionError(
                diagnostics, PreprocessCodes.MALFORMED_OPTIONAL_GROUP, fallback, definition,
                token.spellingSpan(), macroName, invocationAnchored, Arg.code("name", name));
    }

    /**
     * Counts cumulative compilation work and polls at fixed thresholds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Poller {

        /**
         * Effective cancellation source.
         */
        @NotNull private final Cancellation cancellation;
        /**
         * Completed proportional operations.
         */
        private long operations;
        /**
         * Next cancellation threshold.
         */
        private long nextPoll = 1_024L;

        /**
         * Creates one poller.
         *
         * @param cancellation effective cancellation source
         */
        private Poller(@NotNull final Cancellation cancellation) {
            this.cancellation = cancellation;
        }

        /**
         * Counts one operation and checks every crossed threshold.
         */
        private void operation() {
            if (this.operations < Long.MAX_VALUE) {
                this.operations++;
            }
            while (this.operations >= this.nextPoll) {
                this.cancellation.checkCancelled();
                if (this.nextPoll > Long.MAX_VALUE - 1_024L) {
                    this.nextPoll = Long.MAX_VALUE;
                    return;
                }
                this.nextPoll += 1_024L;
            }
        }
    }

    /**
     * Identifies a preliminary replacement-list classification.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Preliminary {
        /**
         * Ordinary token.
         */
        TOKEN,
        /**
         * Parameter reference.
         */
        PARAMETER,
        /**
         * Paste operator.
         */
        PASTE,
        /**
         * Configured optional-group name.
         */
        OPTIONAL_NAME
    }

    /**
     * Delimits one validated optional group in body ordinals.
     *
     * @param open opening-parenthesis ordinal
     * @param close closing-parenthesis ordinal
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Group(int open, int close) {
    }

    /**
     * Holds computed parameter-expansion metadata.
     *
     * @param required requirement bits by parameter
     * @param order parameters in first-use order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ExpansionNeeds(boolean @NotNull [] required, int @NotNull [] order) {
    }
}

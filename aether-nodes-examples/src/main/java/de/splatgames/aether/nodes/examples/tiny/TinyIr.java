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

package de.splatgames.aether.nodes.examples.tiny;

import de.splatgames.aether.nodes.analysis.Declared;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.analysis.Namespace;
import de.splatgames.aether.nodes.analysis.Resolution;
import de.splatgames.aether.nodes.analysis.ResolutionDiagnostics;
import de.splatgames.aether.nodes.analysis.Symbol;
import de.splatgames.aether.nodes.analysis.scope.LexicalEnv;
import de.splatgames.aether.nodes.analysis.scope.Scope;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.BlockCall;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.CfgVerifier;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.InstructionSet;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;

import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Binary;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Call;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Expr;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Let;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Ns;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Num;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Param;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Var;

/**
 * Defines and constructs the straight-line control-flow graphs consumed by the tiny backends.
 *
 * <p>Expression lowering is iterative and preserves source evaluation order for arbitrarily deep syntax. Local lookup
 * walks the persistent lexical environment from newest binding to oldest, so resolving many distinct bindings in one
 * function can take quadratic aggregate time. The example deliberately adds no language-specific limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TinyIr {

    /**
     * Number of expression visits between cooperative cancellation polls.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Instruction semantics shared by construction and both backends.
     */
    @NotNull
    static final InstructionSet<Inst> INSTRUCTIONS = new TinyInstructions();

    /**
     * Prevents construction of the lowering namespace.
     */
    private TinyIr() {
    }

    /**
     * Represents one tiny instruction with its guest-source span.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    sealed interface Inst permits Const, Arith, CallInst, Ret {

        /**
         * Returns the guest expression span represented by the instruction.
         *
         * @return source span used by mapped backends
         */
        @NotNull
        Span span();
    }

    /**
     * Defines a signed 64-bit constant.
     *
     * @param value constant bits
     * @param span guest literal or recovery span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Const(long value, @NotNull Span span) implements Inst {

        /**
         * Rejects a missing source span.
         *
         * @throws NullPointerException if {@code span} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Const {
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Defines a wrapping arithmetic result.
     *
     * @param operator addition, subtraction or multiplication kind
     * @param left left operand
     * @param right right operand
     * @param span complete guest expression span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Arith(@NotNull SyntaxKind operator, @NotNull ValueId left, @NotNull ValueId right,
                 @NotNull Span span) implements Inst {

        /**
         * Rejects missing instruction components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Arith {
            Objects.requireNonNull(operator, "operator");
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Defines a direct function call whose arguments are already evaluated.
     *
     * @param callee resolved or diagnosed function name
     * @param arguments immutable argument values in evaluation order
     * @param span complete guest call span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CallInst(@NotNull Name callee, @NotNull @Unmodifiable List<ValueId> arguments,
                    @NotNull Span span) implements Inst {

        /**
         * Defensively copies arguments and rejects missing components or elements.
         *
         * @throws NullPointerException if a component or argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CallInst {
            Objects.requireNonNull(callee, "callee");
            arguments = List.copyOf(arguments);
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Terminates a function with one result value.
     *
     * @param value returned value
     * @param span guest result-expression span
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Ret(@NotNull ValueId value, @NotNull Span span) implements Inst {

        /**
         * Rejects missing terminator components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Ret {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(span, "span");
        }
    }

    /**
     * Associates a source-level value name and declaration span with one CFG value.
     *
     * @param name bound name
     * @param span declaration span used for diagnostics
     * @param value CFG value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record LocalValue(@NotNull Name name, @NotNull Span span, @NotNull ValueId value) implements Symbol {

        /**
         * Rejects missing binding components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        LocalValue {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(span, "span");
            Objects.requireNonNull(value, "value");
        }

        /**
         * Returns the namespace used by parameter, binding and variable resolution.
         *
         * @return the value namespace
         */
        @NotNull
        @Override
        public Namespace namespace() {
            return Ns.VALUE;
        }
    }

    /**
     * Carries declarations and mutable function CFGs from lowering to one compilation's backends.
     *
     * <p>The lists and map are immutable, but each CFG remains mutable. A value is confined to one compilation and is
     * handed directly from lowering to its backends rather than shared between threads.
     *
     * @param functions immutable declarations in source order
     * @param bodies immutable source-ordered map from first declaration name to body CFG
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Lowered(@NotNull @Unmodifiable List<FunctionDecl> functions,
                   @NotNull @Unmodifiable Map<Name, Cfg<Inst>> bodies) {

        /**
         * Defensively copies both containers while retaining CFG identity.
         *
         * @throws NullPointerException if a container, entry or element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Lowered {
            functions = List.copyOf(functions);
            final LinkedHashMap<Name, Cfg<Inst>> copy = new LinkedHashMap<>();
            for (final Map.Entry<Name, Cfg<Inst>> entry : bodies.entrySet()) {
                copy.put(
                        Objects.requireNonNull(entry.getKey(), "body name"),
                        Objects.requireNonNull(entry.getValue(), "body CFG"));
            }
            bodies = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * Resolves declarations and lowers every complete function body into a verified single-block CFG.
     *
     * <p>The first top-level declaration of a duplicate name remains visible. A later duplicate reports {@code AN0520}.
     * Parameter duplicates also report {@code AN0520}, but the later parameter becomes visible. Local bindings shadow
     * parameters and earlier bindings after their initializer has been lowered. Missing names report {@code AN0521}; a
     * resolved call with the wrong argument count reports {@code TY0001}. Placeholders preserve CFG validity after
     * every source error.
     *
     * @param functions parsed declarations in source order
     * @param diagnostics open collector receiving semantic and verifier diagnostics
     * @param cancellation cooperative cancellation token
     * @return declarations and source-ordered CFG bodies
     * @throws NullPointerException if an argument or declaration is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is requested
     */
    @NotNull
    static Lowered lower(@NotNull final List<FunctionDecl> functions, @NotNull final Diagnostics diagnostics,
                         @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(functions, "functions");
        Objects.requireNonNull(diagnostics, "diagnostics");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<FunctionDecl> declarations = List.copyOf(functions);
        final Scope<FunctionDecl> functionScope = Scope.root();
        for (final FunctionDecl function : declarations) {
            final Declared<FunctionDecl> declared = functionScope.declare(function);
            if (declared instanceof Declared.Duplicate<FunctionDecl> duplicate) {
                final ErrorReported _ = ResolutionDiagnostics.duplicate(
                        diagnostics,
                        duplicate.rejected().nameSpan(),
                        duplicate.existing().nameSpan(),
                        duplicate.rejected().name());
            }
        }
        functionScope.freeze();

        final LinkedHashMap<Name, Cfg<Inst>> bodies = new LinkedHashMap<>();
        final long[] visited = {0L};
        for (final FunctionDecl function : declarations) {
            cancellation.checkCancelled();
            if (function.result() == null) {
                continue;
            }
            // @formatter:off
            // @start region="tinyLowerFunction"
            final Cfg<Inst> cfg = Cfg.create(INSTRUCTIONS);
            LexicalEnv<LocalValue> environment = LexicalEnv.empty();
            for (final Param parameter : function.parameters()) {
                final ValueId value = cfg.addParameter(cfg.entry());
                final Resolution<LocalValue> prior = environment.resolve(parameter.name(), Ns.VALUE);
                if (prior instanceof Resolution.Found<LocalValue> found) {
                    final ErrorReported _ = ResolutionDiagnostics.duplicate(
                            diagnostics, parameter.span(), found.symbol().span(), parameter.name());
                }
                environment = environment.with(new LocalValue(parameter.name(), parameter.span(), value));
            }
            for (final Let binding : function.lets()) {
                final ValueId value = lowerExpression(
                        binding.value(), cfg, environment, functionScope, diagnostics, cancellation, visited);
                environment = environment.with(new LocalValue(binding.name(), binding.nameSpan(), value));
            }
            final Expr result = Objects.requireNonNull(function.result(), "function result");
            final ValueId value = lowerExpression(
                    result, cfg, environment, functionScope, diagnostics, cancellation, visited);
            cfg.append(cfg.entry(), new Ret(value, result.span()));
            CfgVerifier.report(cfg, function.name().text(), diagnostics);
            bodies.putIfAbsent(function.name(), cfg);
            // @end
            // @formatter:on
        }
        return new Lowered(declarations, bodies);
    }

    /**
     * Lowers one expression by iterative post-order traversal.
     *
     * @param root root expression
     * @param cfg destination CFG
     * @param environment lexical values visible at the expression
     * @param functions frozen function scope
     * @param diagnostics open diagnostic collector
     * @param cancellation cooperative cancellation token
     * @param visited shared expression-visit counter
     * @return CFG value produced for the root
     * @throws IllegalStateException if traversal invariants are violated
     */
    @NotNull
    private static ValueId lowerExpression(@NotNull final Expr root, @NotNull final Cfg<Inst> cfg,
                                           @NotNull final LexicalEnv<LocalValue> environment,
                                           @NotNull final Scope<FunctionDecl> functions,
                                           @NotNull final Diagnostics diagnostics,
                                           @NotNull final Cancellation cancellation,
                                           @NotNull final long[] visited) {
        final Deque<Work> work = new ArrayDeque<>();
        final Deque<ValueId> values = new ArrayDeque<>();
        work.push(new Work(root, false));
        while (!work.isEmpty()) {
            final Work item = work.pop();
            if (!item.emit()) {
                visited[0]++;
                if (visited[0] % CANCELLATION_INTERVAL == 0L) {
                    cancellation.checkCancelled();
                }
                work.push(new Work(item.expression(), true));
                switch (item.expression()) {
                    case Binary binary -> {
                        work.push(new Work(binary.right(), false));
                        work.push(new Work(binary.left(), false));
                    }
                    case Call call -> {
                        final List<Expr> arguments = call.arguments();
                        for (int index = arguments.size() - 1; index >= 0; index--) {
                            work.push(new Work(arguments.get(index), false));
                        }
                    }
                    case Num _, Var _ -> {
                    }
                }
                continue;
            }
            switch (item.expression()) {
                case Num number -> values.push(append(cfg, new Const(number.value(), number.span())));
                case Var variable -> values.push(resolveValue(variable, cfg, environment, diagnostics));
                case Binary binary -> {
                    final ValueId right = values.pop();
                    final ValueId left = values.pop();
                    values.push(append(cfg, new Arith(binary.operator(), left, right, binary.span())));
                }
                case Call call -> values.push(lowerCall(call, cfg, functions, diagnostics, cancellation, values));
            }
        }
        if (values.size() != 1) {
            throw new IllegalStateException("expression lowering produced " + values.size() + " values");
        }
        return values.pop();
    }

    /**
     * Resolves one local reference or emits a zero placeholder after {@code AN0521}.
     *
     * @param variable unresolved reference
     * @param cfg destination CFG
     * @param environment visible lexical bindings
     * @param diagnostics open diagnostic collector
     * @return resolved or placeholder CFG value
     */
    @NotNull
    private static ValueId resolveValue(@NotNull final Var variable, @NotNull final Cfg<Inst> cfg,
                                        @NotNull final LexicalEnv<LocalValue> environment,
                                        @NotNull final Diagnostics diagnostics) {
        return switch (environment.resolve(variable.name(), Ns.VALUE)) {
            case Resolution.Found<LocalValue> found -> found.symbol().value();
            case Resolution.NotFound<LocalValue> missing -> {
                final ErrorReported _ = ResolutionDiagnostics.notFound(
                        diagnostics, variable.span(), Ns.VALUE, missing, LocalValue::span);
                yield append(cfg, new Const(0L, variable.span()));
            }
            default -> {
                final ErrorReported _ = diagnostics.bug(variable.span(), "unexpected local resolution result");
                yield append(cfg, new Const(0L, variable.span()));
            }
        };
    }

    /**
     * Restores source argument order, checks the declaration and appends one call instruction.
     *
     * @param call source call
     * @param cfg destination CFG
     * @param functions frozen function scope
     * @param diagnostics open diagnostic collector
     * @param cancellation cooperative cancellation token
     * @param values completed expression values
     * @return result value of the appended call
     */
    @NotNull
    private static ValueId lowerCall(@NotNull final Call call, @NotNull final Cfg<Inst> cfg,
                                     @NotNull final Scope<FunctionDecl> functions,
                                     @NotNull final Diagnostics diagnostics,
                                     @NotNull final Cancellation cancellation,
                                     @NotNull final Deque<ValueId> values) {
        final ArrayList<ValueId> arguments = new ArrayList<>(call.arguments().size());
        for (int index = 0; index < call.arguments().size(); index++) {
            arguments.add(values.pop());
            if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
        }
        Collections.reverse(arguments);
        switch (functions.resolve(call.callee(), Ns.FUNCTION)) {
            case Resolution.Found<FunctionDecl> found -> {
                final FunctionDecl target = found.symbol();
                if (arguments.size() != target.parameters().size()) {
                    final ErrorReported _ = diagnostics.build(
                                    TinyCodes.ARGUMENT_COUNT,
                                    call.span(),
                                    TinyCodes.ARGUMENT_COUNT.message(
                                            Arg.code("name", call.callee().text()),
                                            Arg.count("expected", target.parameters().size(), "argument", "arguments"),
                                            Arg.number("actual", arguments.size())))
                            .label(Label.secondary(target.nameSpan(), "defined here"))
                            .emitError();
                }
            }
            case Resolution.NotFound<FunctionDecl> missing -> {
                final ErrorReported _ = ResolutionDiagnostics.notFound(
                        diagnostics, call.span(), Ns.FUNCTION, missing, FunctionDecl::nameSpan);
            }
            default -> {
                final ErrorReported _ = diagnostics.bug(call.span(), "unexpected function resolution result");
            }
        }
        return append(cfg, new CallInst(call.callee(), arguments, call.span()));
    }

    /**
     * Appends one result-producing instruction and returns its sole result.
     *
     * @param cfg destination CFG
     * @param instruction result-producing instruction
     * @return the instruction's sole result value
     */
    @NotNull
    private static ValueId append(@NotNull final Cfg<Inst> cfg, @NotNull final Inst instruction) {
        final InstId id = cfg.append(cfg.entry(), instruction);
        return cfg.result(id);
    }

    /**
     * Marks an expression for either descent or emission in the explicit traversal stack.
     *
     * @param expression syntax expression
     * @param emit whether children have already been lowered
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Work(@NotNull Expr expression, boolean emit) {

        /**
         * Rejects a missing expression.
         *
         * @throws NullPointerException if {@code expression} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Work {
            Objects.requireNonNull(expression, "expression");
        }
    }

    /**
     * Adapts tiny instruction records to the generic CFG contract.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TinyInstructions implements InstructionSet<Inst> {

        /**
         * Creates the stateless shared adapter.
         */
        private TinyInstructions() {
        }

        /**
         * Returns one result for values and none for the return terminator.
         *
         * @param instruction instruction to inspect
         * @return zero or one
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @Override
        public int resultCount(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return instruction instanceof Ret ? 0 : 1;
        }

        // @formatter:off
        // @start region="tinyInstructionShape"
        /**
         * Returns ordinary operands in evaluation order.
         *
         * @param instruction instruction to inspect
         * @return immutable ordered operands
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<ValueId> operands(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return switch (instruction) {
                case Const _ -> List.of();
                case Arith arithmetic -> List.of(arithmetic.left(), arithmetic.right());
                case CallInst call -> call.arguments();
                case Ret ret -> List.of(ret.value());
            };
        }

        /**
         * Identifies return as the only terminator.
         *
         * @param instruction instruction to inspect
         * @return whether the instruction is a return
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @Override
        public boolean isTerminator(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return instruction instanceof Ret;
        }

        /**
         * Returns no successors because every body is straight-line.
         *
         * @param instruction instruction to inspect
         * @return the empty list
         * @throws NullPointerException if {@code instruction} is {@code null}
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<BlockCall> successors(@NotNull final Inst instruction) {
            Objects.requireNonNull(instruction, "instruction");
            return List.of();
        }
        // @end
        // @formatter:on

        /**
         * Maps every referenced CFG value while preserving identity when unchanged.
         *
         * @param instruction instruction to rebuild
         * @param mapping mapping applied to operands and arguments
         * @return original instruction or a compatible replacement
         * @throws NullPointerException if an argument or mapped value is {@code null}
         */
        @NotNull
        @Override
        public Inst mapValues(@NotNull final Inst instruction,
                              @NotNull final UnaryOperator<ValueId> mapping) {
            Objects.requireNonNull(instruction, "instruction");
            Objects.requireNonNull(mapping, "mapping");
            return switch (instruction) {
                case Const _ -> instruction;
                case Arith arithmetic -> {
                    final ValueId left = mapped(mapping, arithmetic.left());
                    final ValueId right = mapped(mapping, arithmetic.right());
                    yield left.equals(arithmetic.left()) && right.equals(arithmetic.right())
                            ? instruction : new Arith(arithmetic.operator(), left, right, arithmetic.span());
                }
                case CallInst call -> {
                    final ArrayList<ValueId> arguments = new ArrayList<>(call.arguments().size());
                    boolean changed = false;
                    for (final ValueId argument : call.arguments()) {
                        final ValueId value = mapped(mapping, argument);
                        arguments.add(value);
                        changed |= !value.equals(argument);
                    }
                    yield changed ? new CallInst(call.callee(), arguments, call.span()) : instruction;
                }
                case Ret ret -> {
                    final ValueId value = mapped(mapping, ret.value());
                    yield value.equals(ret.value()) ? instruction : new Ret(value, ret.span());
                }
            };
        }

        /**
         * Rejects successor replacement because tiny terminators have no successors.
         *
         * @param instruction terminator presented by the CFG
         * @param successors replacement successor list
         * @return never returns normally
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException always, because no tiny instruction has successors
         */
        @NotNull
        @Override
        public Inst withSuccessors(@NotNull final Inst instruction,
                                   @NotNull @Unmodifiable final List<BlockCall> successors) {
            Objects.requireNonNull(instruction, "instruction");
            Objects.requireNonNull(successors, "successors");
            throw new IllegalArgumentException("tiny instructions have no successors");
        }

        /**
         * Applies one value mapping and rejects a broken mapper result.
         *
         * @param mapping caller-supplied mapping
         * @param value original value
         * @return non-null mapped value
         * @throws NullPointerException if the mapper returns {@code null}
         */
        @NotNull
        private static ValueId mapped(@NotNull final UnaryOperator<ValueId> mapping,
                                      @NotNull final ValueId value) {
            return Objects.requireNonNull(mapping.apply(value), "mapped value");
        }
    }
}

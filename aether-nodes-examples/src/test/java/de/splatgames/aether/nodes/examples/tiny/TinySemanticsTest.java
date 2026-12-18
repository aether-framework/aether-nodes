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

import de.splatgames.aether.nodes.LanguageResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.wasm.binary.WasmBinary;
import de.splatgames.aether.nodes.wasm.feature.WasmFeatures;
import de.splatgames.aether.nodes.wasm.decode.module.DecodedModule;
import de.splatgames.aether.nodes.wasm.decode.WasmReader;
import de.splatgames.aether.nodes.wasm.validate.WasmValidator;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SplittableRandom;

import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Binary;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Call;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Expr;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Num;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Var;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Compares generated tiny programs with an AST evaluator independent of lowering and both backends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TinySemanticsTest {

    /**
     * Number of deterministic generated programs.
     */
    private static final int SEEDS = 100;

    @Test
    @DisplayName("one hundred generated programs agree with the parsed-AST reference evaluator")
    void randomProgramsAgreeWithReferenceEvaluator() {
        for (long seed = 0L; seed < SEEDS; seed++) {
            final String program = program(seed);
            final LanguageResult<List<FunctionDecl>> parsed = TinyCompiler.LANGUAGE.parseValue(
                    SourceText.of("random.tiny", program), TinyParser::new, TinyParser::file);
            assertFalse(parsed.hasErrors(), "parse failed for seed=" + seed + '\n' + parsed.render());
            final List<FunctionDecl> declarations = parsed.valueOrThrow();
            final long expected = evaluate(declarations, "main", List.of());
            final TinyCompiler.Compilation compilation = TinyCompiler.compile("random.tiny", program);
            assertFalse(compilation.diagnostics().hasErrors(),
                    "compile failed for seed=" + seed + '\n' + compilation.render());
            final WasmBinary binary = Objects.requireNonNull(compilation.wasm(), "WebAssembly output");
            final DecodedModule module = WasmReader.read(binary.bytes(), WasmFeatures.wasm2()).moduleOrThrow();
            assertEquals(List.of(), WasmValidator.validate(module, WasmFeatures.wasm2()), "seed=" + seed);
            assertEquals(new WasmSubsetInterpreter.Returned(expected),
                    WasmSubsetInterpreter.run(module, "main", new long[0], 100_000L),
                    "seed=" + seed + '\n' + program);
        }
    }

    @NotNull
    private static String program(final long seed) {
        final SplittableRandom random = new SplittableRandom(seed);
        final List<Signature> functions = new ArrayList<>();
        final StringBuilder result = new StringBuilder();
        final int functionCount = 1 + random.nextInt(4);
        for (int index = 0; index < functionCount; index++) {
            final Signature signature = new Signature("f" + index, random.nextInt(4));
            appendFunction(result, signature, functions, random);
            functions.add(signature);
        }
        appendFunction(result, new Signature("main", 0), functions, random);
        return result.toString();
    }

    private static void appendFunction(@NotNull final StringBuilder target, @NotNull final Signature signature,
                                       @NotNull final List<Signature> callable,
                                       @NotNull final SplittableRandom random) {
        target.append("fn ").append(signature.name()).append('(');
        final List<String> visible = new ArrayList<>();
        for (int index = 0; index < signature.parameters(); index++) {
            if (index > 0) {
                target.append(", ");
            }
            final String parameter = "p" + index;
            target.append(parameter);
            visible.add(parameter);
        }
        target.append(") { ");
        final int lets = random.nextInt(4);
        for (int index = 0; index < lets; index++) {
            final String local = "l" + index;
            target.append("let ").append(local).append(" = ")
                    .append(expression(random, visible, callable, 3)).append("; ");
            visible.add(local);
        }
        target.append("return ").append(expression(random, visible, callable, 3)).append("; }\n");
    }

    @NotNull
    private static String expression(@NotNull final SplittableRandom random,
                                     @NotNull final List<String> visible,
                                     @NotNull final List<Signature> callable,
                                     final int depth) {
        final int alternatives = depth == 0 ? 2 : 4;
        final int choice = random.nextInt(alternatives);
        if (choice == 1 && !visible.isEmpty()) {
            return visible.get(random.nextInt(visible.size()));
        }
        if (depth > 0 && choice == 2) {
            final String operator = switch (random.nextInt(3)) {
                case 0 -> "+";
                case 1 -> "-";
                default -> "*";
            };
            return '(' + expression(random, visible, callable, depth - 1)
                    + ' ' + operator + ' '
                    + expression(random, visible, callable, depth - 1) + ')';
        }
        if (depth > 0 && choice == 3 && !callable.isEmpty()) {
            final Signature callee = callable.get(random.nextInt(callable.size()));
            final StringBuilder result = new StringBuilder(callee.name()).append('(');
            for (int index = 0; index < callee.parameters(); index++) {
                if (index > 0) {
                    result.append(", ");
                }
                result.append(expression(random, visible, callable, depth - 1));
            }
            return result.append(')').toString();
        }
        return random.nextInt(8) == 0 ? "9223372036854775807" : Integer.toString(random.nextInt(10));
    }

    private static long evaluate(@NotNull final List<FunctionDecl> declarations, @NotNull final String name,
                                 @NotNull final List<Long> arguments) {
        final Map<String, FunctionDecl> functions = new LinkedHashMap<>();
        for (final FunctionDecl declaration : declarations) {
            functions.put(declaration.name().text(), declaration);
        }
        return invoke(functions, name, arguments);
    }

    private static long invoke(@NotNull final Map<String, FunctionDecl> functions, @NotNull final String name,
                               @NotNull final List<Long> arguments) {
        final FunctionDecl function = Objects.requireNonNull(functions.get(name), "function " + name);
        if (arguments.size() != function.parameters().size()) {
            throw new AssertionError("reference call arity mismatch for " + name);
        }
        final Map<String, Long> environment = new HashMap<>();
        for (int index = 0; index < arguments.size(); index++) {
            environment.put(function.parameters().get(index).name().text(), arguments.get(index));
        }
        for (final TinySyntax.Let binding : function.lets()) {
            environment.put(binding.name().text(), expression(functions, environment, binding.value()));
        }
        return expression(
                functions, environment, Objects.requireNonNull(function.result(), "function result"));
    }

    private static long expression(@NotNull final Map<String, FunctionDecl> functions,
                                   @NotNull final Map<String, Long> environment,
                                   @NotNull final Expr expression) {
        return switch (expression) {
            case Num number -> number.value();
            case Var variable -> Objects.requireNonNull(
                    environment.get(variable.name().text()), "variable " + variable.name());
            case Binary binary -> {
                final long left = expression(functions, environment, binary.left());
                final long right = expression(functions, environment, binary.right());
                yield switch (binary.operator().display()) {
                    case "`+`" -> left + right;
                    case "`-`" -> left - right;
                    case "`*`" -> left * right;
                    default -> throw new AssertionError("unexpected operator " + binary.operator());
                };
            }
            case Call call -> {
                final List<Long> arguments = new ArrayList<>(call.arguments().size());
                for (final Expr argument : call.arguments()) {
                    arguments.add(expression(functions, environment, argument));
                }
                yield invoke(functions, call.callee().text(), arguments);
            }
        };
    }

    /**
     * Describes a generated function available to later declarations.
     *
     * @param name source name
     * @param parameters parameter count
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Signature(@NotNull String name, int parameters) {
    }
}

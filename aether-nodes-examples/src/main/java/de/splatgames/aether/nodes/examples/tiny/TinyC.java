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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.MappedRegion;
import de.splatgames.aether.nodes.emit.c.CArithmetic;
import de.splatgames.aether.nodes.emit.c.CAtom;
import de.splatgames.aether.nodes.emit.c.CIntType;
import de.splatgames.aether.nodes.emit.c.CLineDirectives;
import de.splatgames.aether.nodes.emit.c.CLiterals;
import de.splatgames.aether.nodes.emit.c.CNames;
import de.splatgames.aether.nodes.emit.c.CPrelude;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.InstId;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.source.SourceUnit;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Arith;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.CallInst;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Const;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Inst;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Lowered;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Ret;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;

/**
 * Emits deterministic C11 translation units from verified tiny CFGs.
 *
 * <p>Every function has a prototype, so calls may point forward. Arithmetic uses unsigned-cast helpers that define
 * two's-complement wrapping without signed-overflow undefined behavior. Statements carry guest line directives and
 * source-map regions. The backend is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TinyC {

    /**
     * Prevents construction of the stateless backend.
     */
    private TinyC() {
    }

    /**
     * Emits one complete C translation unit.
     *
     * <p>{@code lowered} must come from successful lowering. A zero-parameter function named {@code main} adds a host
     * wrapper that prints its result. Without that entry point, the result is a library translation unit containing
     * only the generated functions.
     *
     * @param lowered successfully lowered declarations and bodies
     * @param unit source unit owning every instruction span
     * @param presumedName diagnostic-safe file name used by {@code #line}
     * @return generated C text and output-to-guest mappings
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code presumedName} contains a lone surrogate that a C line directive
     *         cannot encode
     * @throws IllegalStateException if a body or arithmetic kind violates the lowering contract
     */
    @NotNull
    static CodeWriter emit(@NotNull final Lowered lowered, @NotNull final SourceUnit unit,
                           @NotNull final String presumedName) {
        Objects.requireNonNull(lowered, "lowered");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(presumedName, "presumedName");
        final CodeWriter c = CodeWriter.create();
        c.write(CPrelude.standard().text());
        if (hasEntryPoint(lowered)) {
            c.line("#include <stdio.h>");
        }
        for (final FunctionDecl function : lowered.functions()) {
            c.line(prototype(function, requireBody(function.name(), lowered)) + ";");
        }
        // @formatter:off
        // @start region="tinyEmitCFunctions"
        for (final FunctionDecl function : lowered.functions()) {
            final Cfg<Inst> cfg = requireBody(function.name(), lowered);
            c.line(prototype(function, cfg) + " {").indent();
            for (final InstId id : cfg.instructions(cfg.entry())) {
                final Inst instruction = cfg.instruction(id);
                final int line = unit.text().lines().lineOf(instruction.span().start()) + 1;
                c.line(CLineDirectives.directive(line, presumedName));
                try (final MappedRegion _ = c.mapped(instruction.span())) {
                    c.line(statement(cfg, id, instruction));
                }
            }
            c.dedent().line("}");
        }
        // @end
        // @formatter:on
        if (hasEntryPoint(lowered)) {
            c.line("int main(void) {").indent();
            c.line("printf(\"%lld\\n\", (long long) " + CNames.mangle("main") + "());");
            c.line("return 0;");
            c.dedent().line("}");
        }
        return c;
    }

    /**
     * Reports whether the translation unit can expose a host program entry point.
     *
     * @param lowered lowered declarations
     * @return whether a function named {@code main} has no parameters
     * @throws NullPointerException if {@code lowered} is {@code null}
     */
    static boolean hasEntryPoint(@NotNull final Lowered lowered) {
        Objects.requireNonNull(lowered, "lowered");
        for (final FunctionDecl function : lowered.functions()) {
            if (function.name().text().equals("main") && function.parameters().isEmpty()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Renders a function prototype or definition heading.
     *
     * @param function source declaration
     * @param cfg lowered body
     * @return C return type, mangled name and parameter declarations
     */
    @NotNull
    private static String prototype(@NotNull final FunctionDecl function, @NotNull final Cfg<Inst> cfg) {
        final List<String> parameters = new ArrayList<>();
        for (final ValueId value : cfg.parameters(cfg.entry())) {
            parameters.add("int64_t " + variable(value));
        }
        final String parameterText = parameters.isEmpty() ? "void" : String.join(", ", parameters);
        return "int64_t " + CNames.mangle(function.name().text()) + "(" + parameterText + ")";
    }

    /**
     * Renders one mapped C statement for a tiny instruction.
     *
     * @param cfg body containing the instruction
     * @param id instruction id used to name its result
     * @param instruction instruction record
     * @return one semicolon-terminated C statement
     */
    @NotNull
    private static String statement(@NotNull final Cfg<Inst> cfg, @NotNull final InstId id,
                                    @NotNull final Inst instruction) {
        return switch (instruction) {
            case Const constant -> "int64_t " + variable(cfg.result(id)) + " = "
                    + CLiterals.integer(CIntType.INT64, constant.value()) + ";";
            case Arith arithmetic -> "int64_t " + variable(cfg.result(id)) + " = "
                    + arithmetic(arithmetic) + ";";
            case CallInst call -> "int64_t " + variable(cfg.result(id)) + " = "
                    + CNames.mangle(call.callee().text()) + "(" + arguments(call.arguments()) + ");";
            case Ret ret -> "return " + variable(ret.value()) + ";";
        };
    }

    /**
     * Renders defined-behavior wrapping arithmetic for one binary instruction.
     *
     * @param arithmetic binary instruction
     * @return C expression preserving Java {@code long} wraparound
     * @throws IllegalStateException if the operator is not arithmetic
     */
    @NotNull
    private static String arithmetic(@NotNull final Arith arithmetic) {
        final CAtom left = CAtom.variable(variable(arithmetic.left()));
        final CAtom right = CAtom.variable(variable(arithmetic.right()));
        return switch (TinyKind.KINDS.require(arithmetic.operator())) {
            // @formatter:off
            // @start region="tinyEmitCArithmetic"
            case PLUS -> CArithmetic.wrappingAdd(CIntType.INT64, left, right);
            case MINUS -> CArithmetic.wrappingSubtract(CIntType.INT64, left, right);
            case STAR -> CArithmetic.wrappingMultiply(CIntType.INT64, left, right);
            // @end
            // @formatter:on
            default -> throw new IllegalStateException("unsupported arithmetic kind " + arithmetic.operator());
        };
    }

    /**
     * Renders comma-separated call arguments in source evaluation order.
     *
     * @param values argument values
     * @return comma-separated C variable names
     */
    @NotNull
    private static String arguments(@NotNull final List<ValueId> values) {
        final List<String> names = new ArrayList<>(values.size());
        for (final ValueId value : values) {
            names.add(variable(value));
        }
        return String.join(", ", names);
    }

    /**
     * Converts a CFG value index to its collision-free local variable name.
     *
     * @param value CFG value
     * @return {@code v} followed by the decimal value index
     */
    @NotNull
    private static String variable(@NotNull final ValueId value) {
        return "v" + value.index();
    }

    /**
     * Resolves one body after successful lowering.
     *
     * @param name function name
     * @param lowered lowered compilation
     * @return matching body CFG
     * @throws IllegalStateException if the lowering precondition was violated
     */
    @NotNull
    private static Cfg<Inst> requireBody(@NotNull final Name name, @NotNull final Lowered lowered) {
        final Cfg<Inst> body = lowered.bodies().get(name);
        if (body == null) {
            throw new IllegalStateException("missing body for function " + name.text());
        }
        return body;
    }
}

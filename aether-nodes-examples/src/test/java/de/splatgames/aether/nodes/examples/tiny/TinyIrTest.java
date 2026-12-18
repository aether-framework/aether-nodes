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
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.ir.cfg.Cfg;
import de.splatgames.aether.nodes.ir.cfg.ValueId;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Arith;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.CallInst;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Const;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Inst;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Lowered;
import static de.splatgames.aether.nodes.examples.tiny.TinyIr.Ret;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Verifies semantic resolution, iterative expression order and diagnostic anchors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TinyIrTest {

    @Test
    @DisplayName("area and main lower to literal source-order instruction sequences")
    void lowersAreaInSourceOrder() {
        final Lowering result = lower("""
                fn area(w, h) { return w * h; }
                fn main() { return area(6, 7) + 1 - 1; }
                """);

        assertAll(
                () -> assertFalse(result.diagnostics().hasErrors()),
                () -> assertEquals(List.of("Arith `*`", "Ret"), instructions(body(result.lowered(), "area"))),
                () -> assertEquals(List.of(
                                "Const 6", "Const 7", "Call area", "Const 1",
                                "Arith `+`", "Const 1", "Arith `-`", "Ret"),
                        instructions(body(result.lowered(), "main"))));
    }

    @Test
    @DisplayName("function and parameter duplicates report AN0520 at the rejected name")
    void reportsDuplicateDeclarations() {
        final String duplicateFunction = "fn same() { return 1; }\nfn same() { return 2; }\n";
        final String duplicateParameter = "fn first(x, x) { return x; }\n";
        final Lowering functions = lower(duplicateFunction);
        final Lowering parameters = lower(duplicateParameter);
        final int firstParameter = duplicateParameter.indexOf('x');
        final int secondParameter = duplicateParameter.indexOf('x', firstParameter + 1);

        assertAll(
                () -> assertDiagnostic(functions.diagnostics(), "AN0520", duplicateFunction.lastIndexOf("same"), 4),
                () -> assertDiagnostic(parameters.diagnostics(), "AN0520", secondParameter, 1),
                () -> assertEquals(1, functions.lowered().bodies().size()),
                () -> assertEquals(2, body(parameters.lowered(), "first").parameters(
                        body(parameters.lowered(), "first").entry()).size()));
    }

    @Test
    @DisplayName("unknown values and functions report AN0521 at their exact names")
    void reportsUnknownNames() {
        final String text = "fn main() { return missing + nope(); }\n";
        final Lowering result = lower(text);
        final List<Diagnostic> missing = result.diagnostics().all().stream()
                .filter(diagnostic -> code(diagnostic).equals("AN0521"))
                .toList();

        assertAll(
                () -> assertEquals(2, missing.size()),
                () -> assertEquals(text.indexOf("missing"), missing.get(0).anchorSpan().start()),
                () -> assertEquals(text.indexOf("nope"), missing.get(1).anchorSpan().start()));
    }

    @Test
    @DisplayName("a resolved call with the wrong arity reports TY0001 at the whole call")
    void reportsArgumentCount() {
        final String text = "fn pair(a, b) { return a; }\nfn main() { return pair(1); }\n";
        final Lowering result = lower(text);
        final Diagnostic diagnostic = result.diagnostics().all().stream()
                .filter(candidate -> code(candidate).equals("TY0001"))
                .findFirst()
                .orElseThrow();
        final int start = text.lastIndexOf("pair");

        assertAll(
                () -> assertEquals(start, diagnostic.anchorSpan().start()),
                () -> assertEquals(start + "pair(1)".length(), diagnostic.anchorSpan().end()),
                () -> assertEquals(2, diagnostic.labels().size()),
                () -> assertEquals("defined here", Objects.requireNonNull(
                        diagnostic.labels().get(1).message(), "secondary label message").toPlainString()));
    }

    @Test
    @DisplayName("local initializers see the previous binding and each binding shadows afterwards")
    void resolvesLocalShadowing() {
        final Lowering result = lower("fn main(x) { let x = x + 1; let x = x * 2; return x; }\n");
        final Cfg<Inst> cfg = body(result.lowered(), "main");
        final List<Inst> values = cfg.instructions(cfg.entry()).stream().map(cfg::instruction).toList();
        final Arith first = (Arith) values.get(1);
        final Arith second = (Arith) values.get(3);
        final Ret returned = (Ret) values.getLast();

        assertAll(
                () -> assertFalse(result.diagnostics().hasErrors()),
                () -> assertEquals(cfg.parameters(cfg.entry()).getFirst(), first.left()),
                () -> assertNotEquals(first.left(), second.left()),
                () -> assertEquals(cfg.result(cfg.instructions(cfg.entry()).get(3)), returned.value()));
    }

    @Test
    @DisplayName("nested calls preserve left-to-right source evaluation order")
    void preservesEvaluationOrder() {
        final Lowering result = lower("""
                fn a() { return 1; }
                fn b() { return 2; }
                fn c() { return 3; }
                fn f(x, y) { return x + y; }
                fn main() { return f(a(), b()) + c(); }
                """);
        final List<String> calls = body(result.lowered(), "main").instructions(
                        body(result.lowered(), "main").entry()).stream()
                .map(body(result.lowered(), "main")::instruction)
                .filter(CallInst.class::isInstance)
                .map(CallInst.class::cast)
                .map(call -> call.callee().text())
                .toList();

        assertEquals(List.of("a", "b", "f", "c"), calls);
    }

    @Test
    @DisplayName("lowering observes cancellation before entering a function")
    void observesCancellation() {
        final LanguageResult<List<FunctionDecl>> parsed = parse("fn main() { return 1; }");
        final Diagnostics diagnostics = TinyCompiler.LANGUAGE.newDiagnostics();
        final CancellationSource source = CancellationSource.create();
        source.cancel();

        assertThrows(CancelledException.class,
                () -> TinyIr.lower(parsed.valueOrThrow(), diagnostics, source.token()));
    }

    @Test
    @DisplayName("large call argument lists retain source order without stack or list-front insertion")
    void lowersLargeCallArgumentList() {
        final Lowering result = lower("fn f() { return 0; } fn main() { return f("
                + "1,".repeat(49_999) + "1); }");
        final Cfg<Inst> body = body(result.lowered(), "main");
        final CallInst call = body.instructions(body.entry()).stream()
                .map(body::instruction)
                .filter(CallInst.class::isInstance)
                .map(CallInst.class::cast)
                .findFirst()
                .orElseThrow();

        assertAll(
                () -> assertEquals(50_000, call.arguments().size()),
                () -> assertEquals(new ValueId(0), call.arguments().getFirst()),
                () -> assertEquals(new ValueId(49_999), call.arguments().getLast()),
                () -> assertEquals("TY0001", code(result.diagnostics().all().getFirst())));
    }

    @Test
    @DisplayName("lowering rejects null API arguments")
    void rejectsNullArguments() {
        final Diagnostics diagnostics = Diagnostics.create();

        assertAll(
                () -> assertThrows(NullPointerException.class,
                        () -> TinyIr.lower(null, diagnostics, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> TinyIr.lower(List.of(), null, Cancellation.NONE)),
                () -> assertThrows(NullPointerException.class,
                        () -> TinyIr.lower(List.of(), diagnostics, null)));
    }

    @NotNull
    private static Lowering lower(@NotNull final String text) {
        final List<FunctionDecl> declarations = parse(text).value();
        final Diagnostics diagnostics = TinyCompiler.LANGUAGE.newDiagnostics();
        final Lowered lowered = TinyIr.lower(
                Objects.requireNonNullElse(declarations, List.of()), diagnostics, Cancellation.NONE);
        return new Lowering(lowered, diagnostics.finish());
    }

    @NotNull
    private static LanguageResult<List<FunctionDecl>> parse(@NotNull final String text) {
        return TinyCompiler.LANGUAGE.parseValue(
                SourceText.of("test.tiny", text), TinyParser::new, TinyParser::file);
    }

    @NotNull
    private static Cfg<Inst> body(@NotNull final Lowered lowered, @NotNull final String name) {
        for (final Map.Entry<Name, Cfg<Inst>> entry : lowered.bodies().entrySet()) {
            if (entry.getKey().text().equals(name)) {
                return entry.getValue();
            }
        }
        throw new AssertionError("missing lowered body: " + name);
    }

    @NotNull
    private static List<String> instructions(@NotNull final Cfg<Inst> cfg) {
        final List<String> result = new ArrayList<>();
        for (final var id : cfg.instructions(cfg.entry())) {
            result.add(switch (cfg.instruction(id)) {
                case Const constant -> "Const " + constant.value();
                case Arith arithmetic -> "Arith " + arithmetic.operator().display();
                case CallInst call -> "Call " + call.callee().text();
                case Ret _ -> "Ret";
            });
        }
        return List.copyOf(result);
    }

    private static void assertDiagnostic(@NotNull final DiagnosticList diagnostics, @NotNull final String expectedCode,
                                         final int start, final int length) {
        final Diagnostic diagnostic = diagnostics.all().stream()
                .filter(candidate -> code(candidate).equals(expectedCode))
                .findFirst()
                .orElseThrow();
        assertAll(
                () -> assertEquals(start, diagnostic.anchorSpan().start()),
                () -> assertEquals(start + length, diagnostic.anchorSpan().end()));
    }

    @NotNull
    private static String code(@NotNull final Diagnostic diagnostic) {
        final DiagnosticCode code = Objects.requireNonNull(diagnostic.code(), "diagnostic code");
        return code.id();
    }

    /**
     * Carries one finished semantic-lowering test result.
     *
     * @param lowered lowered function bodies
     * @param diagnostics finished diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Lowering(@NotNull Lowered lowered, @NotNull DiagnosticList diagnostics) {
    }
}

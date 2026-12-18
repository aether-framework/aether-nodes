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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Binary;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Call;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Expr;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.FunctionDecl;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Num;
import static de.splatgames.aether.nodes.examples.tiny.TinySyntax.Var;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies tiny value parsing, source spans, precedence and recovery values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TinyParserTest {

    @Test
    @DisplayName("area declarations retain literal names, parameter spans and multiplication")
    void parsesAreaDeclarations() {
        final LanguageResult<List<FunctionDecl>> result = parse("""
                fn area(w, h) { return w * h; }
                fn main() { return area(6, 7) + 1 - 1; }
                """);
        final List<FunctionDecl> declarations = result.valueOrThrow();
        final FunctionDecl area = declarations.getFirst();
        final Binary product = assertInstanceOf(Binary.class, area.result());
        final Var left = assertInstanceOf(Var.class, product.left());
        final Var right = assertInstanceOf(Var.class, product.right());

        assertAll(
                () -> assertFalse(result.hasErrors()),
                () -> assertEquals(List.of("area", "main"),
                        declarations.stream().map(function -> function.name().text()).toList()),
                () -> assertEquals(List.of("w", "h"),
                        area.parameters().stream().map(parameter -> parameter.name().text()).toList()),
                () -> assertEquals(8, area.parameters().get(0).span().start()),
                () -> assertEquals(9, area.parameters().get(0).span().end()),
                () -> assertEquals(11, area.parameters().get(1).span().start()),
                () -> assertEquals(12, area.parameters().get(1).span().end()),
                () -> assertEquals("`*`", product.operator().display()),
                () -> assertEquals("w", left.name().text()),
                () -> assertEquals("h", right.name().text()));
    }

    @Test
    @DisplayName("multiplication binds above left-associative addition and subtraction")
    void honorsPrecedenceAndAssociativity() {
        final Expr precedence = parse("fn main() { return 1 + 2 * 3 - 4; }")
                .valueOrThrow().getFirst().result();
        final Binary subtract = assertInstanceOf(Binary.class, precedence);
        final Binary addition = assertInstanceOf(Binary.class, subtract.left());
        final Binary product = assertInstanceOf(Binary.class, addition.right());
        final Expr associativity = parse("fn main() { return 1 - 2 - 3; }")
                .valueOrThrow().getFirst().result();
        final Binary outerSubtract = assertInstanceOf(Binary.class, associativity);

        assertAll(
                () -> assertEquals("`-`", subtract.operator().display()),
                () -> assertEquals("`+`", addition.operator().display()),
                () -> assertEquals("`*`", product.operator().display()),
                () -> assertEquals(1L, assertInstanceOf(Num.class, addition.left()).value()),
                () -> assertEquals(2L, assertInstanceOf(Num.class, product.left()).value()),
                () -> assertEquals(3L, assertInstanceOf(Num.class, product.right()).value()),
                () -> assertEquals(4L, assertInstanceOf(Num.class, subtract.right()).value()),
                () -> assertEquals("`-`", outerSubtract.operator().display()),
                () -> assertEquals("`-`", assertInstanceOf(Binary.class, outerSubtract.left()).operator().display()));
    }

    @Test
    @DisplayName("a missing operand reports AN0200 and receives an empty cursor span")
    void recoversMissingOperand() {
        final LanguageResult<List<FunctionDecl>> result = parse("fn main() { return 1 + ; }\n");
        final Binary addition = assertInstanceOf(
                Binary.class, result.value().getFirst().result());
        final Num recovered = assertInstanceOf(Num.class, addition.right());

        assertAll(
                () -> assertTrue(result.hasErrors()),
                () -> assertTrue(result.diagnostics().all().stream()
                        .anyMatch(diagnostic -> diagnostic.code().id().equals("AN0200"))),
                () -> assertEquals(0L, recovered.value()),
                () -> assertEquals(23, recovered.span().start()),
                () -> assertEquals(recovered.span().start(), recovered.span().end()));
    }

    @Test
    @DisplayName("a nameless function is omitted and a body without return retains no result")
    void recoversIncompleteFunctions() {
        final LanguageResult<List<FunctionDecl>> nameless = parse("fn (");
        final LanguageResult<List<FunctionDecl>> noReturn = parse("fn idle() { }");

        assertAll(
                () -> assertTrue(nameless.hasErrors()),
                () -> assertEquals(List.of(), nameless.value()),
                () -> assertTrue(noReturn.hasErrors()),
                () -> assertEquals(1, noReturn.value().size()),
                () -> assertNull(noReturn.value().getFirst().result()));
    }

    @Test
    @DisplayName("expression summaries do not recursively render their operands")
    void rendersBoundedExpressionSummaries() {
        final List<FunctionDecl> declarations = parse("""
                fn callee(x) { return x; }
                fn main() { return callee(1 + 2); }
                """).valueOrThrow();
        final Call call = assertInstanceOf(Call.class, declarations.get(1).result());
        final Binary binary = assertInstanceOf(Binary.class, call.arguments().getFirst());

        assertAll(
                () -> assertEquals("Call[callee /1 #0:46..59]", call.toString()),
                () -> assertEquals("Binary[`+` #0:53..58]", binary.toString()));
    }

    @Test
    @DisplayName("empty nested groups report an expected-expression error")
    void rejectsEmptyNestedGroups() {
        final LanguageResult<List<FunctionDecl>> result = parse("fn main() { return (()); }");

        assertAll(
                () -> assertTrue(result.hasErrors()),
                () -> assertEquals(List.of("AN0200"), result.diagnostics().all().stream()
                        .map(diagnostic -> diagnostic.code().id()).toList()));
    }

    @Test
    @DisplayName("a long wrapped expression remains valid without exhausting parser fuel")
    void parsesLongWrappedExpression() {
        final String text = "fn main() { return ((1" + "+1".repeat(200_000) + ") * 2); }";
        final LanguageResult<List<FunctionDecl>> result = parse(text);

        assertFalse(result.hasErrors(), () -> result.diagnostics().all().toString());
    }

    @Test
    @DisplayName("repeated malformed wrapper prefixes do not exhaust parser fuel")
    void recoversMalformedWrapperPrefixes() {
        final String text = "fn f() { return ((1; }\n".repeat(10_000);
        final LanguageResult<List<FunctionDecl>> result = parse(text);

        assertTrue(result.hasErrors());
        assertFalse(result.diagnostics().all().stream()
                .anyMatch(diagnostic -> diagnostic.code().id().equals("AN0291")));
    }

    @Test
    @DisplayName("a malformed number literal retains only the lexer diagnostic")
    void doesNotMisreportMalformedNumberAsOutOfRange() {
        final LanguageResult<List<FunctionDecl>> result = parse("fn main() { return 007 + 1e5; }");

        assertEquals(List.of("AN0104"), result.diagnostics().all().stream()
                .map(diagnostic -> diagnostic.code().id()).toList());
    }

    @NotNull
    private static LanguageResult<List<FunctionDecl>> parse(@NotNull final String text) {
        return TinyCompiler.LANGUAGE.parseValue(
                SourceText.of("test.tiny", text), TinyParser::new, TinyParser::file);
    }
}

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

package de.splatgames.aether.nodes.examples.signatures;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.nodes.parse.ParseResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the hand-written Java-like signature parser and its recovery contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SigParserTest {

    @Test
    @DisplayName("parses a method with scalar and array parameters")
    void parsesMethodSignature() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void foo(String s, int[] a)");

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertFalse(result.hasErrors()),
                () -> assertEquals("void foo(String s, int[] a)", result.value().toString()));
    }

    @Test
    @DisplayName("recovers a missing closing parenthesis as incomplete input")
    void recoversMissingClosingParenthesis() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void foo(String s, int[] a");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertEquals("void foo(String s, int[] a)", result.value().toString()),
                () -> assertEquals(1, result.diagnostics().size()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(26, diagnostic.anchorSpan().start()),
                () -> assertEquals(26, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected `)` or `,`, found end of input", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("fail-fast parsing renders a missing closer with its standalone source position")
    void failFastParseRendersDiagnostic() {
        final DiagnosticException failure = assertThrows(DiagnosticException.class,
                () -> SigParser.parse("void foo(String s, int[] a"));

        assertEquals("<signature>:1:27: error[AN0200]: expected `)` or `,`, found end of input",
                failure.getMessage());
    }

    @Test
    @DisplayName("empty input returns an incomplete recovered value with empty names")
    void recoversEmptyInput() {
        final ParseResult<MethodSig> result = SigParser.tryParse("");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertEquals(new MethodSig(new TypeRef("", List.of(), 0), "", List.of()), result.value()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals("expected identifier, found end of input", diagnostic.message().toPlainString()),
                () -> assertEquals(0, diagnostic.anchorSpan().start()),
                () -> assertEquals(0, diagnostic.anchorSpan().end()));
    }

    @Test
    @DisplayName("missing parameter separators report an error and retain both parameters")
    void recoversMissingParameterSeparator() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void foo(String s int a)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals("void foo(String s, int a)", result.value().toString()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(17, diagnostic.anchorSpan().start()),
                () -> assertEquals(17, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected `)` or `,`, found `int`", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("double separators report one unexpected-token diagnostic")
    void recoversDoubleSeparator() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void foo(String s,, int a)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals(1, result.diagnostics().size()),
                () -> assertEquals("AN0201", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(18, diagnostic.anchorSpan().start()),
                () -> assertEquals(19, diagnostic.anchorSpan().end()),
                () -> assertEquals("unexpected token in list", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("trailing input reports its exact range after preserving the method value")
    void reportsTrailingInput() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void foo(String s) extra");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals("void foo(String s)", result.value().toString()),
                () -> assertEquals("AN0203", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(19, diagnostic.anchorSpan().start()),
                () -> assertEquals(24, diagnostic.anchorSpan().end()),
                () -> assertEquals("unexpected `extra` after the end of the input",
                        diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("accepts trailing commas and empty generic argument lists")
    void acceptsPermissiveSeparatedLists() {
        final ParseResult<MethodSig> trailing = SigParser.tryParse("void foo(String s,)");
        final ParseResult<MethodSig> emptyArguments = SigParser.tryParse("void foo(List<> x)");

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, trailing.status()),
                () -> assertEquals("void foo(String s)", trailing.value().toString()),
                () -> assertEquals(InputStatus.COMPLETE, emptyArguments.status()),
                () -> assertEquals("void foo(List x)", emptyArguments.value().toString()));
    }

    @Test
    @DisplayName("parses qualified generic array types and dollar identifiers")
    void parsesQualifiedGenericTypes() {
        final ParseResult<MethodSig> result = SigParser.tryParse(
                "java.util.Map<String, List<Integer>>[][] get(Map<K, V> m, $x y)");
        final MethodSig value = Objects.requireNonNull(result.value());

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertEquals(new TypeRef("java.util.Map", List.of(
                        new TypeRef("String", List.of(), 0),
                        new TypeRef("List", List.of(new TypeRef("Integer", List.of(), 0)), 0)), 2),
                        value.returnType()),
                () -> assertEquals("Map<K, V> m", value.parameters().getFirst().toString()),
                () -> assertEquals("$x y", value.parameters().getLast().toString()));
    }

    @Test
    @DisplayName("reports a missing array bracket without discarding the parameter")
    void recoversMissingArrayBracket() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void foo(String s, int[ a)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(23, diagnostic.anchorSpan().start()),
                () -> assertEquals(23, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected `]`, found `a`", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("accepts CRLF after a complete signature")
    void acceptsTrailingCrLf() {
        final ParseResult<MethodSig> result = SigParser.tryParse("void f()\r\n");

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertFalse(result.hasErrors()),
                () -> assertEquals("void f()", result.value().toString()));
    }

    @Test
    @DisplayName("rejects null text in both parsing forms")
    void rejectsNullText() {
        assertAll(
                () -> assertEquals("text",
                        assertThrows(NullPointerException.class, () -> SigParser.tryParse(null)).getMessage()),
                () -> assertEquals("text",
                        assertThrows(NullPointerException.class, () -> SigParser.parse(null)).getMessage()));
    }

    @Test
    @DisplayName("accepts exactly the default generic nesting limit")
    void acceptsNestingAtTheLimit() {
        final ParseResult<MethodSig> result = SigParser.tryParse(nestedSignature(512, true));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertFalse(result.hasErrors()),
                () -> assertNotNull(result.value()));
    }

    @Test
    @DisplayName("reports one bounded diagnostic for a balanced over-deep group")
    void reportsOneDiagnosticBeyondNestingLimit() {
        final ParseResult<MethodSig> result = SigParser.tryParse(nestedSignature(600, true));
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals(1, result.diagnostics().size()),
                () -> assertEquals("AN0202", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(1032, diagnostic.anchorSpan().start()),
                () -> assertEquals(1296, diagnostic.anchorSpan().end()),
                () -> assertEquals("nesting too deep (limit 512)", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("reports one bounded diagnostic for an unclosed over-deep group")
    void reportsOneDiagnosticForUnclosedOverDeepGroup() {
        final ParseResult<MethodSig> result = SigParser.tryParse(nestedSignature(600, false));

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals(1, result.diagnostics().size()),
                () -> assertEquals("AN0202",
                        Objects.requireNonNull(result.diagnostics().getFirst().code()).id()));
    }

    /**
     * Builds a parameter type whose nesting can be closed or intentionally unterminated.
     *
     * @param levels number of generic groups
     * @param closed whether every group receives a closing angle bracket
     * @return one complete method-shaped parser input
     */
    @NotNull
    private static String nestedSignature(final int levels, final boolean closed) {
        return "void f(" + "A<".repeat(levels) + "B" + (closed ? ">".repeat(levels) : "") + " x)";
    }
}

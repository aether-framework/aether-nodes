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

import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the typed-combinator Java-like signature grammar.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SigGrammarTest {

    @Test
    @DisplayName("describes the named recursive grammar deterministically")
    void describesGrammar() {
        assertEquals("""
                root = type IDENT `(` [ type IDENT { `,` type IDENT } ] `)` ;
                type = IDENT { `.` IDENT } [ `<` [ type { `,` type } ] `>` ] { `[` `]` } ;""",
                SigGrammar.METHOD.describe());
    }

    @Test
    @DisplayName("parses a method with scalar and array parameters")
    void parsesMethodSignature() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(String s, int[] a)");

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, result.status()),
                () -> assertFalse(result.hasErrors()),
                () -> assertEquals("void foo(String s, int[] a)", result.value().toString()));
    }

    @Test
    @DisplayName("reports an incomplete missing closer without a root value")
    void reportsMissingClosingParenthesis() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(String s, int[] a");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertNull(result.value()),
                () -> assertEquals(1, result.diagnostics().size()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(26, diagnostic.anchorSpan().start()),
                () -> assertEquals(26, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected `,` or `)`, found end of input", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("fail-fast parsing renders the combinator expected-set order")
    void failFastParseRendersDiagnostic() {
        final DiagnosticException failure = assertThrows(DiagnosticException.class,
                () -> SigGrammar.parse("void foo(String s, int[] a"));

        assertEquals("<signature>:1:27: error[AN0200]: expected `,` or `)`, found end of input",
                failure.getMessage());
    }

    @Test
    @DisplayName("empty input is incomplete and has no root value")
    void reportsEmptyInput() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INCOMPLETE, result.status()),
                () -> assertNull(result.value()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals("expected identifier, found end of input", diagnostic.message().toPlainString()),
                () -> assertEquals(0, diagnostic.anchorSpan().start()),
                () -> assertEquals(0, diagnostic.anchorSpan().end()));
    }

    @Test
    @DisplayName("missing parameter separators report the combinator separator expectation")
    void reportsMissingParameterSeparator() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(String s int a)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertNull(result.value()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(17, diagnostic.anchorSpan().start()),
                () -> assertEquals(17, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected `,`, found `int`", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("double separators report a missing identifier at the second comma")
    void reportsDoubleSeparator() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(String s,, int a)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertNull(result.value()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(18, diagnostic.anchorSpan().start()),
                () -> assertEquals(18, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected identifier, found `,`", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("rejects a trailing parameter comma")
    void rejectsTrailingParameterComma() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(String s,)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertNull(result.value()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(18, diagnostic.anchorSpan().start()),
                () -> assertEquals(18, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected identifier, found `)`", diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("accepts empty generic arguments and qualified generic array types")
    void parsesGenericTypes() {
        final ParseResult<MethodSig> empty = SigGrammar.tryParse("void foo(List<> x)");
        final String text = "java.util.Map<String, List<Integer>>[][] get(Map<K, V> m, $x y)";
        final ParseResult<MethodSig> generic = SigGrammar.tryParse(text);

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, empty.status()),
                () -> assertEquals("void foo(List x)", empty.value().toString()),
                () -> assertEquals(InputStatus.COMPLETE, generic.status()),
                () -> assertEquals(SigParser.tryParse(text).value(), generic.value()));
    }

    @Test
    @DisplayName("retains a matched root when trailing input is diagnosed")
    void reportsTrailingInput() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(String s) extra");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals("void foo(String s)", result.value().toString()),
                () -> assertEquals("AN0203", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(19, diagnostic.anchorSpan().start()),
                () -> assertEquals(24, diagnostic.anchorSpan().end()));
    }

    @Test
    @DisplayName("reports every expected continuation inside an unclosed generic group")
    void reportsMalformedGenericArguments() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void foo(List<String s)");
        final Diagnostic diagnostic = result.diagnostics().getFirst();

        assertAll(
                () -> assertEquals(InputStatus.INVALID, result.status()),
                () -> assertEquals("AN0200", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(20, diagnostic.anchorSpan().start()),
                () -> assertEquals(20, diagnostic.anchorSpan().end()),
                () -> assertEquals("expected `.`, `<`, `[`, `,` or `>`, found `s`",
                        diagnostic.message().toPlainString()));
    }

    @Test
    @DisplayName("accepts CRLF after a complete signature")
    void acceptsTrailingCrLf() {
        final ParseResult<MethodSig> result = SigGrammar.tryParse("void f()\r\n");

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
                        assertThrows(NullPointerException.class, () -> SigGrammar.tryParse(null)).getMessage()),
                () -> assertEquals("text",
                        assertThrows(NullPointerException.class, () -> SigGrammar.parse(null)).getMessage()));
    }

    @Test
    @DisplayName("bounds recursive generic groups through between")
    void depthIsBoundedByBetween() {
        final ParseResult<MethodSig> atLimit = SigGrammar.tryParse(nestedSignature(511));
        final ParseResult<MethodSig> overLimit = SigGrammar.tryParse(nestedSignature(512));
        final Diagnostic diagnostic = overLimit.diagnostics().getFirst();
        final ParseResult<MethodSig> farOverLimit = SigGrammar.tryParse(nestedSignature(100_000));

        assertAll(
                () -> assertEquals(InputStatus.COMPLETE, atLimit.status()),
                () -> assertFalse(atLimit.hasErrors()),
                () -> assertNotNull(atLimit.value()),
                () -> assertEquals(InputStatus.INVALID, overLimit.status()),
                () -> assertEquals(1, overLimit.diagnostics().size()),
                () -> assertEquals("AN0202", Objects.requireNonNull(diagnostic.code()).id()),
                () -> assertEquals(1030, diagnostic.anchorSpan().start()),
                () -> assertEquals(1033, diagnostic.anchorSpan().end()),
                () -> assertEquals(1, farOverLimit.diagnostics().size()),
                () -> assertEquals("AN0202",
                        Objects.requireNonNull(farOverLimit.diagnostics().getFirst().code()).id()));
    }

    /**
     * Builds a method with one parameter whose type has the requested number of generic groups.
     *
     * @param levels number of generic groups
     * @return complete method-shaped parser input
     */
    @NotNull
    private static String nestedSignature(final int levels) {
        return "void f(" + "A<".repeat(levels) + "B" + ">".repeat(levels) + " x)";
    }
}

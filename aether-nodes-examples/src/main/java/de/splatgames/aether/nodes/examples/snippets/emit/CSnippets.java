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

package de.splatgames.aether.nodes.examples.snippets.emit;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.emit.CodeWriter;
import de.splatgames.aether.nodes.emit.c.CArithmetic;
import de.splatgames.aether.nodes.emit.c.CAtom;
import de.splatgames.aether.nodes.emit.c.CIntType;
import de.splatgames.aether.nodes.emit.c.CLineDirectives;
import de.splatgames.aether.nodes.emit.c.CLiterals;
import de.splatgames.aether.nodes.emit.c.CNames;
import de.splatgames.aether.nodes.emit.c.CPrelude;
import de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics;
import de.splatgames.aether.nodes.emit.literal.LiteralTarget;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import java.util.List;

/**
 * Supplies complete C emission examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private CSnippets() {
    }

    /**
     * Builds one complete C translation unit with line mapping and wrapping addition.
     *
     * @return the generated C source
     */
    @NotNull
    public static String cUnit() {
        // @formatter:off
        // @start region="cUnit"
        final CodeWriter c = CodeWriter.create();
        c.write(CPrelude.standard().text());
        c.line(CLineDirectives.directive(3, "main.pk"));
        c.line("int32_t " + CNames.mangle("total") + "(int32_t a, int32_t b) {").indent();
        c.line("return " + CArithmetic.wrappingAdd(
                CIntType.INT32, CAtom.variable("a"), CAtom.variable("b")) + ";");
        c.dedent().line("}");
        return c.toString();
        // @end
        // @formatter:on
    }

    /**
     * Emits wrapping addition, Java-like division and a masked shift.
     *
     * @return the three C declaration statements
     */
    @NotNull
    public static String cArithmetic() {
        // @formatter:off
        // @start region="cArithmetic"
        final CAtom a = CAtom.variable("a");
        final CAtom b = CAtom.variable("b");
        final CAtom count = CAtom.literal(CIntType.INT32, 33);
        return String.join("\n",
                "int32_t sum = " + CArithmetic.wrappingAdd(CIntType.INT32, a, b) + ";",
                "int32_t quotient = " + CArithmetic.divide(CIntType.INT32, a, b) + ";",
                "int32_t shifted = " + CArithmetic.shiftLeft(CIntType.INT32, a, count) + ";");
        // @end
        // @formatter:on
    }

    /**
     * Spells a UTF-8 string, signed minimum and exact binary64 constant.
     *
     * @return the three generated literal expressions
     */
    @NotNull
    public static String cLiterals() {
        // @formatter:off
        // @start region="cLiterals"
        return CLiterals.string("Hi \"you\"??/\n") + " "
                + CLiterals.integer(CIntType.INT32, Integer.MIN_VALUE) + " "
                + CLiterals.doubleLiteral(0.1);
        // @end
        // @formatter:on
    }

    /**
     * Converts an unrepresentable C value into an anchored diagnostic.
     *
     * @return the code and plain diagnostic headline
     */
    @NotNull
    public static String cUnrepresentable() {
        // @formatter:off
        // @start region="cUnrepresentable"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.pk", "print x"));
        final Span span = unit.span(6, 7);
        try {
            return CLiterals.string("\uD800");
        } catch (final IllegalArgumentException exception) {
            final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
                    LiteralTarget.C, "a lone surrogate", span);
            return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
        }
        // @end
        // @formatter:on
    }

    /**
     * Mangled and demangled representative guest names.
     *
     * @return five name-mapping outcomes, including one {@code null}
     */
    @NotNull
    public static List<String> cNames() {
        // @formatter:off
        // @start region="cNames"
        return Arrays.asList(
                CNames.mangle("main"),
                CNames.mangle("my_var"),
                CNames.mangle("größe"),
                CNames.demangle("an_my__var"),
                CNames.demangle("printf"));
        // @end
        // @formatter:on
    }
}

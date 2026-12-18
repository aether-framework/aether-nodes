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
import de.splatgames.aether.nodes.emit.literal.JavaImports;
import de.splatgames.aether.nodes.emit.literal.JavaLiterals;
import de.splatgames.aether.nodes.emit.literal.JavaNames;
import de.splatgames.aether.nodes.emit.literal.JsLiterals;
import de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics;
import de.splatgames.aether.nodes.emit.literal.LiteralTarget;
import de.splatgames.aether.nodes.emit.literal.LlvmIrLiterals;
import de.splatgames.aether.nodes.emit.literal.WatLiterals;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

import java.lang.constant.ClassDesc;
import java.util.List;

/**
 * Supplies complete literal-spelling examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiteralSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private LiteralSnippets() {
    }

    /**
     * Spells readable and ASCII-only Java strings.
     *
     * @return both generated literal tokens
     */
    @NotNull
    public static String javaStringLiteral() {
        // @formatter:off
        // @start region="javaStringLiteral"
        final String literal = JavaLiterals.string("Tab\there \"quoted\" \\ é ");
        final String ascii = JavaLiterals.string("é", true);
        return literal + " " + ascii;
        // @end
        // @formatter:on
    }

    /**
     * Escapes ordinary, reserved and malformed Java names injectively.
     *
     * @return representative generated identifiers
     */
    @NotNull
    public static List<String> javaIdentifiers() {
        // @formatter:off
        // @start region="javaIdentifiers"
        return List.of(
                JavaNames.identifier("count"),
                JavaNames.identifier("class"),
                JavaNames.identifier("2nd value"),
                JavaNames.identifier("a$b"));
        // @end
        // @formatter:on
    }

    /**
     * Selects short Java references while retaining qualified collision fallbacks.
     *
     * @return sorted declarations followed by selected references
     */
    @NotNull
    public static String javaImports() {
        // @formatter:off
        // @start region="javaImports"
        final JavaImports imports = JavaImports.forPackage("com.example.generated");
        imports.reserve("Packet");
        final String list = imports.reference(ClassDesc.of("java.util.List"));
        final String awtList = imports.reference(ClassDesc.of("java.awt.List"));
        final String entry = imports.reference(ClassDesc.of("java.util.Map"), List.of("Entry"));
        final String packet = imports.reference(ClassDesc.of("com.example.api.Packet"));
        final String text = imports.reference(ClassDesc.of("java.lang.String"));
        return String.join("\n", imports.declarations()) + "\n"
                + String.join(" ", list, awtList, entry, packet, text);
        // @end
        // @formatter:on
    }

    /**
     * Spells script-safe JavaScript values and a reserved identifier.
     *
     * @return the five generated expressions
     */
    @NotNull
    public static String jsLiterals() {
        // @formatter:off
        // @start region="jsLiterals"
        return JsLiterals.string("</script> ") + " "
                + JsLiterals.number(-0.0) + " "
                + JsLiterals.number(0.1) + " "
                + JsLiterals.bigInt(-5) + " "
                + JsLiterals.identifier("delete");
        // @end
        // @formatter:on
    }

    /**
     * Spells an LLVM byte string, quoted local name and exact binary32 constant.
     *
     * @return the three generated LLVM fragments
     */
    @NotNull
    public static String llvmCString() {
        // @formatter:off
        // @start region="llvmCString"
        final String greeting = "@greeting = private unnamed_addr constant "
                + LlvmIrLiterals.cString("Hi \"you\"\n", true);
        final String local = LlvmIrLiterals.identifier('%', "my var");
        final String value = LlvmIrLiterals.floatingHex(0.1f);
        return String.join("\n", greeting, local, value);
        // @end
        // @formatter:on
    }

    /**
     * Spells plain and quoted WebAssembly names, bytes and exact floating constants.
     *
     * @return the five generated WAT fragments
     */
    @NotNull
    public static String watLiterals() {
        // @formatter:off
        // @start region="watLiterals"
        return String.join(
                "\n",
                WatLiterals.identifier("counter"),
                WatLiterals.identifier("a b"),
                WatLiterals.string(new byte[] {0, 'h', 'i', (byte) 0xFF}),
                WatLiterals.f32(Float.floatToRawIntBits(1.5f)),
                WatLiterals.f64(0x7FF8000000000001L));
        // @end
        // @formatter:on
    }

    /**
     * Converts an unrepresentable LLVM value into an anchored diagnostic.
     *
     * @return the code and plain diagnostic headline
     */
    @NotNull
    public static String literalDiagnostic() {
        // @formatter:off
        // @start region="literalDiagnostic"
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("main.pk", "print x"));
        final Span span = unit.span(6, 7);
        try {
            return LlvmIrLiterals.cString("\uD800", true);
        } catch (final IllegalArgumentException exception) {
            final Diagnostic diagnostic = LiteralDiagnostics.unrepresentable(
                    LiteralTarget.LLVM_IR, "a lone surrogate", span);
            return diagnostic.code().id() + " " + diagnostic.message().toPlainString();
        }
        // @end
        // @formatter:on
    }
}

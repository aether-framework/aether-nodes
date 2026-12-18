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

/**
 * Emits ISO C11-or-later source expressions with defined integer, shift, division and bit-copy behaviour.
 *
 * <p>A translation unit starts with one {@link de.splatgames.aether.nodes.emit.c.CPrelude}; every expression or literal
 * that names a helper or standard macro appears after it. Output is portable across supported gcc and clang modes
 * {@code c11}, {@code gnu17}, {@code c2x} and {@code c23} when the prelude's compile-time assertions pass. Toolchain
 * flags {@code -fwrapv -fno-strict-aliasing -fno-delete-null-pointer-checks} remain useful defence in depth but are not
 * required for the emitted helper expressions to have defined behaviour.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=cUnit :
 * final CodeWriter c = CodeWriter.create();
 * c.write(CPrelude.standard().text());
 * c.line(CLineDirectives.directive(3, "main.pk"));
 * c.line("int32_t " + CNames.mangle("total") + "(int32_t a, int32_t b) {").indent();
 * c.line("return " + CArithmetic.wrappingAdd(
 *         CIntType.INT32, CAtom.variable("a"), CAtom.variable("b")) + ";");
 * c.dedent().line("}");
 * return c.toString();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Operands passed to arithmetic helpers are side-effect-free atoms because a defined-behaviour expression may use
 * an operand more than once. A backend evaluates effectful guest subexpressions into temporaries in guest order, then
 * supplies those temporary names to the helpers. {@link de.splatgames.aether.nodes.emit.CodeWriter} adds indentation,
 * source regions and normalized line endings around the generated fragments.
 *
 * <p>String and line-directive names use strict UTF-8. A backend converts a lone-surrogate contract failure to
 * {@code AN0700} with
 * {@link de.splatgames.aether.nodes.emit.literal.LiteralDiagnostics#unrepresentable} at the guest span. Linear walks
 * over caller-held strings have explicit output limits and need no cancellation token. All types in the package are
 * immutable or stateless and thread-safe.
 */
package de.splatgames.aether.nodes.emit.c;

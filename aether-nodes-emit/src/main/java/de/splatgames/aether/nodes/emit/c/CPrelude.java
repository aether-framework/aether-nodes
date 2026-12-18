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

package de.splatgames.aether.nodes.emit.c;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;
import java.util.Set;

/**
 * Supplies includes, target assertions and inline helpers required by generated C fragments.
 *
 * <h2>Usage</h2>
 * One prelude appears before every other C helper output in each translation unit:
 *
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
 * <h2>Target requirements</h2>
 * The emitted compile-time assertions require 8-bit bytes, 32-bit {@code int}, two's-complement integers, wrapping
 * out-of-range conversion to exact-width signed types, and IEEE 754 binary32/binary64 floating formats. An optional
 * pointer-width assertion accepts only 32 or 64 bits. Every helper is {@code static inline}, carries no external
 * symbol, and is marked unused on gcc-compatible compilers so a prelude pasted into a source file remains warning-free.
 *
 * <h2>Traps</h2>
 * The standard configuration calls {@code abort()} for division by zero and checked-arithmetic overflow. A custom trap
 * function is declared as {@code void name(void);} and must not return. If it does return, the helper returns zero so
 * generated C still has defined behaviour. The standard {@code abort()} terminates by {@code SIGABRT} on POSIX hosts.
 *
 * <p>Instances are immutable and thread-safe. Equal configurations produce byte-identical ASCII text with LF endings
 * and one final LF.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CArithmetic
 * @see CLiterals
 */
public final class CPrelude {

    /**
     * Names of helper parameters and locals that would hide a custom trap function.
     */
    @NotNull
    private static final Set<String> HELPER_LOCAL_NAMES = Set.of("a", "b", "r", "s", "v", "bits");

    /**
     * Shared standard prelude using {@code abort()} and no pointer-width assertion.
     */
    @NotNull
    private static final CPrelude STANDARD = new CPrelude(null, 0);

    /**
     * Custom trap function, or {@code null} for {@code abort()}.
     */
    @Nullable
    private final String trapFunction;

    /**
     * Required pointer width, or zero when no pointer-width assertion is emitted.
     */
    private final int pointerWidth;

    /**
     * Fully generated immutable prelude text.
     */
    @NotNull
    private final String text;

    /**
     * Creates and eagerly renders one validated prelude configuration.
     *
     * @param trapFunction the custom trap function, or {@code null} for {@code abort()}
     * @param pointerWidth 0, 32 or 64
     */
    private CPrelude(@Nullable final String trapFunction, final int pointerWidth) {
        this.trapFunction = trapFunction;
        this.pointerWidth = pointerWidth;
        this.text = render(trapFunction, pointerWidth);
    }

    /**
     * Returns the shared prelude that calls {@code abort()} and does not constrain pointer width.
     *
     * @return the shared immutable standard prelude
     */
    @NotNull
    @Contract(pure = true)
    public static CPrelude standard() {
        return STANDARD;
    }

    /**
     * Returns a copy whose arithmetic traps call a named external function.
     *
     * <p>The prelude declares {@code void functionName(void);}. The function must not return; if it does, the affected
     * helper returns zero. The name must be a non-reserved C identifier and must not hide a local identifier in a
     * prelude helper. {@link CNames#isReserved(String)} deliberately does not reject every C library identifier, so
     * callers also avoid names declared by the headers in their translation unit.
     *
     * @param functionName the available, non-reserved C function identifier
     * @return a new immutable prelude with the selected trap function
     * @throws NullPointerException if {@code functionName} is {@code null}
     * @throws IllegalArgumentException if {@code functionName} is invalid, reserved or helper-local
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CPrelude withTrapFunction(@NotNull final String functionName) {
        Objects.requireNonNull(functionName, "functionName");
        if (!CNames.isValidIdentifier(functionName) || CNames.isReserved(functionName)
                || HELPER_LOCAL_NAMES.contains(functionName)) {
            throw new IllegalArgumentException(functionName + " is not an available C trap function identifier");
        }
        return new CPrelude(functionName, this.pointerWidth);
    }

    /**
     * Returns a copy that rejects C targets whose pointer width differs from the selected value.
     *
     * @param bits the required pointer width, exactly 32 or 64
     * @return a new immutable prelude with the pointer assertion
     * @throws IllegalArgumentException if {@code bits} is neither 32 nor 64
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public CPrelude withPointerWidth(@Range(from = 32, to = 64) final int bits) {
        if (bits != 32 && bits != 64) {
            throw new IllegalArgumentException("pointer width must be 32 or 64, got " + bits);
        }
        return new CPrelude(this.trapFunction, bits);
    }

    /**
     * Returns the configured custom trap function.
     *
     * @return the function identifier, or {@code null} when helpers call {@code abort()}
     */
    @Nullable
    @Contract(pure = true)
    public String trapFunction() {
        return this.trapFunction;
    }

    /**
     * Returns the required pointer width.
     *
     * @return 32 or 64, or {@code 0} when pointer width is not asserted
     */
    @Contract(pure = true)
    public int pointerWidth() {
        return this.pointerWidth;
    }

    /**
     * Returns the complete C prelude with LF line endings and one final LF.
     *
     * @return deterministic ASCII C source to include once at the start of a translation unit
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Compares trap-function and pointer-width configuration.
     *
     * @param other the candidate value
     * @return whether both configurations are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || other instanceof CPrelude prelude
                && this.pointerWidth == prelude.pointerWidth
                && Objects.equals(this.trapFunction, prelude.trapFunction);
    }

    /**
     * Returns the stable configuration hash.
     *
     * @return a hash of trap function and pointer width
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.trapFunction, this.pointerWidth);
    }

    /**
     * Returns a bounded configuration summary without embedding the generated prelude.
     *
     * @return the trap and pointer-width selections
     */
    @NotNull
    @Override
    public String toString() {
        return "CPrelude[trap=" + (this.trapFunction == null ? "abort" : this.trapFunction)
                + ", pointerWidth=" + (this.pointerWidth == 0 ? "none" : this.pointerWidth) + "]";
    }

    /**
     * Renders the fixed header, optional assertions and all typed arithmetic helpers.
     *
     * @param trapFunction the custom trap function, or {@code null} for {@code abort()}
     * @param pointerWidth 0, 32 or 64
     * @return deterministic prelude text ending in LF
     */
    @NotNull
    private static String render(@Nullable final String trapFunction, final int pointerWidth) {
        final StringBuilder out = new StringBuilder(10_000);
        out.append("/* Aether Nodes C prelude: fixed-width integers and defined-behaviour helpers. */\n")
                .append("#include <float.h>\n")
                .append("#include <limits.h>\n")
                .append("#include <math.h>\n")
                .append("#include <stdint.h>\n")
                .append("#include <stdlib.h>\n")
                .append("#include <string.h>\n")
                .append("#if defined(__GNUC__)\n")
                .append("#define AN_UNUSED __attribute__((unused))\n")
                .append("#else\n")
                .append("#define AN_UNUSED\n")
                .append("#endif\n")
                .append("_Static_assert(CHAR_BIT == 8, \"an prelude: char must have 8 bits\");\n")
                .append("_Static_assert(sizeof(int) == 4, \"an prelude: int must have 32 bits\");\n")
                .append("_Static_assert((-1 & 3) == 3, \"an prelude: int must use two's complement\");\n")
                .append("_Static_assert((int8_t)UINT8_MAX == -1, ")
                .append("\"an prelude: conversion to int8_t must wrap\");\n")
                .append("_Static_assert((int16_t)UINT16_MAX == -1, ")
                .append("\"an prelude: conversion to int16_t must wrap\");\n")
                .append("_Static_assert((int32_t)UINT32_MAX == -1, ")
                .append("\"an prelude: conversion to int32_t must wrap\");\n")
                .append("_Static_assert((int64_t)UINT64_MAX == -1, ")
                .append("\"an prelude: conversion to int64_t must wrap\");\n")
                .append("_Static_assert(FLT_RADIX == 2, \"an prelude: floating types must be binary\");\n")
                .append("_Static_assert(FLT_MANT_DIG == 24, ")
                .append("\"an prelude: float must be IEEE 754 binary32\");\n")
                .append("_Static_assert(DBL_MANT_DIG == 53, ")
                .append("\"an prelude: double must be IEEE 754 binary64\");\n");
        if (pointerWidth != 0) {
            out.append("_Static_assert(sizeof(void *) * CHAR_BIT == ").append(pointerWidth)
                    .append(", \"an prelude: pointers must have ").append(pointerWidth).append(" bits\");\n");
        }
        if (trapFunction != null) {
            out.append("void ").append(trapFunction).append("(void);\n");
        }
        out.append("static inline AN_UNUSED int32_t an_sar_i32(int32_t v, uint32_t s) ")
                .append("{ return v < 0 ? ~(~v >> s) : v >> s; }\n")
                .append("static inline AN_UNUSED int64_t an_sar_i64(int64_t v, uint32_t s) ")
                .append("{ return v < 0 ? ~(~v >> s) : v >> s; }\n")
                .append("static inline AN_UNUSED float an_f32_from_bits(uint32_t bits) ")
                .append("{ float v; memcpy(&v, &bits, sizeof v); return v; }\n")
                .append("static inline AN_UNUSED double an_f64_from_bits(uint64_t bits) ")
                .append("{ double v; memcpy(&v, &bits, sizeof v); return v; }\n");
        final String trap = "{ " + (trapFunction == null ? "abort" : trapFunction) + "(); return 0; }";
        for (final CIntType type : CIntType.values()) {
            appendTypedHelpers(out, type, trap);
        }
        return out.toString();
    }

    /**
     * Appends the six division and checked-arithmetic helpers for one exact-width type.
     *
     * @param out the prelude destination
     * @param type the exact-width type
     * @param trap the complete compound trap statement
     */
    private static void appendTypedHelpers(@NotNull final StringBuilder out, @NotNull final CIntType type,
                                           @NotNull final String trap) {
        final String cType = type.spelling();
        final String suffix = type.suffix();
        final String minimum = type.minimumMacro();
        final String maximum = type.maximumMacro();
        appendHelperStart(out, cType, "div", suffix);
        out.append("if (b == 0) ").append(trap).append(' ');
        if (type.signed()) {
            out.append("if (a == ").append(minimum).append(" && b == -1) { return a; } ");
        }
        out.append("return (").append(cType).append(")(a / b); }\n");

        appendHelperStart(out, cType, "rem", suffix);
        out.append("if (b == 0) ").append(trap).append(' ');
        if (type.signed()) {
            out.append("if (b == -1) { return 0; } ");
        }
        out.append("return (").append(cType).append(")(a % b); }\n");

        appendHelperStart(out, cType, "div_checked", suffix);
        if (type.signed()) {
            out.append("if (b == 0 || (a == ").append(minimum).append(" && b == -1)) ");
        } else {
            out.append("if (b == 0) ");
        }
        out.append(trap).append(" return (").append(cType).append(")(a / b); }\n");

        appendHelperStart(out, cType, "add_checked", suffix);
        if (type.signed()) {
            out.append("if ((b > 0 && a > ").append(maximum).append(" - b) || (b < 0 && a < ")
                    .append(minimum).append(" - b)) ");
        } else {
            out.append("if (a > ").append(maximum).append(" - b) ");
        }
        out.append(trap).append(" return (").append(cType).append(")(a + b); }\n");

        appendHelperStart(out, cType, "sub_checked", suffix);
        if (type.signed()) {
            out.append("if ((b < 0 && a > ").append(maximum).append(" + b) || (b > 0 && a < ")
                    .append(minimum).append(" + b)) ");
        } else {
            out.append("if (a < b) ");
        }
        out.append(trap).append(" return (").append(cType).append(")(a - b); }\n");

        appendHelperStart(out, cType, "mul_checked", suffix);
        appendMultiplyBody(out, type, trap);
    }

    /**
     * Appends the common declaration prefix of one typed helper.
     *
     * @param out the prelude destination
     * @param cType the exact-width C type
     * @param operation the helper operation segment
     * @param suffix the helper width suffix
     */
    private static void appendHelperStart(@NotNull final StringBuilder out, @NotNull final String cType,
                                          @NotNull final String operation, @NotNull final String suffix) {
        out.append("static inline AN_UNUSED ").append(cType).append(" an_").append(operation).append('_')
                .append(suffix).append('(').append(cType).append(" a, ").append(cType).append(" b) { ");
    }

    /**
     * Appends an overflow-free checked multiplication body specialized by signedness and width.
     *
     * @param out the prelude destination
     * @param type the exact-width type
     * @param trap the complete compound trap statement
     */
    private static void appendMultiplyBody(@NotNull final StringBuilder out, @NotNull final CIntType type,
                                           @NotNull final String trap) {
        final String cType = type.spelling();
        if (type.bits() < 64) {
            final String wide = type.signed() ? "int64_t" : "uint64_t";
            out.append(wide).append(" r = (").append(wide).append(")a * (").append(wide).append(")b; if (");
            if (type.signed()) {
                out.append("r < ").append(type.minimumMacro()).append(" || r > ").append(type.maximumMacro());
            } else {
                out.append("r > ").append(type.maximumMacro());
            }
            out.append(") ").append(trap).append(" return (").append(cType).append(")r; }\n");
        } else if (type.signed()) {
            out.append("if (a > 0 ? (b > 0 ? a > INT64_MAX / b : b < INT64_MIN / a) ")
                    .append(": (b > 0 ? a < INT64_MIN / b : (a != 0 && b < INT64_MAX / a))) ")
                    .append(trap).append(" return a * b; }\n");
        } else {
            out.append("if (b != 0 && a > UINT64_MAX / b) ").append(trap)
                    .append(" return a * b; }\n");
        }
    }
}

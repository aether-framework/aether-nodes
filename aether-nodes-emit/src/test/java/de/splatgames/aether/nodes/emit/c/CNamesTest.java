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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies portable identifier validation and injective C name mapping.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CNamesTest {

    /**
     * Complete frozen keyword set accepted by the reservation contract.
     */
    @NotNull
    private static final Set<String> KEYWORDS = Set.of(
            "auto", "break", "case", "char", "const", "continue", "default", "do", "double", "else", "enum",
            "extern", "float", "for", "goto", "if", "inline", "int", "long", "register", "restrict", "return",
            "short", "signed", "sizeof", "static", "struct", "switch", "typedef", "union", "unsigned", "void",
            "volatile", "while", "alignas", "alignof", "bool", "constexpr", "false", "nullptr", "static_assert",
            "thread_local", "true", "typeof", "typeof_unqual", "asm");

    /**
     * Complete library-name set directly emitted by the package.
     */
    @NotNull
    private static final Set<String> LIBRARY_NAMES = Set.of(
            "abort", "memcpy", "NAN", "INFINITY", "CHAR_BIT", "FLT_RADIX", "FLT_MANT_DIG", "DBL_MANT_DIG",
            "int8_t", "int16_t", "int32_t", "int64_t", "uint8_t", "uint16_t", "uint32_t", "uint64_t",
            "INT8_MIN", "INT16_MIN", "INT32_MIN", "INT64_MIN", "INT8_MAX", "INT16_MAX", "INT32_MAX", "INT64_MAX",
            "UINT8_MAX", "UINT16_MAX", "UINT32_MAX", "UINT64_MAX", "INT64_C", "UINT32_C", "UINT64_C");

    @Test
    @DisplayName("portable identifiers use the deliberately narrow ASCII grammar")
    void validatesIdentifiers() {
        assertAll(
                () -> assertThat(CNames.isValidIdentifier("x")).isTrue(),
                () -> assertThat(CNames.isValidIdentifier("_x0")).isTrue(),
                () -> assertThat(CNames.isValidIdentifier("an_main")).isTrue(),
                () -> assertThat(CNames.isValidIdentifier("")).isFalse(),
                () -> assertThat(CNames.isValidIdentifier("2x")).isFalse(),
                () -> assertThat(CNames.isValidIdentifier("a-b")).isFalse(),
                () -> assertThat(CNames.isValidIdentifier("é")).isFalse());
    }

    @Test
    @DisplayName("all C11, C23 and extension keywords are reserved")
    void reservesKeywords() {
        assertThat(KEYWORDS).allMatch(CNames::isReserved);
    }

    @Test
    @DisplayName("all library names directly used by generated output are reserved")
    void reservesEmittedLibraryNames() {
        assertThat(LIBRARY_NAMES).hasSize(31).allMatch(CNames::isReserved);
    }

    @Test
    @DisplayName("reserved namespaces distinguish canonical mangled names from prelude helpers")
    void classifiesReservedNamespaces() {
        assertAll(
                () -> assertThat(CNames.isReserved("_x")).isTrue(),
                () -> assertThat(CNames.isReserved("__y")).isTrue(),
                () -> assertThat(CNames.isReserved("AN_UNUSED")).isTrue(),
                () -> assertThat(CNames.isReserved("an_div_i32")).isTrue(),
                () -> assertThat(CNames.isReserved("an_sar_i32")).isTrue(),
                () -> assertThat(CNames.isReserved("an_x_")).isTrue(),
                () -> assertThat(CNames.isReserved("an_main")).isFalse(),
                () -> assertThat(CNames.isReserved("an_")).isFalse(),
                () -> assertThat(CNames.isReserved("main")).isFalse(),
                () -> assertThat(CNames.isReserved("printf")).isFalse(),
                () -> assertThat(CNames.isReserved("fortran")).isFalse());
    }

    @Test
    @DisplayName("mangling escapes underscores and Unicode code points canonically")
    void manglesGuestNames() {
        assertAll(
                () -> assertThat(CNames.mangle("main")).isEqualTo("an_main"),
                () -> assertThat(CNames.mangle("my_var")).isEqualTo("an_my__var"),
                () -> assertThat(CNames.mangle("")).isEqualTo("an_"),
                () -> assertThat(CNames.mangle("größe")).isEqualTo("an_gr_uF6__uDF_e"),
                () -> assertThat(CNames.mangle("a-b")).isEqualTo("an_a_u2D_b"),
                () -> assertThat(CNames.mangle("_u41_")).isEqualTo("an___u41__"),
                () -> assertThat(CNames.mangle("😀")).isEqualTo("an__u1F600_"),
                () -> assertThat(CNames.mangle("\uD800")).isEqualTo("an__uD800_"),
                () -> assertThat(CNames.mangle("2x")).isEqualTo("an_2x"));
    }

    @Test
    @DisplayName("demangling accepts exactly canonical outputs")
    void demanglesCanonicalNames() {
        assertAll(
                () -> assertThat(CNames.demangle("an___u41__")).isEqualTo("_u41_"),
                () -> assertThat(CNames.demangle("an_")).isEqualTo(""),
                () -> assertThat(CNames.demangle("an__u0041_")).isNull(),
                () -> assertThat(CNames.demangle("an__ua_")).isNull(),
                () -> assertThat(CNames.demangle("an__uD83D__uDE00_")).isNull(),
                () -> assertThat(CNames.demangle("an__u110000_")).isNull(),
                () -> assertThat(CNames.demangle("an")).isNull(),
                () -> assertThat(CNames.demangle("an_a_")).isNull());
    }

    @Test
    @DisplayName("seeded arbitrary names round-trip injectively through the mangling image")
    void roundTripsAndRemainsInjective() {
        final SplittableRandom random = new SplittableRandom(0xE4);
        final Map<String, String> images = new HashMap<>();
        for (int sample = 0; sample < 10_000; sample++) {
            final String guest = randomName(random);
            final String identifier = CNames.mangle(guest);
            final String previous = images.putIfAbsent(identifier, guest);
            assertAll(
                    () -> assertThat(CNames.isValidIdentifier(identifier)).isTrue(),
                    () -> assertThat(CNames.isReserved(identifier)).isFalse(),
                    () -> assertThat(CNames.demangle(identifier)).isEqualTo(guest),
                    () -> assertThat(previous).isIn(guest, null));
        }
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNulls() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> CNames.isValidIdentifier(null))
                        .withMessage("identifier"),
                () -> assertThatNullPointerException().isThrownBy(() -> CNames.isReserved(null))
                        .withMessage("identifier"),
                () -> assertThatNullPointerException().isThrownBy(() -> CNames.mangle(null))
                        .withMessage("guestName"),
                () -> assertThatNullPointerException().isThrownBy(() -> CNames.demangle(null))
                        .withMessage("identifier"));
    }

    /**
     * Builds a short deterministic string biased toward escape grammar boundaries and malformed UTF-16.
     *
     * @param random the seeded random source
     * @return an arbitrary Java string
     */
    @NotNull
    private static String randomName(@NotNull final SplittableRandom random) {
        final StringBuilder result = new StringBuilder();
        final int length = random.nextInt(13);
        for (int index = 0; index < length; index++) {
            switch (random.nextInt(14)) {
                case 0, 1 -> result.append('_');
                case 2 -> result.append('u');
                case 3 -> result.append((char) ('0' + random.nextInt(10)));
                case 4 -> result.append((char) ('A' + random.nextInt(6)));
                case 5 -> result.append((char) ('a' + random.nextInt(26)));
                case 6 -> result.append('$');
                case 7 -> result.append(' ');
                case 8 -> result.append('é');
                case 9 -> result.append('\uD800');
                case 10 -> result.append('\uDC00');
                case 11 -> result.appendCodePoint(0x1F600 + random.nextInt(16));
                case 12 -> result.append('-');
                default -> result.append((char) random.nextInt(0x80, 0x800));
            }
        }
        return result.toString();
    }
}

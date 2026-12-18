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

package de.splatgames.aether.nodes.jvm.desc;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ConstantDescs;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validation and parsing of Java type spellings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmTypesTest {

    @Test
    @DisplayName("primitive maps exactly the nine Java primitive keywords")
    void mapsPrimitiveKeywords() {
        assertAll(
                () -> assertThat(JvmTypes.primitive("boolean")).isEqualTo(ConstantDescs.CD_boolean),
                () -> assertThat(JvmTypes.primitive("byte")).isEqualTo(ConstantDescs.CD_byte),
                () -> assertThat(JvmTypes.primitive("char")).isEqualTo(ConstantDescs.CD_char),
                () -> assertThat(JvmTypes.primitive("short")).isEqualTo(ConstantDescs.CD_short),
                () -> assertThat(JvmTypes.primitive("int")).isEqualTo(ConstantDescs.CD_int),
                () -> assertThat(JvmTypes.primitive("long")).isEqualTo(ConstantDescs.CD_long),
                () -> assertThat(JvmTypes.primitive("float")).isEqualTo(ConstantDescs.CD_float),
                () -> assertThat(JvmTypes.primitive("double")).isEqualTo(ConstantDescs.CD_double),
                () -> assertThat(JvmTypes.primitive("void")).isEqualTo(ConstantDescs.CD_void),
                () -> assertThat(JvmTypes.primitive("Int")).isNull(),
                () -> assertThat(JvmTypes.primitive(" int")).isNull(),
                () -> assertThat(JvmTypes.primitive("")).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmTypes.primitive(null))
                        .withMessage("keyword"));
    }

    @Test
    @DisplayName("binary-name validation rejects primitive, malformed and oversized names")
    void validatesBinaryNames() {
        final String maximumAsciiName = "a".repeat(65_535);
        final String oversizedAsciiName = "a".repeat(65_536);
        final String maximumThreeByteName = "漢".repeat(21_845);
        final String oversizedThreeByteName = "漢".repeat(21_846);

        assertAll(
                () -> assertThat(JvmTypes.isValidBinaryName("java.util.Map$Entry")).isTrue(),
                () -> assertThat(JvmTypes.isValidBinaryName("var.record")).isTrue(),
                () -> assertThat(JvmTypes.isValidBinaryName(maximumAsciiName)).isTrue(),
                () -> assertThat(JvmTypes.isValidBinaryName(oversizedAsciiName)).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName(maximumThreeByteName)).isTrue(),
                () -> assertThat(JvmTypes.isValidBinaryName(oversizedThreeByteName)).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("void")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("int")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("a..b")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("a b")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("List<String>")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("java/lang/String")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("_")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("a.\uD800")).isFalse(),
                () -> assertThat(JvmTypes.isValidBinaryName("a.\u0000")).isFalse(),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmTypes.isValidBinaryName(null))
                        .withMessage("binaryName"));
    }

    @Test
    @DisplayName("classType creates only validated nominal descriptors")
    void createsClassTypes() {
        assertThat(JvmTypes.classType("java.util.Map$Entry").descriptorString())
                .isEqualTo("Ljava/util/Map$Entry;");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("void"))
                        .withMessageContaining("primitive type"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("int"))
                        .withMessageContaining("primitive type"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("a..b"))
                        .withMessageContaining("segment 2").withMessageContaining("empty"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("a b"))
                        .withMessageContaining("segment 1").withMessageContaining("invalid identifier"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("List<String>")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("java/lang/String")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("_")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.classType("a.\uD800")),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmTypes.classType(null))
                        .withMessage("binaryName"));
    }

    @Test
    @DisplayName("parse accepts exact primitive, class and array spellings")
    void parsesTypeSpellings() {
        final String maximumRank = "[".repeat(255) + "I";

        assertAll(
                () -> assertThat(JvmTypes.parse("int").descriptorString()).isEqualTo("I"),
                () -> assertThat(JvmTypes.parse("void").descriptorString()).isEqualTo("V"),
                () -> assertThat(JvmTypes.parse("int[][]").descriptorString()).isEqualTo("[[I"),
                () -> assertThat(JvmTypes.parse("java.util.Map$Entry[][]").descriptorString())
                        .isEqualTo("[[Ljava/util/Map$Entry;"),
                () -> assertThat(JvmTypes.parse("int" + "[]".repeat(255)).descriptorString())
                        .isEqualTo(maximumRank));
    }

    @Test
    @DisplayName("parse rejects inexact, void-array and over-rank spellings")
    void rejectsInvalidTypeSpellings() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.parse("void[]"))
                        .withMessage("void cannot be an array component"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.parse("int[")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.parse("int []")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.parse(" int")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.parse("int...")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JvmTypes.parse("List<String>")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmTypes.parse("int" + "[]".repeat(256)))
                        .withMessageContaining("array dimensions exceed 255"),
                () -> assertThatIllegalArgumentException().isThrownBy(
                                () -> JvmTypes.parse("a".repeat(65_534)))
                        .withMessageContaining("type descriptor is longer than 65535"),
                () -> assertThatNullPointerException().isThrownBy(() -> JvmTypes.parse(null))
                        .withMessage("javaTypeSpelling"));
    }
}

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

package de.splatgames.aether.nodes.kit.jvmsig.model;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ConstantDescs;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies primitive metadata and exact keyword lookup.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PrimitiveTypeTest {

    @Test
    @DisplayName("primitive constants and all metadata stay fixed")
    void primitiveConstantsAndMetadataStayFixed() {
        assertAll(
                () -> assertThat(PrimitiveType.values()).containsExactly(
                        PrimitiveType.BOOLEAN,
                        PrimitiveType.BYTE,
                        PrimitiveType.CHAR,
                        PrimitiveType.SHORT,
                        PrimitiveType.INT,
                        PrimitiveType.LONG,
                        PrimitiveType.FLOAT,
                        PrimitiveType.DOUBLE,
                        PrimitiveType.VOID),
                () -> assertThat(Arrays.stream(PrimitiveType.values()).map(PrimitiveType::keyword))
                        .containsExactly("boolean", "byte", "char", "short", "int", "long", "float", "double", "void"),
                () -> assertThat(Arrays.stream(PrimitiveType.values()).map(PrimitiveType::descriptorString))
                        .containsExactly("Z", "B", "C", "S", "I", "J", "F", "D", "V"),
                () -> assertThat(Arrays.stream(PrimitiveType.values()).map(PrimitiveType::signatureString))
                        .containsExactly("Z", "B", "C", "S", "I", "J", "F", "D", "V"),
                () -> assertThat(Arrays.stream(PrimitiveType.values()).mapToInt(PrimitiveType::slots))
                        .containsExactly(1, 1, 1, 1, 1, 2, 1, 2, 0),
                () -> assertThat(Arrays.stream(PrimitiveType.values()).map(PrimitiveType::erasure))
                        .containsExactly(
                                ConstantDescs.CD_boolean,
                                ConstantDescs.CD_byte,
                                ConstantDescs.CD_char,
                                ConstantDescs.CD_short,
                                ConstantDescs.CD_int,
                                ConstantDescs.CD_long,
                                ConstantDescs.CD_float,
                                ConstantDescs.CD_double,
                                ConstantDescs.CD_void),
                () -> assertThat(Arrays.stream(PrimitiveType.values()).map(PrimitiveType::isGeneric))
                        .containsOnly(false));
    }

    @Test
    @DisplayName("exact primitive keywords resolve and near misses do not")
    void exactPrimitiveKeywordsResolveAndNearMissesDoNot() {
        assertAll(
                () -> assertThat(PrimitiveType.findByKeyword("boolean")).isSameAs(PrimitiveType.BOOLEAN),
                () -> assertThat(PrimitiveType.findByKeyword("byte")).isSameAs(PrimitiveType.BYTE),
                () -> assertThat(PrimitiveType.findByKeyword("char")).isSameAs(PrimitiveType.CHAR),
                () -> assertThat(PrimitiveType.findByKeyword("short")).isSameAs(PrimitiveType.SHORT),
                () -> assertThat(PrimitiveType.findByKeyword("int")).isSameAs(PrimitiveType.INT),
                () -> assertThat(PrimitiveType.findByKeyword("long")).isSameAs(PrimitiveType.LONG),
                () -> assertThat(PrimitiveType.findByKeyword("float")).isSameAs(PrimitiveType.FLOAT),
                () -> assertThat(PrimitiveType.findByKeyword("double")).isSameAs(PrimitiveType.DOUBLE),
                () -> assertThat(PrimitiveType.findByKeyword("void")).isSameAs(PrimitiveType.VOID),
                () -> assertThat(PrimitiveType.findByKeyword("Int")).isNull(),
                () -> assertThat(PrimitiveType.findByKeyword(" int")).isNull(),
                () -> assertThat(PrimitiveType.findByKeyword("var")).isNull(),
                () -> assertThat(PrimitiveType.findByKeyword("")).isNull());
    }

    @Test
    @DisplayName("keyword lookup rejects null with the parameter name")
    void keywordLookupRejectsNull() {
        assertThatNullPointerException()
                .isThrownBy(() -> PrimitiveType.findByKeyword(null))
                .withMessage("keyword");
    }
}

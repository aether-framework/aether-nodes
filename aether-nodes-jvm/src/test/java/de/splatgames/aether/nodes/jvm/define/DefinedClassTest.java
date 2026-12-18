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

package de.splatgames.aether.nodes.jvm.define;

import de.splatgames.aether.nodes.jvm.EmittedClass;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies retained definition metadata, public lookup shape and null contracts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DefinedClassTest {

    @Test
    @DisplayName("isolated definitions retain their exact class, lookup and emission")
    void retainsDefinitionState() {
        final ClassDesc name = ClassDesc.of("generated.defined.State");
        final EmittedClass emitted = DefineFixtures.integerConstant(name, "value", 1);
        final DefinedClass defined = ClassDefiner.isolatedLoader(DefinedClassTest.class.getClassLoader())
                .define(emitted, null);

        assertAll(
                () -> assertThat(defined.type().getName()).isEqualTo("generated.defined.State"),
                () -> assertThat(defined.lookup().lookupClass()).isSameAs(defined.type()),
                () -> assertThat(defined.lookup().lookupModes()).isEqualTo(0x20),
                () -> assertThat(defined.emitted()).isSameAs(emitted),
                () -> assertThat(defined.toString()).isEqualTo("DefinedClass[generated.defined.State, isolated]"));
    }

    @Test
    @DisplayName("findStatic rejects null names and descriptors")
    void rejectsNullLookupArguments() {
        final DefinedClass defined = ClassDefiner.isolatedLoader(DefinedClassTest.class.getClassLoader())
                .define(DefineFixtures.integerConstant(
                        ClassDesc.of("generated.defined.Nulls"), "value", 1), null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> defined.findStatic(null, MethodTypeDesc.of(ConstantDescs.CD_int)))
                        .withMessage("name"),
                () -> assertThatNullPointerException().isThrownBy(() -> defined.findStatic("value", null))
                        .withMessage("type"));
    }

    @Test
    @DisplayName("the package-owned constructor rejects every null component")
    void rejectsNullConstructorState() {
        final DefinedClass defined = ClassDefiner.isolatedLoader(DefinedClassTest.class.getClassLoader())
                .define(DefineFixtures.integerConstant(
                        ClassDesc.of("generated.defined.Constructor"), "value", 1), null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new DefinedClass(null, defined.lookup(), defined.emitted()))
                        .withMessage("type"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new DefinedClass(defined.type(), null, defined.emitted()))
                        .withMessage("lookup"),
                () -> assertThatNullPointerException().isThrownBy(
                                () -> new DefinedClass(defined.type(), defined.lookup(), null))
                        .withMessage("emitted"));
    }
}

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

package de.splatgames.aether.nodes.examples.snippets.kit.jvmsig;

import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassInfo;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassKind;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.ClassOracle;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.LookupStatus;
import de.splatgames.aether.nodes.kit.jvmsig.oracle.NestKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassSignature;
import java.lang.classfile.attribute.SignatureAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.reflect.AccessFlag;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies every value claimed by the compiled JVM-oracle snippets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JvmsigOracleSnippetsTest {

    @Test
    @DisplayName("oracle composition comments match all three lookup results")
    void oracleCompositionMatchesComments() {
        final ClassOracle oracle = JvmsigOracleSnippets.oracleComposition();

        assertAll(
                () -> assertEquals(
                        NestKind.INNER_MEMBER,
                        oracle.lookup("com/example/Outer$Inner").nestKind()),
                () -> assertEquals(
                        ClassKind.INTERFACE,
                        oracle.lookup("java/util/Map$Entry").kind()),
                () -> assertEquals(
                        LookupStatus.ABSENT,
                        oracle.lookup("com/example/Missing").status()));
    }

    @Test
    @DisplayName("class-file oracle comments match a generated generic interface")
    void classBytesOracleMatchesComments() {
        final byte[] apiBytes = ClassFile.of().build(ClassDesc.of("com.example.Api"), builder -> {
            builder.withFlags(AccessFlag.PUBLIC, AccessFlag.INTERFACE, AccessFlag.ABSTRACT);
            builder.withSuperclass(ConstantDescs.CD_Object);
            builder.with(SignatureAttribute.of(
                    ClassSignature.parseFrom("<T:Ljava/lang/Object;>Ljava/lang/Object;")));
        });
        final ClassInfo api = JvmsigOracleSnippets.classBytesOracle(Map.of("com/example/Api", apiBytes));

        assertAll(
                () -> assertEquals(LookupStatus.PRESENT, api.status()),
                () -> assertEquals(1, api.typeParameterCount()));
    }

    @Test
    @DisplayName("class information builder comments match the returned static member interface")
    void classInfoBuilderMatchesComments() {
        final ClassInfo entry = JvmsigOracleSnippets.classInfoBuilder();

        assertAll(
                () -> assertEquals(LookupStatus.PRESENT, entry.status()),
                () -> assertEquals("java/util/Map", entry.outerInternalName()),
                () -> assertEquals(2, entry.typeParameterCount()));
    }
}

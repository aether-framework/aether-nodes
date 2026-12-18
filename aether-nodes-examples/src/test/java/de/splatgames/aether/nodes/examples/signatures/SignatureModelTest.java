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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the immutable value model shared by the signature parsers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SignatureModelTest {

    @Test
    @DisplayName("renders simple, generic and array types in Java-like notation")
    void rendersJavaLikeTypes() {
        final TypeRef integer = new TypeRef("int", List.of(), 0);
        final TypeRef list = new TypeRef("List", List.of(new TypeRef("Integer", List.of(), 0)), 0);
        final TypeRef map = new TypeRef("java.util.Map",
                List.of(new TypeRef("String", List.of(), 0), list), 2);

        assertAll(
                () -> assertEquals("int", integer.javaLike()),
                () -> assertEquals("int[][]", new TypeRef("int", List.of(), 2).javaLike()),
                () -> assertEquals("java.util.Map<String, List<Integer>>[][]", map.javaLike()),
                () -> assertEquals("List", new TypeRef("List", List.of(), 0).javaLike()),
                () -> assertEquals(map.javaLike(), map.toString()));
    }

    @Test
    @DisplayName("validates type components and dimensions")
    void validatesTypeComponents() {
        final List<TypeRef> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertEquals("dimensions must not be negative: -1",
                        assertThrows(IllegalArgumentException.class,
                                () -> new TypeRef("int", List.of(), -1)).getMessage()),
                () -> assertEquals("name",
                        assertThrows(NullPointerException.class,
                                () -> new TypeRef(null, List.of(), 0)).getMessage()),
                () -> assertEquals("arguments",
                        assertThrows(NullPointerException.class,
                                () -> new TypeRef("int", null, 0)).getMessage()),
                () -> assertThrows(NullPointerException.class, () -> new TypeRef("List", withNull, 0)));
    }

    @Test
    @DisplayName("copies generic arguments defensively")
    void copiesGenericArgumentsDefensively() {
        final List<TypeRef> source = new ArrayList<>();
        source.add(new TypeRef("String", List.of(), 0));
        final TypeRef type = new TypeRef("List", source, 0);

        source.clear();

        assertEquals("List<String>", type.javaLike());
        assertThrows(UnsupportedOperationException.class,
                () -> type.arguments().add(new TypeRef("Integer", List.of(), 0)));
    }

    @Test
    @DisplayName("renders parameters and methods in Java-like notation")
    void rendersParametersAndMethods() {
        final Param first = new Param(new TypeRef("String", List.of(), 0), "s");
        final Param second = new Param(new TypeRef("int", List.of(), 1), "a");
        final TypeRef result = new TypeRef("void", List.of(), 0);

        assertAll(
                () -> assertEquals("int[] a", second.toString()),
                () -> assertEquals("void foo(String s, int[] a)",
                        new MethodSig(result, "foo", List.of(first, second)).toString()),
                () -> assertEquals("void foo()", new MethodSig(result, "foo", List.of()).toString()));
    }

    @Test
    @DisplayName("records reject null components and copy parameter lists")
    void validatesRecordsAndCopiesParameters() {
        final TypeRef type = new TypeRef("int", List.of(), 0);
        final Param parameter = new Param(type, "value");
        final List<Param> source = new ArrayList<>();
        source.add(parameter);
        final List<Param> withNull = new ArrayList<>();
        withNull.add(null);
        final MethodSig method = new MethodSig(type, "f", source);
        source.clear();

        assertAll(
                () -> assertEquals(List.of(parameter), method.parameters()),
                () -> assertThrows(UnsupportedOperationException.class,
                        () -> method.parameters().add(parameter)),
                () -> assertEquals("type",
                        assertThrows(NullPointerException.class, () -> new Param(null, "x")).getMessage()),
                () -> assertEquals("name",
                        assertThrows(NullPointerException.class, () -> new Param(type, null)).getMessage()),
                () -> assertEquals("returnType",
                        assertThrows(NullPointerException.class,
                                () -> new MethodSig(null, "f", List.of())).getMessage()),
                () -> assertEquals("name",
                        assertThrows(NullPointerException.class,
                                () -> new MethodSig(type, null, List.of())).getMessage()),
                () -> assertEquals("parameters",
                        assertThrows(NullPointerException.class,
                                () -> new MethodSig(type, "f", null)).getMessage()),
                () -> assertThrows(NullPointerException.class,
                        () -> new MethodSig(type, "f", withNull)));
    }

    @Test
    @DisplayName("renders a ten-thousand-level type without using the Java stack")
    void rendersVeryDeepTypeIteratively() {
        final TypeRef[] type = {new TypeRef("Leaf", List.of(), 0)};
        for (int depth = 0; depth < 10_000; depth++) {
            type[0] = new TypeRef("Box", List.of(type[0]), 0);
        }

        final String rendered = type[0].javaLike();

        assertEquals(50_004, rendered.length());
    }
}

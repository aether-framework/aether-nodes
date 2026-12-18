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

package de.splatgames.aether.nodes.emit.literal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies deterministic Java import binding, reservations and descriptor handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaImportsTest {

    @Test
    @DisplayName("first simple-name binding wins and declarations are sorted")
    void bindsFirstTypeAndSortsImports() {
        final JavaImports imports = JavaImports.forPackage("p.generated");

        final String list = imports.reference(ClassDesc.of("java.util.List"));
        final String awtList = imports.reference(ClassDesc.of("java.awt.List"));
        final String map = imports.reference(ClassDesc.of("java.util.Map"));
        final String string = imports.reference(ClassDesc.of("java.lang.String"));
        final String samePackage = imports.reference(ClassDesc.of("p.generated.Packet"));

        assertAll(
                () -> assertThat(list).isEqualTo("List"),
                () -> assertThat(awtList).isEqualTo("java.awt.List"),
                () -> assertThat(map).isEqualTo("Map"),
                () -> assertThat(string).isEqualTo("String"),
                () -> assertThat(samePackage).isEqualTo("Packet"),
                () -> assertThat(imports.declarations()).containsExactly(
                        "import java.util.List;", "import java.util.Map;"),
                () -> assertThat(imports.reference(ClassDesc.of("java.util.List"))).isEqualTo("List"),
                () -> assertThat(imports.declarations()).hasSize(2));
    }

    @Test
    @DisplayName("reservation forces all colliding types to remain qualified")
    void reservesSimpleNames() {
        final JavaImports imports = JavaImports.forPackage("p");
        imports.reserve("List");
        imports.reserve("List");

        assertAll(
                () -> assertThat(imports.reference(ClassDesc.of("java.util.List")))
                        .isEqualTo("java.util.List"),
                () -> assertThat(imports.reference(ClassDesc.of("java.awt.List")))
                        .isEqualTo("java.awt.List"),
                () -> assertThat(imports.declarations()).isEmpty(),
                () -> assertThat(imports.toString()).isEqualTo("JavaImports[package=p, imports=0, reserved=1]"));
    }

    @Test
    @DisplayName("reservation after a reference fails before handed-out source changes meaning")
    void rejectsLateReservation() {
        final JavaImports imports = JavaImports.forPackage("p");
        imports.reference(ClassDesc.of("java.util.List"));

        assertThatIllegalStateException().isThrownBy(() -> imports.reserve("List"))
                .withMessage("List already refers to java.util.List; reserve names before the first reference");
    }

    @Test
    @DisplayName("primitives arrays nested paths and literal dollar names retain their intended shape")
    void handlesDescriptorShapes() {
        final JavaImports imports = JavaImports.forPackage("p");

        assertAll(
                () -> assertThat(imports.reference(ConstantDescs.CD_int)).isEqualTo("int"),
                () -> assertThat(imports.reference(ConstantDescs.CD_void)).isEqualTo("void"),
                () -> assertThat(imports.reference(ClassDesc.of("java.lang.String").arrayType(2)))
                        .isEqualTo("String[][]"),
                () -> assertThat(imports.reference(ClassDesc.of("java.util.Map"), List.of("Entry")))
                        .isEqualTo("Map.Entry"),
                () -> assertThat(imports.reference(ClassDesc.of("a.b.Foo$Bar"))).isEqualTo("Foo$Bar"),
                () -> assertThat(imports.declarations()).containsExactly(
                        "import a.b.Foo$Bar;", "import java.util.Map;"));
    }

    @Test
    @DisplayName("same-package binding can force java.lang to use a qualified fallback")
    void samePackageTypeCanBindJavaLangName() {
        final JavaImports imports = JavaImports.forPackage("p");

        assertAll(
                () -> assertThat(imports.reference(ClassDesc.of("p.String"))).isEqualTo("String"),
                () -> assertThat(imports.reference(ClassDesc.of("java.lang.String")))
                        .isEqualTo("java.lang.String"));
    }

    @Test
    @DisplayName("same-package types cannot invalidate an earlier java.lang reference")
    void rejectsSamePackageTypeAfterJavaLangBinding() {
        final JavaImports imports = JavaImports.forPackage("p");
        imports.reference(ClassDesc.of("java.lang.String"));

        final String message = "String already refers to java.lang.String; a same-package type would change"
                + " an earlier reference";
        assertThatIllegalStateException().isThrownBy(() -> imports.reference(ClassDesc.of("p.String")))
                .withMessage(message);
    }

    @Test
    @DisplayName("java.lang subpackages are imported rather than treated as implicit")
    void importsJavaLangSubpackages() {
        final JavaImports imports = JavaImports.forPackage("p");

        assertThat(imports.reference(ClassDesc.of("java.lang.invoke.MethodHandle"))).isEqualTo("MethodHandle");
        assertThat(imports.declarations()).containsExactly("import java.lang.invoke.MethodHandle;");
    }

    @Test
    @DisplayName("unnamed-package references are legal only from the unnamed package")
    void enforcesUnnamedPackageRule() {
        final JavaImports unnamed = JavaImports.forPackage("");
        final JavaImports named = JavaImports.forPackage("p");

        assertAll(
                () -> assertThat(unnamed.reference(ClassDesc.of("Foo"))).isEqualTo("Foo"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> named.reference(ClassDesc.of("Foo")))
                        .withMessageContaining("unnamed package"));
    }

    @Test
    @DisplayName("reserved names reject unnamed-package types without a qualified fallback")
    void rejectsReservedUnnamedPackageTypes() {
        final JavaImports imports = JavaImports.forPackage("");
        imports.reserve("Foo");

        assertThatIllegalArgumentException().isThrownBy(() -> imports.reference(ClassDesc.of("Foo")))
                .withMessage("type Foo is in the unnamed package and conflicts with reserved name Foo");
    }

    @Test
    @DisplayName("factory descriptors reservations and nested paths reject invalid names")
    void rejectsInvalidNamesAndShapes() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> JavaImports.forPackage("a.class")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaImports.forPackage("p").reference(ClassDesc.of("a.class.C"))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaImports.forPackage("p").reference(ConstantDescs.CD_int, List.of("X"))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaImports.forPackage("p")
                                .reference(ClassDesc.of("a.Top"), List.of("class"))),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> JavaImports.forPackage("p").reserve("1bad")));
    }

    @Test
    @DisplayName("all reference parameters reject null by name")
    @SuppressWarnings("NullAway")
    void rejectsNulls() {
        final JavaImports imports = JavaImports.forPackage("p");
        final List<String> memberWithNull = new ArrayList<>();
        memberWithNull.add(null);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> JavaImports.forPackage(null))
                        .withMessage("packageName"),
                () -> assertThatNullPointerException().isThrownBy(() -> imports.reference((ClassDesc) null))
                        .withMessage("type"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> imports.reference(ClassDesc.of("a.Top"), null))
                        .withMessage("memberPath"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> imports.reference(ClassDesc.of("a.Top"), memberWithNull))
                        .withMessage("memberPath[0]"),
                () -> assertThatNullPointerException().isThrownBy(() -> imports.reserve(null))
                        .withMessage("simpleName"));
    }
}

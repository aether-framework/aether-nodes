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

package de.splatgames.aether.nodes.kit.jvmsig;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable source-import configurations and builder validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ImportsTest {

    @Test
    @DisplayName("shared defaults distinguish implicit java.lang from no lookup steps")
    void exposesSharedDefaults() {
        assertAll(
                () -> assertThat(Imports.javaLang().implicitJavaLang()).isTrue(),
                () -> assertThat(Imports.none().implicitJavaLang()).isFalse(),
                () -> assertThat(Imports.builder().build())
                        .isEqualTo(Imports.javaLang()).isNotSameAs(Imports.javaLang()),
                () -> assertThat(Imports.builder().implicitJavaLang(false).build())
                        .isEqualTo(Imports.none()).isNotSameAs(Imports.none()));
    }

    @Test
    @DisplayName("build preserves first declaration order and removes identical duplicates")
    void preservesOrderAndRemovesDuplicates() {
        final Imports imports = Imports.builder()
                .single("java.util.Map$Entry")
                .single("java.util.Map$Entry")
                .onDemand("a")
                .onDemand("b")
                .onDemand("a")
                .onDemandMembers("c.Outer")
                .onDemandMembers("c.Outer")
                .currentPackage("")
                .build();

        assertAll(
                () -> assertThat(imports.singleTypeImports()).containsExactly("java.util.Map$Entry"),
                () -> assertThat(imports.onDemandPackages()).containsExactly("a", "b"),
                () -> assertThat(imports.onDemandMemberTypes()).containsExactly("c.Outer"),
                () -> assertThat(imports.currentPackage()).isEmpty());
    }

    @Test
    @DisplayName("build rejects malformed names and conflicting simple imports")
    void rejectsMalformedAndConflictingNames() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .single("java.util.").build()).withMessageContaining("single"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .single("int").build()).withMessageContaining("single"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .onDemand("").build()).withMessageContaining("onDemand"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .single("a.B").single("c.B").build()).withMessageContaining("conflict"));
    }

    @Test
    @DisplayName("build rejects literal words in dotted names")
    void rejectsLiteralWordsInDottedNames() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .single("java.lang.true").build()).withMessageContaining("single"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .onDemand("java.null").build()).withMessageContaining("onDemand"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> Imports.builder()
                        .currentPackage("a.false").build()).withMessageContaining("currentPackage"));
    }

    @Test
    @DisplayName("adders defer validation but reject null immediately")
    void rejectsNullAdderArguments() {
        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> Imports.builder().single(null))
                        .withMessage("typeName"),
                () -> assertThatNullPointerException().isThrownBy(() -> Imports.builder().onDemand(null))
                        .withMessage("packageName"),
                () -> assertThatNullPointerException().isThrownBy(() -> Imports.builder().onDemandMembers(null))
                        .withMessage("typeName"),
                () -> assertThatNullPointerException().isThrownBy(() -> Imports.builder().currentPackage(null))
                        .withMessage("packageName"));
    }

    @Test
    @DisplayName("equality hash code and bounded rendering include all settings")
    void providesStructuralValueSemantics() {
        final Imports first = Imports.builder().single("a.A").currentPackage("p").build();
        final Imports equal = Imports.builder().single("a.A").currentPackage("p").build();
        final Imports distinct = Imports.builder().single("b.A").currentPackage("p").build();
        final Imports longPackage = Imports.builder().currentPackage("a".repeat(300)).build();

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(distinct),
                () -> assertThat(first.hashCode()).isNotEqualTo(distinct.hashCode()),
                () -> assertThat(longPackage.toString()).hasSizeLessThanOrEqualTo(256));
    }
}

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

import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.constant.ClassDesc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable views over compiled class headers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CompiledClassTest {

    @Test
    @DisplayName("accessors derive ordered signature and erasure views from the model")
    void exposesModelViews() {
        final CompiledClass compiled = SignatureCompiler.defaults().classHeader(
                "class Box<T> implements Comparable<Box<T>>, java.io.Serializable").valueOrThrow();

        assertAll(
                () -> assertThat(compiled.name()).isEqualTo("Box"),
                () -> assertThat(compiled.model().name()).isEqualTo("Box"),
                () -> assertThat(compiled.signatureAttribute()).isEqualTo(
                        "<T:Ljava/lang/Object;>Ljava/lang/Object;"
                                + "Ljava/lang/Comparable<LBox<TT;>;>;Ljava/io/Serializable;"),
                () -> assertThat(compiled.genericSignature()).isEqualTo(compiled.signatureAttribute()),
                () -> assertThat(compiled.superclass()).isEqualTo(ClassDesc.of("java.lang.Object")),
                () -> assertThat(compiled.interfaces()).extracting(ClassDesc::descriptorString)
                        .containsExactly("Ljava/lang/Comparable;", "Ljava/io/Serializable;"),
                () -> assertThat(compiled.classSignature().signatureString())
                        .isEqualTo(compiled.genericSignature()));
    }

    @Test
    @DisplayName("interface erasures are eagerly unmodifiable")
    void protectsInterfaceList() {
        final CompiledClass compiled = SignatureCompiler.defaults()
                .classHeader("class X implements Runnable").valueOrThrow();

        assertThatThrownBy(() -> compiled.interfaces().add(ClassDesc.of("java.io.Serializable")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("equality and hash code delegate to signature-sensitive models")
    void delegatesValueSemantics() {
        final ClassHeaderModel firstModel = SignatureCompiler.defaults().classHeader(
                "class X implements Comparable<String>").valueOrThrow().model();
        final ClassHeaderModel sameModel = SignatureCompiler.defaults().classHeader(
                "class X implements Comparable<String>").valueOrThrow().model();
        final ClassHeaderModel otherModel = SignatureCompiler.defaults().classHeader(
                "class X implements Comparable<Integer>").valueOrThrow().model();
        final CompiledClass first = new CompiledClass(firstModel);
        final CompiledClass same = new CompiledClass(sameModel);
        final CompiledClass other = new CompiledClass(otherModel);

        assertAll(
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(other),
                () -> assertThat(other.hashCode()).isEqualTo(otherModel.hashCode()),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo(firstModel));
    }

    @Test
    @DisplayName("toString is descriptive and bounded to 256 UTF-16 units")
    void boundsStringRendering() {
        final String name = "X".repeat(300);
        final CompiledClass compiled = SignatureCompiler.defaults().classHeader("class " + name).valueOrThrow();

        assertAll(
                () -> assertThat(compiled.toString()).startsWith("CompiledClass[CLASS "),
                () -> assertThat(compiled.toString()).hasSize(256),
                () -> assertThat(compiled.toString()).endsWith("…"));
    }
}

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

package de.splatgames.aether.nodes.kit.jvmsig.syntax;

import de.splatgames.aether.nodes.kit.jvmsig.SignatureFeature;
import de.splatgames.aether.nodes.kit.jvmsig.model.ClassHeaderModel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies class-header syntax list ownership, nullable clauses, sentinels, and value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ClassHeaderSyntaxTest {

    @Test
    @DisplayName("class-header lists are copied and unmodifiable")
    void copiesLists() {
        final List<FeatureUse> features = new ArrayList<>(List.of(
                new FeatureUse(SignatureFeature.MODIFIERS, 0, 6)));
        final List<String> modifiers = new ArrayList<>(List.of("public"));
        final List<TypeParamSyntax> typeParameters = new ArrayList<>(List.of(
                new TypeParamSyntax("T", 10, 11, List.of())));
        final List<TypeSyntax> interfaces = new ArrayList<>(List.of(named("Runnable", 20)));
        final ClassHeaderSyntax header = new ClassHeaderSyntax(
                features, modifiers, ClassHeaderModel.Kind.CLASS, "Box", 7, 10,
                typeParameters, named("Base", 14), interfaces, 0, 28);
        features.clear();
        modifiers.clear();
        typeParameters.clear();
        interfaces.clear();
        assertThat(header.features()).hasSize(1);
        assertThat(header.modifiers()).containsExactly("public");
        assertThat(header.typeParameters()).hasSize(1);
        assertThat(header.interfaces()).hasSize(1);
        assertThatThrownBy(() -> header.interfaces().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("implicit kinds absent superclasses and optional names retain null sentinels")
    void retainsNullableClauses() {
        final ClassHeaderSyntax header = new ClassHeaderSyntax(
                List.of(), List.of(), null, null, -1, -1, List.of(), null, List.of(), 0, 0);
        assertThat(header.kind()).isNull();
        assertThat(header.name()).isNull();
        assertThat(header.superclass()).isNull();
        assertThat(header.toString()).contains("<implicit> <unnamed>");
    }

    @Test
    @DisplayName("null required lists elements and invalid sentinels and ranges are rejected")
    void rejectsInvalidValues() {
        assertThatNullPointerException().isThrownBy(() -> new ClassHeaderSyntax(
                null, List.of(), null, null, -1, -1, List.of(), null, List.of(), 0, 0));
        assertThatNullPointerException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), null, null, null, -1, -1, List.of(), null, List.of(), 0, 0));
        assertThatNullPointerException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, null, -1, -1, null, null, List.of(), 0, 0));
        assertThatNullPointerException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, null, -1, -1, List.of(), null, null, 0, 0));
        final List<TypeSyntax> withNull = new ArrayList<>();
        withNull.add(null);
        assertThatNullPointerException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, null, -1, -1, List.of(), null, withNull, 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, null, 0, 0, List.of(), null, List.of(), 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, "Box", -1, -1, List.of(), null, List.of(), 0, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, null, -1, -1, List.of(), null, List.of(), -1, 0));
        assertThatIllegalArgumentException().isThrownBy(() -> new ClassHeaderSyntax(
                List.of(), List.of(), null, null, -1, -1, List.of(), null, List.of(), 1, 0));
    }

    @Test
    @DisplayName("class headers compare structurally and render bounded summaries")
    void hasBoundedStructuralValueSemantics() {
        final ClassHeaderSyntax first = new ClassHeaderSyntax(
                List.of(), List.of(), ClassHeaderModel.Kind.CLASS, "Box", 6, 9,
                List.of(), null, List.of(named("Runnable", 20)), 0, 28);
        final ClassHeaderSyntax same = new ClassHeaderSyntax(
                List.of(), List.of(), ClassHeaderModel.Kind.CLASS, "Box", 6, 9,
                List.of(), null, List.of(named("Runnable", 20)), 0, 28);
        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same);
        assertThat(first.toString()).isEqualTo("ClassHeaderSyntax[CLASS Box,interfaces=1@0..28]");
    }

    /**
     * Creates one single-segment named fixture.
     *
     * @param name the segment name
     * @param start the segment start
     * @return a new named type
     */
    private static TypeSyntax.@NotNull Named named(@NotNull final String name, final int start) {
        final SegmentSyntax segment = new SegmentSyntax(name, start, start + name.length(), null, false);
        return new TypeSyntax.Named(List.of(segment), start, start + name.length(), 0);
    }
}

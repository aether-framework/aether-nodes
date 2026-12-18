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

package de.splatgames.aether.nodes.wasm.code;

import de.splatgames.aether.nodes.wasm.handle.TagHandle;
import de.splatgames.aether.nodes.wasm.WasmModuleBuilder;
import de.splatgames.aether.nodes.wasm.type.FuncType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable {@link Catch} clause values.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CatchTest {

    @Test
    @DisplayName("rejects null tag and target components")
    void rejectsNullComponents() {
        final TagHandle tag = tag();
        final Label target = new Label();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> new Catch.Tag(null, target))
                        .withMessage("tag"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Catch.Tag(tag, null))
                        .withMessage("target"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Catch.TagRef(null, target))
                        .withMessage("tag"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Catch.TagRef(tag, null))
                        .withMessage("target"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Catch.All(null))
                        .withMessage("target"),
                () -> assertThatNullPointerException().isThrownBy(() -> new Catch.AllRef(null))
                        .withMessage("target"));
    }

    @Test
    @DisplayName("exposes every clause target through the common accessor")
    void exposesTargetUniformly() {
        final TagHandle tag = tag();
        final Label target = new Label();
        final List<Catch> clauses = List.of(
                new Catch.Tag(tag, target),
                new Catch.TagRef(tag, target),
                new Catch.All(target),
                new Catch.AllRef(target));

        assertThat(clauses).extracting(Catch::target).containsExactly(target, target, target, target);
    }

    @Test
    @DisplayName("compares clauses by the identity of their tag and label")
    void comparesByIdentityOfTagAndLabel() {
        final TagHandle tag = tag();
        final Label target = new Label();
        final Label otherTarget = new Label();
        final Catch.Tag first = new Catch.Tag(tag, target);
        final Catch.Tag equal = new Catch.Tag(tag, target);

        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(new Catch.Tag(tag, otherTarget)),
                () -> assertThat(first).isNotEqualTo(new Catch.TagRef(tag, target)));
    }

    @Test
    @DisplayName("permits exactly the four standardized catch clause forms")
    void permitsExactlyFourClauses() {
        assertThat(Catch.class.getPermittedSubclasses()).containsExactly(
                Catch.Tag.class, Catch.TagRef.class, Catch.All.class, Catch.AllRef.class);
    }

    /**
     * Creates one builder-owned tag for identity-value tests.
     *
     * @return a tag with an empty payload
     */
    @NotNull
    private static TagHandle tag() {
        return WasmModuleBuilder.create().tag("test", FuncType.of(List.of(), List.of()));
    }
}

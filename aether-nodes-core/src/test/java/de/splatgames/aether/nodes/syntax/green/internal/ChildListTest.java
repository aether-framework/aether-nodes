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

package de.splatgames.aether.nodes.syntax.green.internal;

import de.splatgames.aether.nodes.kind.KindRegistry;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.syntax.green.GreenElement;
import de.splatgames.aether.nodes.syntax.green.GreenToken;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.RandomAccess;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the allocation-only child-array view and inherited list contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChildListTest {

    /**
     * Ordinary token kind shared by this isolated internal test.
     */
    private static final SyntaxKind TOKEN = KindRegistry.create()
            .register("internal", "TOKEN", KindSpec.token());

    @Test
    @DisplayName("view exposes array identities and structural List equality")
    void exposesArrayAsList() {
        final GreenToken first = GreenToken.of(TOKEN, "a");
        final GreenToken second = GreenToken.of(TOKEN, "b");
        final GreenElement[] array = {first, second};
        final ChildList view = new ChildList(array);

        assertAll(
                () -> assertThat(view).isInstanceOf(RandomAccess.class),
                () -> assertThat(view).containsExactly(first, second),
                () -> assertThat(view).isEqualTo(List.of(first, second)),
                () -> assertThat(view.hashCode()).isEqualTo(List.of(first, second).hashCode()));
    }

    @Test
    @DisplayName("inherited mutators reject every attempted change")
    void rejectsMutations() {
        final GreenToken token = GreenToken.of(TOKEN, "a");
        final ChildList view = new ChildList(new GreenElement[]{token});

        assertAll(
                () -> assertThatThrownBy(() -> view.add(token))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> view.set(0, token))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(view::clear)
                        .isInstanceOf(UnsupportedOperationException.class));
    }
}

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

package de.splatgames.aether.nodes.runtime;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies ordered name-keyed environment definition, lookup and assignment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class EnvironmentTest {

    @Test
    @DisplayName("root and child environments expose the expected parent identities")
    void createsRootAndChild() {
        final Environment root = Environment.root();
        final Environment child = root.child();

        assertAll(
                () -> assertThat(root.parent()).isNull(),
                () -> assertThat(child.parent()).isSameAs(root),
                () -> assertThat(root.child()).isNotSameAs(child));
    }

    @Test
    @DisplayName("a duplicate local definition keeps its first nullable value")
    void keepsFirstDefinition() {
        final Environment environment = Environment.root();

        assertAll(
                () -> assertThat(environment.define("x", "first")).isTrue(),
                () -> assertThat(environment.define("x", "second")).isFalse(),
                () -> assertThat(environment.lookup("x")).isEqualTo("first"),
                () -> assertThat(environment.define("nullValue", null)).isTrue(),
                () -> assertThat(environment.lookup("nullValue")).isNull(),
                () -> assertThat(environment.isBound("nullValue")).isTrue());
    }

    @Test
    @DisplayName("lookup and assignment select the nearest shadowing binding")
    void usesNearestBinding() {
        final Environment root = Environment.root();
        root.define("x", 1L);
        final Environment child = root.child();
        child.define("x", 2L);
        final Environment grandchild = child.child();

        assertThat(grandchild.lookup("x")).isEqualTo(2L);
        assertThat(grandchild.assign("x", 3L)).isTrue();

        assertAll(
                () -> assertThat(root.lookup("x")).isEqualTo(1L),
                () -> assertThat(child.lookup("x")).isEqualTo(3L),
                () -> assertThat(grandchild.lookup("x")).isEqualTo(3L));
    }

    @Test
    @DisplayName("assigning an unbound name changes no environment and creates no binding")
    void doesNotCreateOnMissingAssignment() {
        final Environment root = Environment.root();
        final Environment child = root.child();

        assertAll(
                () -> assertThat(child.assign("missing", 1L)).isFalse(),
                () -> assertThat(child.lookup("missing")).isNull(),
                () -> assertThat(child.isBound("missing")).isFalse(),
                () -> assertThat(root.localNames()).isEmpty(),
                () -> assertThat(child.localNames()).isEmpty());
    }

    @Test
    @DisplayName("local names are an immutable snapshot in definition order")
    void snapshotsLocalNamesInOrder() {
        final Environment environment = Environment.root();
        environment.define("b", 1L);
        environment.define("a", 2L);
        final List<String> names = environment.localNames();
        environment.define("c", 3L);

        assertAll(
                () -> assertThat(names).containsExactly("b", "a"),
                () -> assertThat(environment.localNames()).containsExactly("b", "a", "c"),
                () -> assertThatThrownBy(() -> names.add("x"))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThat(Environment.root().localNames()).isEmpty());
    }

    @Test
    @DisplayName("every name-taking operation rejects null")
    void rejectsNullNames() {
        final Environment environment = Environment.root();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> environment.define(null, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> environment.assign(null, null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> environment.lookup(null))
                        .withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> environment.isBound(null))
                        .withMessage("name"));
    }

    @Test
    @DisplayName("rendering includes only local count and chain depth")
    void rendersBoundedState() {
        final Environment root = Environment.root();
        final Environment child = root.child();
        child.define("secret", "not rendered");
        child.define("other", null);

        assertThat(child.toString()).isEqualTo("Environment[names=2, depth=1]");
    }

    @Test
    @Timeout(60)
    @DisplayName("lookup walks one hundred thousand parent links without recursion")
    void looksUpDeepChainIteratively() {
        Environment environment = Environment.root();
        environment.define("root", 42L);
        for (int depth = 0; depth < 100_000; depth++) {
            environment = environment.child();
        }
        final Environment deepest = environment;

        assertAll(
                () -> assertThat(deepest.lookup("root")).isEqualTo(42L),
                () -> assertThat(deepest.isBound("root")).isTrue());
    }
}

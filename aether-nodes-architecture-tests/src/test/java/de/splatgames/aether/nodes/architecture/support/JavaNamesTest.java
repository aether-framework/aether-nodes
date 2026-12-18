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

package de.splatgames.aether.nodes.architecture.support;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies source-level Java name classification.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaNamesTest {

    @Test
    @DisplayName("package inference stops at the first type-like segment")
    void infersPackages() {
        assertThat(JavaNames.packageOf("java.util.Map.Entry")).isEqualTo("java.util");
        assertThat(JavaNames.packageOf("java.util")).isEqualTo("java.util");
        assertThat(JavaNames.packageOf("Foo.bar")).isEmpty();
        assertThat(JavaNames.packageOf("de.splatgames.aether.nodes.lex.Lexer.Mode"))
                .isEqualTo("de.splatgames.aether.nodes.lex");
        assertThat(JavaNames.packageOf("java.util.*")).isEqualTo("java.util");
    }

    @Test
    @DisplayName("internal package detection uses exact path segments")
    void detectsInternalSegments() {
        assertThat(JavaNames.isInternal("a.internal")).isTrue();
        assertThat(JavaNames.isInternal("a.internal.deep")).isTrue();
        assertThat(JavaNames.isInternal("a.internalx")).isFalse();
    }

    @Test
    @DisplayName("prefix matching requires a segment boundary")
    void matchesSegmentBoundaries() {
        assertThat(JavaNames.isWithin("a.b", "a.b")).isTrue();
        assertThat(JavaNames.isWithin("a.b.c", "a.b")).isTrue();
        assertThat(JavaNames.isWithin("a.bc", "a.b")).isFalse();
    }

    @Test
    @DisplayName("name helpers reject null inputs")
    void rejectsNull() {
        assertThatThrownBy(() -> JavaNames.packageOf(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("qualifiedName");
        assertThatThrownBy(() -> JavaNames.isInternal(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("packageName");
        assertThatThrownBy(() -> JavaNames.isWithin(null, "a")).isInstanceOf(NullPointerException.class)
                .hasMessage("name");
        assertThatThrownBy(() -> JavaNames.simpleName(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("qualifiedName");
    }
}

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

package de.splatgames.aether.nodes.maven.plugin;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies stable Maven parameter names, properties, and list semantics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MojoParametersTest {

    @Test
    @DisplayName("all returns the shared editable parameters in descriptor order")
    void returnsAllEditableParameters() {
        final List<String> first = MojoParameters.all();
        final List<String> second = MojoParameters.all();

        assertAll(
                () -> assertThat(first).containsExactly(
                        "arguments",
                        "cacheDirectory",
                        "excludes",
                        "failOnWarning",
                        "fork",
                        "forkHeap",
                        "includes",
                        "language",
                        "outputDirectory",
                        "outputKind",
                        "outputTimestamp",
                        "skip",
                        "sourceDirectories",
                        "verbose"),
                () -> assertThat(second).isSameAs(first),
                () -> assertThatThrownBy(() -> first.add("extra"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("user property constants retain their public Maven spellings")
    void retainsPropertySpellings() {
        assertAll(
                () -> assertThat(MojoParameters.LANGUAGE_PROPERTY).isEqualTo("aether.nodes.language"),
                () -> assertThat(MojoParameters.SKIP_PROPERTY).isEqualTo("aether.nodes.skip"),
                () -> assertThat(MojoParameters.FAIL_ON_WARNING_PROPERTY)
                        .isEqualTo("aether.nodes.failOnWarning"),
                () -> assertThat(MojoParameters.FORK_PROPERTY).isEqualTo("aether.nodes.fork"),
                () -> assertThat(MojoParameters.FORK_HEAP_PROPERTY).isEqualTo("aether.nodes.forkHeap"),
                () -> assertThat(MojoParameters.FORK_HEAP_DEFAULT).isEqualTo("512m"),
                () -> assertThat(MojoParameters.VERBOSE_PROPERTY).isEqualTo("aether.nodes.verbose"),
                () -> assertThat(MojoParameters.TEST_SKIP_PROPERTY).isEqualTo("maven.test.skip"));
    }
}

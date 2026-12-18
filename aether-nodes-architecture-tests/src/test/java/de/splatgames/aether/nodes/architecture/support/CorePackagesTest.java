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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies core package-node ownership and direct dependency edges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CorePackagesTest {

    @Test
    @DisplayName("descendants belong to the longest exact package node")
    void mapsDescendantPackages() {
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.syntax.green.internal"))
                .isEqualTo("de.splatgames.aether.nodes.syntax");
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.source.text"))
                .isEqualTo("de.splatgames.aether.nodes.source");
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.source.resource.internal"))
                .isEqualTo("de.splatgames.aether.nodes.source.resource");
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.lex.literal.internal"))
                .isEqualTo("de.splatgames.aether.nodes.lex.literal");
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.internal"))
                .isEqualTo("de.splatgames.aether.nodes");
    }

    @Test
    @DisplayName("a package below no area is not mapped")
    void doesNotMapPackagesOutsideEveryArea() {
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.elsewhere")).isNull();
        assertThat(CorePackages.nodeOf("de.splatgames.aether.nodes.elsewhere.deeper")).isNull();
    }

    @Test
    @DisplayName("direct targets reflect package-level arrows without transitive expansion")
    void returnsDirectTargets() {
        assertThat(CorePackages.allowedTargets("de.splatgames.aether.nodes.parse"))
                .contains("de.splatgames.aether.nodes.lex.literal");
        assertThat(CorePackages.allowedTargets("de.splatgames.aether.nodes.tree"))
                .doesNotContain("de.splatgames.aether.nodes.source");
    }

    @Test
    @DisplayName("the direct package graph is acyclic")
    void graphIsAcyclic() {
        final Map<String, Integer> incoming = new LinkedHashMap<>();
        for (final String node : CorePackages.nodes()) {
            incoming.put(node, 0);
        }
        for (final String node : CorePackages.nodes()) {
            for (final String target : CorePackages.allowedTargets(node)) {
                incoming.compute(target, (@NotNull final String unused, @NotNull final Integer count) -> count + 1);
            }
        }
        final ArrayDeque<String> ready = new ArrayDeque<>();
        incoming.forEach((@NotNull final String node, @NotNull final Integer count) -> {
            if (count == 0) {
                ready.add(node);
            }
        });
        int visited = 0;
        while (!ready.isEmpty()) {
            final String node = ready.removeFirst();
            visited++;
            for (final String target : CorePackages.allowedTargets(node)) {
                final int remaining = incoming.computeIfPresent(
                        target, (@NotNull final String unused, @NotNull final Integer count) -> count - 1);
                if (remaining == 0) {
                    ready.add(target);
                }
            }
        }

        assertThat(visited).isEqualTo(CorePackages.nodes().size());
    }

    @Test
    @DisplayName("unknown package nodes are rejected")
    void rejectsUnknownNode() {
        assertThatThrownBy(() -> CorePackages.allowedTargets("de.splatgames.aether.nodes.unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("not a core package node: de.splatgames.aether.nodes.unknown");
    }
}

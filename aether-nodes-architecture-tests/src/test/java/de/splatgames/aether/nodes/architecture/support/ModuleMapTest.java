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
 * Verifies module closures and longest-prefix package ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ModuleMapTest {

    @Test
    @DisplayName("the module table contains all module specifications in stable order")
    void containsCompleteTable() {
        assertThat(ModuleMap.modules()).hasSize(27);
        assertThat(ModuleMap.modules()).extracting(ModuleMap.ModuleSpec::artifactId)
                .startsWith("aether-nodes-bom", "aether-nodes-core", "aether-nodes-combinator")
                .endsWith("aether-nodes-architecture-tests", "aether-nodes-maven-plugin-it");
    }

    @Test
    @DisplayName("production closures include reflexive transitive dependencies")
    void computesMainClosures() {
        assertThat(ModuleMap.allowedMain("aether-nodes-lsp")).containsExactlyInAnyOrder(
                "aether-nodes-lsp", "aether-nodes-ide", "aether-nodes-json", "aether-nodes-core",
                "aether-nodes-query", "aether-nodes-format");
        assertThat(ModuleMap.allowedMain("aether-nodes-maven-plugin")).containsExactlyInAnyOrder(
                "aether-nodes-maven-plugin", "aether-nodes-driver", "aether-nodes-core",
                "aether-nodes-json", "aether-nodes-process");
        assertThat(ModuleMap.allowedMain("aether-nodes-examples"))
                .contains("aether-nodes-kit-jvmsig")
                .doesNotContain("aether-nodes-maven-plugin");
    }

    @Test
    @DisplayName("test closures avoid core and testkit reactor cycles")
    void computesTestClosures() {
        assertThat(ModuleMap.allowedTest("aether-nodes-core")).containsExactly("aether-nodes-core");
        assertThat(ModuleMap.allowedTest("aether-nodes-testkit")).containsExactlyInAnyOrder(
                "aether-nodes-testkit", "aether-nodes-core");
        assertThat(ModuleMap.allowedTest("aether-nodes-json"))
                .contains("aether-nodes-testkit", "aether-nodes-testkit-junit");
    }

    @Test
    @DisplayName("package ownership chooses the longest matching module root")
    void findsPackageOwners() {
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.nodes.testkit.junit.x"))
                .isEqualTo("aether-nodes-testkit-junit");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.nodes.maven.plugin.it"))
                .isEqualTo("aether-nodes-maven-plugin-it");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.nodes.maven.it"))
                .isEqualTo("aether-nodes-core");
        assertThat(ModuleMap.ownerOf("de.splatgames.aether.nodes.architecture.support"))
                .isEqualTo("aether-nodes-architecture-tests");
        assertThat(ModuleMap.ownerOf("java.util")).isNull();
    }

    @Test
    @DisplayName("unknown modules are rejected by closure queries")
    void rejectsUnknownModule() {
        assertThatThrownBy(() -> ModuleMap.allowedMain("aether-nodes-unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown module aether-nodes-unknown");
        assertThatThrownBy(() -> ModuleMap.allowedTest("aether-nodes-unknown"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("unknown module aether-nodes-unknown");
    }
}

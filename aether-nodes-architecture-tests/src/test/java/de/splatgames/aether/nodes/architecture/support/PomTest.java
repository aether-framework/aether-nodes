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
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies secure and section-aware Maven POM extraction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PomTest {

    /**
     * Test-owned POM directory.
     */
    @TempDir
    @NotNull
    Path directory;

    @Test
    @DisplayName("project metadata accessors distinguish direct values from parent values")
    void readsProjectMetadata() throws IOException {
        final Pom pom = read("""
            <project>
              <parent><groupId>de.splatgames.aether.nodes</groupId>
                <artifactId>aether-nodes-parent</artifactId><version>0.1.0-SNAPSHOT</version></parent>
              <groupId>de.splatgames.aether.nodes</groupId>
              <artifactId>aether-nodes-sample</artifactId>
              <version>1.0.0</version>
              <name>Sample</name>
              <description>Sample module.</description>
              <url>https://example.test/sample</url>
              <licenses><license><name>Apache</name><url>https://example.test/license</url></license></licenses>
              <developers><developer><name>Developer</name></developer></developers>
              <scm><connection>scm:git:https://example.test/sample.git</connection>
                <url>https://example.test/sample-source</url></scm>
              <issueManagement><url>https://example.test/sample-issues</url></issueManagement>
            </project>
            """);

        assertThat(pom.name()).isEqualTo("Sample");
        assertThat(pom.description()).isEqualTo("Sample module.");
        assertThat(pom.groupId()).isEqualTo("de.splatgames.aether.nodes");
        assertThat(pom.artifactId()).isEqualTo("aether-nodes-sample");
        assertThat(pom.version()).isEqualTo("1.0.0");
        assertThat(pom.parentGroupId()).isEqualTo("de.splatgames.aether.nodes");
        assertThat(pom.parentArtifactId()).isEqualTo("aether-nodes-parent");
        assertThat(pom.parentVersion()).isEqualTo("0.1.0-SNAPSHOT");
        assertThat(pom.url()).isEqualTo("https://example.test/sample");
        assertThat(pom.licenseName()).isEqualTo("Apache");
        assertThat(pom.licenseUrl()).isEqualTo("https://example.test/license");
        assertThat(pom.developerName()).isEqualTo("Developer");
        assertThat(pom.scmConnection()).isEqualTo("scm:git:https://example.test/sample.git");
        assertThat(pom.scmUrl()).isEqualTo("https://example.test/sample-source");
        assertThat(pom.issueUrl()).isEqualTo("https://example.test/sample-issues");
    }

    @Test
    @DisplayName("absent project metadata accessors return null")
    void returnsNullForAbsentProjectMetadata() throws IOException {
        final Pom pom = read("<project><artifactId>sample</artifactId></project>");

        assertThat(pom.name()).isNull();
        assertThat(pom.description()).isNull();
        assertThat(pom.groupId()).isNull();
        assertThat(pom.version()).isNull();
        assertThat(pom.parentGroupId()).isNull();
        assertThat(pom.parentArtifactId()).isNull();
        assertThat(pom.parentVersion()).isNull();
        assertThat(pom.url()).isNull();
        assertThat(pom.licenseName()).isNull();
        assertThat(pom.licenseUrl()).isNull();
        assertThat(pom.developerName()).isNull();
        assertThat(pom.scmConnection()).isNull();
        assertThat(pom.scmUrl()).isNull();
        assertThat(pom.issueUrl()).isNull();
    }

    @Test
    @DisplayName("dependencies preserve project then management then profile section order")
    void readsDependencySections() throws IOException {
        final Pom pom = read("""
            <project>
              <dependencies>
                <dependency><groupId>${project.groupId}</groupId><artifactId>direct</artifactId>
                  <exclusions><exclusion><groupId>x</groupId><artifactId>ignored</artifactId>
                  </exclusion></exclusions>
                </dependency>
                <dependency><groupId>${project.parent.groupId}</groupId><artifactId>parent</artifactId>
                </dependency>
              </dependencies>
              <dependencyManagement><dependencies><dependency>
                <groupId>g</groupId><artifactId>managed</artifactId><scope>import</scope><type>pom</type>
              </dependency></dependencies></dependencyManagement>
              <profiles><profile>
                <dependencies><dependency><groupId>p</groupId><artifactId>profile</artifactId>
                </dependency></dependencies>
                <dependencyManagement><dependencies><dependency>
                  <groupId>p</groupId><artifactId>profile-managed</artifactId>
                </dependency></dependencies></dependencyManagement>
              </profile></profiles>
              <build><plugins><plugin><dependencies><dependency>
                <groupId>plugin</groupId><artifactId>ignored</artifactId>
              </dependency></dependencies></plugin></plugins></build>
            </project>
            """);

        assertThat(pom.dependencies()).containsExactly(
            new Pom.Dependency("de.splatgames.aether.nodes", "direct", "compile", "jar",
                Pom.Section.DEPENDENCIES),
            new Pom.Dependency("de.splatgames.aether.nodes", "parent", "compile", "jar",
                Pom.Section.DEPENDENCIES),
            new Pom.Dependency("g", "managed", "import", "pom", Pom.Section.DEPENDENCY_MANAGEMENT),
            new Pom.Dependency("p", "profile", "compile", "jar", Pom.Section.DEPENDENCIES),
            new Pom.Dependency("p", "profile-managed", "compile", "jar",
                Pom.Section.DEPENDENCY_MANAGEMENT));
    }

    @Test
    @DisplayName("annotation processor paths are found inside plugin management")
    void readsAnnotationProcessorPaths() throws IOException {
        final Pom pom = read("""
            <project><build><pluginManagement><plugins><plugin><configuration>
            <annotationProcessorPaths><path><groupId>g</groupId><artifactId>a</artifactId></path>
            </annotationProcessorPaths>
            </configuration></plugin></plugins></pluginManagement></build></project>
            """);

        assertThat(pom.annotationProcessorPaths()).containsExactly(new Pom.Coordinate("g", "a"));
    }

    @Test
    @DisplayName("searchable text excludes comments and includes element and attribute values")
    void buildsCommentFreeSearchText() throws IOException {
        final Pom pom = read("""
            <project><!-- comment-only marker --><arg kind="flag">x</arg></project>
            """);

        assertThat(pom.text()).contains("flag", "x").doesNotContain("comment-only marker");
    }

    @Test
    @DisplayName("document types are rejected without entity expansion")
    void rejectsDocumentTypes() throws IOException {
        final Path file = this.directory.resolve("pom.xml");
        Files.writeString(file, "<!DOCTYPE project [<!ENTITY x 'y'>]><project>&x;</project>",
            StandardCharsets.UTF_8);

        assertThatThrownBy(() -> Pom.read(file)).isInstanceOf(IllegalStateException.class)
            .hasMessage("cannot parse " + file);
    }

    /**
     * Writes and reads one temporary POM document.
     *
     * @param text XML document text
     * @return parsed POM
     * @throws IOException if writing the temporary document fails
     */
    @NotNull
    private Pom read(@NotNull final String text) throws IOException {
        final Path file = this.directory.resolve("pom.xml");
        Files.writeString(file, text, StandardCharsets.UTF_8);
        return Pom.read(file);
    }
}

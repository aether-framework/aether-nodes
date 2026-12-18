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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies generated Maven plugin metadata against the shared parameter contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PluginDescriptorTest {

    @Test
    @DisplayName("generated descriptor describes optional forked execution for both goals")
    void descriptorDescribesOptionalForkedExecution() throws Exception {
        final Document document = descriptor();
        final Element plugin = document.getDocumentElement();
        final List<Element> mojos = children(required(plugin, "mojos"), "mojo");

        assertThat(mojos)
                .extracting(mojo -> text(mojo, "description"))
                .allSatisfy(description -> assertThat(description)
                        .contains("in process by default")
                        .contains("worker JVM when fork is set"));
    }

    @Test
    @DisplayName("generated descriptor exposes both goals and their exact parameter metadata")
    void descriptorMatchesMojoContract() throws Exception {
        final Document document = descriptor();
        final Element plugin = document.getDocumentElement();
        final List<Element> mojos = children(required(plugin, "mojos"), "mojo");

        assertAll(
                () -> assertThat(text(plugin, "goalPrefix")).isEqualTo("aether-nodes"),
                () -> assertThat(text(plugin, "requiredJavaVersion")).isEqualTo("25"),
                () -> assertThat(text(plugin, "requiredMavenVersion")).isEqualTo("3.9.9"),
                () -> assertThat(mojos).extracting(mojo -> text(mojo, "goal"))
                        .containsExactly("compile", "test-compile"));

        assertMojo(
                mojos.get(0),
                "compile",
                "generate-sources",
                CompileMojo.class.getName(),
                MojoParameters.all());
        final List<String> testParameters = new ArrayList<>(MojoParameters.all());
        testParameters.add(13, MojoParameters.TEST_SKIP);
        assertMojo(
                mojos.get(1),
                "test-compile",
                "generate-test-sources",
                TestCompileMojo.class.getName(),
                testParameters);
    }

    /**
     * Checks one mojo's phase, implementation, parameters, types, and generated configuration expressions.
     *
     * @param mojo descriptor mojo element
     * @param goal expected goal
     * @param phase expected lifecycle phase
     * @param implementation expected mojo binary name
     * @param editableNames expected editable parameter names
     */
    private static void assertMojo(@NotNull final Element mojo,
            @NotNull final String goal,
            @NotNull final String phase,
            @NotNull final String implementation,
            @NotNull final List<String> editableNames) {
        final List<Element> parameters = children(required(mojo, "parameters"), "parameter");
        final List<String> editable = new ArrayList<>();
        final List<String> readOnly = new ArrayList<>();
        final Map<String, String> types = new LinkedHashMap<>();
        for (final Element parameter : parameters) {
            final String name = text(parameter, "name");
            final String editableText = text(parameter, "editable");
            if (Boolean.parseBoolean(editableText)) {
                editable.add(name);
            } else {
                readOnly.add(name);
            }
            types.put(name, text(parameter, "type"));
            assertThat(text(parameter, "description")).as(name + " description").isNotBlank();
        }

        assertAll(
                () -> assertThat(text(mojo, "goal")).isEqualTo(goal),
                () -> assertThat(text(mojo, "phase")).isEqualTo(phase),
                () -> assertThat(text(mojo, "implementation")).isEqualTo(implementation),
                () -> assertThat(text(mojo, "threadSafe")).isEqualTo("true"),
                () -> assertThat(find(mojo, "requiresDependencyResolution")).isNull(),
                () -> assertThat(editable).containsExactlyElementsOf(editableNames),
                () -> assertThat(readOnly).containsExactly(MojoParameters.PROJECT),
                () -> assertThat(types).containsEntry(MojoParameters.SOURCE_DIRECTORIES, "java.util.List"),
                () -> assertThat(types).containsEntry(MojoParameters.INCLUDES, "java.util.List"),
                () -> assertThat(types).containsEntry(MojoParameters.EXCLUDES, "java.util.List"),
                () -> assertThat(types).containsEntry(MojoParameters.ARGUMENTS, "java.util.List"),
                () -> assertThat(types).containsEntry(MojoParameters.OUTPUT_DIRECTORY, "java.io.File"),
                () -> assertThat(types).containsEntry(MojoParameters.CACHE_DIRECTORY, "java.io.File"),
                () -> assertThat(types).containsEntry(MojoParameters.FORK, "boolean"),
                () -> assertThat(types).containsEntry(MojoParameters.FORK_HEAP, "java.lang.String"),
                () -> assertThat(types).containsEntry(
                        MojoParameters.OUTPUT_KIND,
                        OutputKindParameter.class.getName()));
        assertConfiguration(required(mojo, "configuration"), goal.equals("test-compile"));
    }

    /**
     * Checks generated configuration text and default-value attributes.
     *
     * @param configuration descriptor configuration element
     * @param testGoal whether the test-only skip parameter is expected
     */
    private static void assertConfiguration(@NotNull final Element configuration, final boolean testGoal) {
        assertAll(
                () -> assertConfig(
                        configuration,
                        MojoParameters.LANGUAGE,
                        "${aether.nodes.language}",
                        ""),
                () -> assertConfig(configuration, MojoParameters.SKIP, "${aether.nodes.skip}", "false"),
                () -> assertConfig(
                        configuration,
                        MojoParameters.FAIL_ON_WARNING,
                        "${aether.nodes.failOnWarning}",
                        "false"),
                () -> assertConfig(configuration, MojoParameters.VERBOSE, "${aether.nodes.verbose}", "false"),
                () -> assertConfig(configuration, MojoParameters.FORK, "${aether.nodes.fork}", "false"),
                () -> assertConfig(
                        configuration,
                        MojoParameters.FORK_HEAP,
                        "${aether.nodes.forkHeap}",
                        "512m"),
                () -> assertConfig(configuration, MojoParameters.OUTPUT_KIND, "", "SOURCES"),
                () -> assertConfig(
                        configuration,
                        MojoParameters.CACHE_DIRECTORY,
                        "",
                        "${project.build.directory}/aether-nodes/cache"),
                () -> assertConfig(
                        configuration,
                        MojoParameters.OUTPUT_TIMESTAMP,
                        "",
                        "${project.build.outputTimestamp}"),
                () -> assertConfig(configuration, MojoParameters.PROJECT, "", "${project}"));
        if (testGoal) {
            assertConfig(configuration, MojoParameters.TEST_SKIP, "${maven.test.skip}", "false");
        } else {
            assertThat(find(configuration, MojoParameters.TEST_SKIP)).isNull();
        }
    }

    /**
     * Checks one generated configuration element.
     *
     * @param configuration containing configuration element
     * @param name parameter name
     * @param value expected trimmed text
     * @param defaultValue expected default-value attribute, or empty when absent
     */
    private static void assertConfig(@NotNull final Element configuration,
            @NotNull final String name,
            @NotNull final String value,
            @NotNull final String defaultValue) {
        final Element element = required(configuration, name);
        assertAll(
                () -> assertThat(element.getTextContent().trim()).isEqualTo(value),
                () -> assertThat(element.getAttribute("default-value")).isEqualTo(defaultValue));
    }

    /**
     * Parses the descriptor generated before the test phase with external entities disabled.
     *
     * @return parsed descriptor document
     * @throws Exception if secure parser setup or parsing fails
     */
    @NotNull
    private static Document descriptor() throws Exception {
        final String basedir = System.getProperty("basedir", System.getProperty("user.dir"));
        final Path path = Path.of(basedir, "target/classes/META-INF/maven/plugin.xml");
        assertThat(Files.isRegularFile(path))
                .withFailMessage("the plugin descriptor is generated in the process-classes phase; run the Maven build")
                .isTrue();
        final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        factory.setExpandEntityReferences(false);
        factory.setXIncludeAware(false);
        return factory.newDocumentBuilder().parse(path.toFile());
    }

    /**
     * Returns direct child elements with one tag name.
     *
     * @param parent parent element
     * @param name child tag name
     * @return matching children in document order
     */
    @NotNull
    private static List<Element> children(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> result = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof Element element && element.getTagName().equals(name)) {
                result.add(element);
            }
        }
        return result;
    }

    /**
     * Reads trimmed text from a required direct child.
     *
     * @param parent parent element
     * @param name child tag name
     * @return trimmed child text
     */
    @NotNull
    private static String text(@NotNull final Element parent, @NotNull final String name) {
        return required(parent, name).getTextContent().trim();
    }

    /**
     * Finds one direct child and fails the test when it is missing.
     *
     * @param parent parent element
     * @param name child tag name
     * @return required child element
     */
    @NotNull
    private static Element required(@NotNull final Element parent, @NotNull final String name) {
        final Element child = find(parent, name);
        assertThat(child).as("child " + name).isNotNull();
        return child;
    }

    /**
     * Finds the first direct child with one tag name.
     *
     * @param parent parent element
     * @param name child tag name
     * @return child element, or {@code null} when absent
     */
    @Nullable
    private static Element find(@NotNull final Element parent, @NotNull final String name) {
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof Element element && element.getTagName().equals(name)) {
                return element;
            }
        }
        return null;
    }
}

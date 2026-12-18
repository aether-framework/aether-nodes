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

package de.splatgames.aether.nodes.architecture;

import de.splatgames.aether.nodes.architecture.support.ApiSurface;
import de.splatgames.aether.nodes.architecture.support.ModuleMap;
import de.splatgames.aether.nodes.architecture.support.Pom;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SyntheticRepository;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that experimental and internal annotations match compatibility-check configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExperimentalApiTest {

    /**
     * Repository-relative experimental API inventory.
     */
    private static final String EXPERIMENTAL_RESOURCE =
            "aether-nodes-architecture-tests/src/test/resources/api/experimental.txt";

    /**
     * Annotation exclusion expected in japicmp configuration.
     */
    private static final String EXPERIMENTAL_EXCLUDE =
            "@org.jetbrains.annotations.ApiStatus$Experimental";

    /**
     * Annotation exclusion expected in japicmp configuration.
     */
    private static final String INTERNAL_EXCLUDE = "@org.jetbrains.annotations.ApiStatus$Internal";

    @Test
    @DisplayName("the experimental API inventory equals direct annotations in compiled classes")
    void experimentalListEqualsTheAnnotations() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);

        assertThat(experimentalViolations(surface.experimentalElements(),
                readLines(repository, EXPERIMENTAL_RESOURCE))).isEmpty();
    }

    @Test
    @DisplayName("accessible nested types of marked types repeat a compatibility marker")
    void nestedTypesOfMarkedTypesAreMarked() {
        assertThat(ApiSurface.scan(Repository.current()).unannotatedNestedTypes())
                .as("public nested types inherited from a marked type remain visible to japicmp")
                .isEmpty();
    }

    @Test
    @DisplayName("every package with an internal segment carries the internal package annotation")
    void everyInternalPackageIsAnnotated() {
        assertThat(ApiSurface.scan(Repository.current()).unannotatedInternalPackages())
                .as("internal packages without @ApiStatus.Internal")
                .isEmpty();
    }

    @Test
    @DisplayName("japicmp excludes annotations and skips exactly unstable or unpublished modules")
    void compatibilityCheckExcludesWhatIsNotStable() {
        final Repository repository = Repository.current();
        final ApiSurface surface = ApiSurface.scan(repository);
        final String rootText = read(repository.rootPom().file());
        final Set<String> expectedSkipped = new LinkedHashSet<>(surface.modulesWithoutStableApi());
        for (final String module : repository.declaredModules()) {
            final ModuleMap.ModuleSpec specification = ModuleMap.find(module);
            if (specification != null && !specification.published()) {
                expectedSkipped.add(module);
            }
        }
        final Set<String> actualSkipped = new LinkedHashSet<>();
        for (final String module : repository.existingModules()) {
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            if ("true".equals(pom.property("japicmp.skip"))) {
                actualSkipped.add(module);
            }
        }

        assertThat(exclusionViolations(rootText)).isEmpty();
        assertThat(rootSkipViolations(repository.rootPom())).isEmpty();
        assertThat(skipViolations(expectedSkipped, actualSkipped)).isEmpty();
    }

    /**
     * Compares the sorted live inventory with validated resource lines.
     *
     * @param live canonical lines discovered from class files
     * @param lines raw inventory lines
     * @return sorted immutable findings
     * @throws NullPointerException if either argument or one entry is {@code null}
     */
    @NotNull
    static List<String> experimentalViolations(@NotNull final List<String> live,
                                               @NotNull final List<String> lines) {
        final List<String> copiedLive = List.copyOf(Objects.requireNonNull(live, "live"));
        final List<String> copiedLines = List.copyOf(Objects.requireNonNull(lines, "lines"));
        final Set<String> listed = new LinkedHashSet<>();
        final List<String> findings = new ArrayList<>();
        String previous = null;
        for (int index = 0; index < copiedLines.size(); index++) {
            final String line = copiedLines.get(index).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            if (!isCanonicalLine(line)) {
                findings.add("experimental.txt:" + (index + 1) + ": malformed line `" + line + "`");
                continue;
            }
            if (!listed.add(line)) {
                findings.add("experimental.txt:" + (index + 1) + ": duplicate line `" + line + "`");
            }
            if (previous != null && previous.compareTo(line) >= 0) {
                findings.add("experimental.txt:" + (index + 1) + ": entries are not strictly sorted");
            }
            previous = line;
        }
        for (final String element : copiedLive) {
            if (!listed.contains(element)) {
                findings.add(element + " is annotated experimental but missing from the inventory");
            }
        }
        for (final String element : listed) {
            if (!copiedLive.contains(element)) {
                findings.add(element + " is listed but not directly annotated; promotion removes the annotation and "
                        + "the line together");
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Reports missing compatibility annotation exclusions.
     *
     * @param pomText comment-free root POM text
     * @return immutable findings
     * @throws NullPointerException if {@code pomText} is {@code null}
     */
    @NotNull
    static List<String> exclusionViolations(@NotNull final String pomText) {
        final Element project = document(Objects.requireNonNull(pomText, "pomText"));
        final Set<String> excludes = japicmpExcludes(project);
        final List<String> findings = new ArrayList<>();
        if (!excludes.contains(EXPERIMENTAL_EXCLUDE)) {
            findings.add("japicmp is missing the experimental annotation exclude");
        }
        if (!excludes.contains(INTERNAL_EXCLUDE)) {
            findings.add("japicmp is missing the internal annotation exclude");
        }
        return List.copyOf(findings);
    }

    /**
     * Rejects a root-level skip that would disable comparison for every module.
     *
     * @param root parsed root POM
     * @return immutable findings
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static List<String> rootSkipViolations(@NotNull final Pom root) {
        Objects.requireNonNull(root, "root");
        return "true".equals(root.property("japicmp.skip"))
                ? List.of("root POM must not set <japicmp.skip>true</japicmp.skip>")
                : List.of();
    }

    /**
     * Compares modules that must skip compatibility checking with configured skips.
     *
     * @param expected required skipped modules
     * @param actual configured skipped modules
     * @return sorted immutable findings
     * @throws NullPointerException if either set or one element is {@code null}
     */
    @NotNull
    static List<String> skipViolations(@NotNull final Set<String> expected,
                                       @NotNull final Set<String> actual) {
        final Set<String> copiedExpected = Set.copyOf(Objects.requireNonNull(expected, "expected"));
        final Set<String> copiedActual = Set.copyOf(Objects.requireNonNull(actual, "actual"));
        final List<String> findings = new ArrayList<>();
        for (final String module : copiedExpected) {
            if (!copiedActual.contains(module)) {
                findings.add(module + " must set <japicmp.skip>true</japicmp.skip>");
            }
        }
        for (final String module : copiedActual) {
            if (!copiedExpected.contains(module)) {
                findings.add(module + " sets japicmp.skip although it has stable published API");
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Returns annotation exclusions from japicmp plugin management.
     *
     * @param project parsed root POM project element
     * @return immutable configured exclusions
     */
    @NotNull
    private static Set<String> japicmpExcludes(@NotNull final Element project) {
        final Element build = child(project, "build");
        final Element management = build == null ? null : child(build, "pluginManagement");
        final Element plugins = management == null ? null : child(management, "plugins");
        if (plugins == null) {
            return Set.of();
        }
        for (final Element plugin : children(plugins, "plugin")) {
            if (!"japicmp-maven-plugin".equals(childText(plugin, "artifactId"))) {
                continue;
            }
            final Element configuration = child(plugin, "configuration");
            final Element parameter = configuration == null ? null : child(configuration, "parameter");
            final Element excludes = parameter == null ? null : child(parameter, "excludes");
            if (excludes == null) {
                return Set.of();
            }
            final Set<String> result = new LinkedHashSet<>();
            for (final Element exclude : children(excludes, "exclude")) {
                final String value = exclude.getTextContent().strip();
                if (!value.isEmpty()) {
                    result.add(value);
                }
            }
            return Set.copyOf(result);
        }
        return Set.of();
    }

    /**
     * Parses a test-owned POM without resolving external entities.
     *
     * @param xml complete POM XML
     * @return project element
     */
    @NotNull
    private static Element document(@NotNull final String xml) {
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            final Document document = factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
            return document.getDocumentElement();
        } catch (final ParserConfigurationException | SAXException | IOException exception) {
            throw new IllegalArgumentException("cannot parse root POM", exception);
        }
    }

    /**
     * Finds a direct XML child by element name.
     *
     * @param parent containing element
     * @param name child element name
     * @return matching child, or {@code null} when absent
     */
    @Nullable
    private static Element child(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> matches = children(parent, name);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    /**
     * Returns direct XML children with a given element name.
     *
     * @param parent containing element
     * @param name child element name
     * @return mutable elements in declaration order
     */
    @NotNull
    private static List<Element> children(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> result = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof final Element element && name.equals(element.getTagName())) {
                result.add(element);
            }
        }
        return result;
    }

    /**
     * Returns stripped text from a direct XML child.
     *
     * @param parent containing element
     * @param name child element name
     * @return stripped text, or {@code null} when absent
     */
    @org.jetbrains.annotations.Nullable
    private static String childText(@NotNull final Element parent, @NotNull final String name) {
        final Element child = child(parent, name);
        return child == null ? null : child.getTextContent().strip();
    }

    /**
     * Tests the three canonical inventory forms without attempting to parse JVM descriptors.
     *
     * @param line stripped inventory line
     * @return whether the line has a known prefix and a non-empty payload
     */
    private static boolean isCanonicalLine(@NotNull final String line) {
        if (line.startsWith("package ") || line.startsWith("type ")) {
            final String name = line.substring(line.indexOf(' ') + 1);
            return name.matches("[A-Za-z_$][A-Za-z0-9_$.]*");
        }
        if (line.startsWith("member ")) {
            final String member = line.substring("member ".length());
            final int separator = member.indexOf('#');
            return separator > 0 && separator < member.length() - 1;
        }
        return false;
    }

    /**
     * Reads one UTF-8 POM file.
     *
     * @param file POM path
     * @return complete XML text
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static String read(@NotNull final Path file) {
        try {
            return Files.readString(file, StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Reads a UTF-8 architecture resource.
     *
     * @param repository repository root
     * @param relativePath repository-relative path
     * @return immutable lines in file order
     * @throws UncheckedIOException if reading fails
     */
    @NotNull
    private static List<String> readLines(@NotNull final Repository repository,
                                          @NotNull final String relativePath) {
        final Path path = repository.root().resolve(relativePath);
        try {
            return List.copyOf(Files.readAllLines(path, StandardCharsets.UTF_8));
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + relativePath, exception);
        }
    }

    /**
     * Verifies inventory and POM comparison logic without live project classes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned synthetic repository directory.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("reports a newly annotated and a stale experimental element")
        void reportsInventoryDrift() {
            final List<String> findings = experimentalViolations(
                    List.of("type p.New"), List.of("type p.Stale"));

            assertThat(findings).containsExactly(
                    "type p.New is annotated experimental but missing from the inventory",
                    "type p.Stale is listed but not directly annotated; promotion removes the annotation and the line "
                            + "together");
        }

        @Test
        @DisplayName("rejects duplicate, unsorted and malformed inventory lines")
        void rejectsBadInventory() {
            final List<String> findings = experimentalViolations(List.of("type p.A"),
                    List.of("type p.B", "type p.A", "type p.A", "unknown p.C"));

            assertThat(findings).anyMatch(finding -> finding.contains("not strictly sorted"));
            assertThat(findings).contains("experimental.txt:3: duplicate line `type p.A`",
                    "experimental.txt:4: malformed line `unknown p.C`");
        }

        @Test
        @DisplayName("reports either missing japicmp annotation exclusion")
        void reportsMissingExcludes() {
            assertThat(exclusionViolations(japicmpPom(EXPERIMENTAL_EXCLUDE)))
                    .containsExactly("japicmp is missing the internal annotation exclude");
            assertThat(exclusionViolations(japicmpPom(INTERNAL_EXCLUDE)))
                    .containsExactly("japicmp is missing the experimental annotation exclude");
            assertThat(exclusionViolations("<project><build><includes>" + EXPERIMENTAL_EXCLUDE + INTERNAL_EXCLUDE
                    + "</includes></build></project>"))
                    .containsExactly("japicmp is missing the experimental annotation exclude",
                            "japicmp is missing the internal annotation exclude");
        }

        /**
         * Creates a root POM whose japicmp plugin declares one annotation exclusion.
         *
         * @param exclusion annotation exclusion to declare
         * @return complete test POM XML
         */
        @NotNull
        private static String japicmpPom(@NotNull final String exclusion) {
            return "<project><build><pluginManagement><plugins><plugin><artifactId>japicmp-maven-plugin</artifactId>"
                    + "<configuration><parameter><excludes><exclude>" + exclusion
                    + "</exclude></excludes></parameter></configuration></plugin></plugins></pluginManagement>"
                    + "</build></project>";
        }

        @Test
        @DisplayName("rejects a root property that disables every compatibility check")
        void rejectsRootCompatibilitySkip() {
            final Repository repository = SyntheticRepository.in(this.directory)
                    .rootPomExtra("<properties><japicmp.skip>true</japicmp.skip></properties>")
                    .build();

            assertThat(rootSkipViolations(repository.rootPom()))
                    .containsExactly("root POM must not set <japicmp.skip>true</japicmp.skip>");
        }

        @Test
        @DisplayName("reports missing and surplus module skips")
        void reportsWrongSkips() {
            assertThat(skipViolations(Set.of("a", "b"), Set.of("b", "c")))
                    .containsExactly(
                            "a must set <japicmp.skip>true</japicmp.skip>",
                            "c sets japicmp.skip although it has stable published API");
        }
    }
}

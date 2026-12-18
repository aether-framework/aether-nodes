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
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.StringReader;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks publication metadata, publication exclusions and BOM isolation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReleaseMetadataTest {

    /**
     * Project group expected in every managed BOM coordinate.
     */
    private static final String PROJECT_GROUP = "de.splatgames.aether.nodes";

    /**
     * Central publishing plugin artifact id.
     */
    private static final String CENTRAL_PLUGIN = "central-publishing-maven-plugin";

    @Test
    @DisplayName("every published POM carries complete Maven publication metadata")
    void everyPublishedPomIsCompleteForPublication() {
        assertThat(publicationMetadataViolations(Repository.current())).isEmpty();
    }

    @Test
    @DisplayName("unpublished reactor modules are excluded from the publication bundle")
    void unpublishedModulesStayOutOfThePublication() {
        final Repository repository = Repository.current();
        final Set<String> expected = new LinkedHashSet<>();
        for (final String module : repository.declaredModules()) {
            final ModuleMap.ModuleSpec specification = ModuleMap.find(module);
            if (specification != null && !specification.published()) {
                expected.add(module);
            }
        }
        final Set<String> actual = publicationExclusions(read(repository.root().resolve("pom.xml")));

        assertThat(exclusionViolations(expected, actual)).isEmpty();
    }

    @Test
    @DisplayName("the BOM manages only project artifacts without inheriting build dependency management")
    void bomManagesOnlyProjectArtifacts() {
        final Repository repository = Repository.current();
        final Pom root = repository.rootPom();
        final Path bomFile = repository.moduleDirectory("aether-nodes-bom").resolve("pom.xml");
        final Pom bom = Pom.read(bomFile);

        final String bomXml = read(bomFile);
        assertThat(bomViolations(root, bom, bomXml)).isEmpty();
        assertThat(bomReleaseProfileViolations(root, bomXml)).isEmpty();
    }

    @Test
    @DisplayName("every child POM names the current root version")
    void everyChildUsesTheRootVersion() {
        final Repository repository = Repository.current();
        final String rootVersion = Objects.requireNonNull(repository.rootPom().version());
        final List<String> findings = new ArrayList<>();
        for (final String module : repository.existingModules()) {
            final Pom pom = Pom.read(repository.moduleDirectory(module).resolve("pom.xml"));
            if (pom.parentVersion() != null && !rootVersion.equals(pom.parentVersion())) {
                findings.add(module + " parent version is " + pom.parentVersion() + ", expected " + rootVersion);
            }
        }

        assertThat(findings).isEmpty();
    }

    /**
     * Validates root and published-module metadata.
     *
     * @param repository repository to inspect
     * @return sorted immutable findings
     * @throws NullPointerException if {@code repository} is {@code null}
     */
    @NotNull
    static List<String> publicationMetadataViolations(@NotNull final Repository repository) {
        Objects.requireNonNull(repository, "repository");
        final List<String> findings = new ArrayList<>();
        final Pom root = repository.rootPom();
        findings.addAll(basicMetadataViolations("root pom", root));
        findings.addAll(publicationMetadataViolations("root pom", root));

        for (final ModuleMap.ModuleSpec specification : ModuleMap.modules()) {
            if (!specification.published()) {
                continue;
            }
            final String module = specification.artifactId();
            final Path pomFile = repository.moduleDirectory(module).resolve("pom.xml");
            if (!Files.isRegularFile(pomFile)) {
                findings.add(module + " has no pom.xml");
                continue;
            }
            final Pom pom = Pom.read(pomFile);
            findings.addAll(basicMetadataViolations(module, pom));
            if (!inheritsRootMetadata(root, pom)) {
                findings.addAll(publicationMetadataViolations(module, pom));
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Checks the project-level publication fields Maven Central requires.
     *
     * @param label finding label
     * @param pom parsed POM
     * @return immutable findings
     */
    @NotNull
    static List<String> publicationMetadataViolations(@NotNull final String label, @NotNull final Pom pom) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(pom, "pom");
        final List<String> findings = new ArrayList<>();
        requireNonBlank(pom.url(), label, "url", findings);
        requireNonBlank(pom.licenseName(), label + " license", "name", findings);
        requireNonBlank(pom.licenseUrl(), label + " license", "url", findings);
        requireNonBlank(pom.developerName(), label + " developer", "name", findings);
        requireNonBlank(pom.scmConnection(), label + " scm", "connection", findings);
        requireNonBlank(pom.scmUrl(), label + " scm", "url", findings);
        requireNonBlank(pom.issueUrl(), label + " issueManagement", "url", findings);
        return List.copyOf(findings);
    }

    /**
     * Determines whether a module inherits publication metadata from the root project.
     *
     * @param root root POM
     * @param pom module POM
     * @return whether the module directly names the root as parent at the root version
     */
    static boolean inheritsRootMetadata(@NotNull final Pom root, @NotNull final Pom pom) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(pom, "pom");
        return Objects.equals(root.groupId(), pom.parentGroupId())
                && Objects.equals(root.artifactId(), pom.parentArtifactId())
                && Objects.equals(root.version(), pom.parentVersion());
    }

    /**
     * Validates direct name and description metadata.
     *
     * @param label finding label
     * @param pom parsed POM
     * @return immutable findings
     */
    @NotNull
    static List<String> basicMetadataViolations(@NotNull final String label, @NotNull final Pom pom) {
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(pom, "pom");
        final List<String> findings = new ArrayList<>();
        if (pom.name() == null || pom.name().isBlank()) {
            findings.add(label + " has no non-blank direct <name>");
        }
        if (pom.description() == null || pom.description().isBlank()) {
            findings.add(label + " has no non-blank direct <description>");
        }
        return List.copyOf(findings);
    }

    /**
     * Compares required and configured central-publishing exclusions.
     *
     * @param expected unpublished reactor modules
     * @param actual configured exclusions
     * @return sorted immutable findings
     */
    @NotNull
    static List<String> exclusionViolations(@NotNull final Set<String> expected,
                                            @NotNull final Set<String> actual) {
        final Set<String> copiedExpected = Set.copyOf(Objects.requireNonNull(expected, "expected"));
        final Set<String> copiedActual = Set.copyOf(Objects.requireNonNull(actual, "actual"));
        final List<String> findings = new ArrayList<>();
        for (final String module : copiedExpected) {
            if (!copiedActual.contains(module)) {
                findings.add(module + " is unpublished but absent from central excludeArtifacts");
            }
        }
        for (final String module : copiedActual) {
            if (!copiedExpected.contains(module)) {
                findings.add(module + " is excluded from publication but ModuleMap marks it published");
            }
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Validates the parentless BOM and each managed coordinate.
     *
     * @param root parsed root POM
     * @param bom parsed BOM POM
     * @param bomXml raw BOM XML
     * @return sorted immutable findings
     */
    @NotNull
    static List<String> bomViolations(@NotNull final Pom root, @NotNull final Pom bom,
                                      @NotNull final String bomXml) {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(bom, "bom");
        final Element project = document(Objects.requireNonNull(bomXml, "bomXml"));
        final List<String> findings = new ArrayList<>();
        if (child(project, "parent") != null) {
            findings.add("BOM must not have a parent");
        }
        if (!Objects.equals(root.groupId(), bom.groupId())) {
            findings.add("BOM groupId " + bom.groupId() + " differs from root " + root.groupId());
        }
        if (!Objects.equals(root.version(), bom.version())) {
            findings.add("BOM version " + bom.version() + " differs from root " + root.version());
        }
        if (child(project, "dependencies") != null) {
            findings.add("BOM has direct dependencies outside dependencyManagement");
        }
        final Element management = child(project, "dependencyManagement");
        final Element dependencies = management == null ? null : child(management, "dependencies");
        final List<Element> entries = dependencies == null ? List.of() : children(dependencies, "dependency");
        for (final Element entry : entries) {
            final String artifact = childText(entry, "artifactId");
            if (!PROJECT_GROUP.equals(childText(entry, "groupId"))) {
                findings.add("BOM entry " + artifact + " has a foreign groupId");
            }
            if (!"${project.version}".equals(childText(entry, "version"))) {
                findings.add("BOM entry " + artifact + " does not use ${project.version}");
            }
            if ("import".equals(childText(entry, "scope"))) {
                findings.add("BOM entry " + artifact + " uses import scope");
            }
        }
        if (entries.isEmpty()) {
            findings.add("BOM manages no dependencies");
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Validates release-profile plugins that a parentless BOM cannot inherit.
     *
     * @param root parsed root POM
     * @param bomXml raw BOM XML
     * @return sorted immutable findings
     */
    @NotNull
    static List<String> bomReleaseProfileViolations(@NotNull final Pom root, @NotNull final String bomXml) {
        Objects.requireNonNull(root, "root");
        final Element project = document(Objects.requireNonNull(bomXml, "bomXml"));
        final List<String> findings = new ArrayList<>();
        final Element gpg = profilePlugin(project, "release", "maven-gpg-plugin");
        requirePluginValue(gpg, "version", root.property("plugin.gpg.version"), "BOM release gpg plugin", findings);
        final Element signing = signExecution(gpg);
        if (signing == null) {
            findings.add("BOM release gpg plugin has no sign execution");
        } else if (!"verify".equals(childText(signing, "phase"))) {
            findings.add("BOM release gpg plugin sign execution has no <phase>verify</phase>");
        }
        final Element rootProject = document(read(root.file()));
        final Element rootGpg = profilePlugin(rootProject, "release", "maven-gpg-plugin");
        if (!gpgArguments(rootGpg).equals(gpgArguments(gpg))) {
            findings.add("BOM release gpg plugin gpgArguments differ from root");
        }
        final Element central = profilePlugin(project, "release", CENTRAL_PLUGIN);
        requirePluginValue(central, "version", root.property("plugin.central-publishing.version"),
                "BOM release central plugin", findings);
        requirePluginValue(central, "extensions", "true", "BOM release central plugin", findings);
        requireConfigurationValue(central, "publishingServerId", "central", "BOM release central plugin", findings);
        requireConfigurationValue(central, "autoPublish", "false", "BOM release central plugin", findings);
        if (configurationChild(central, "excludeArtifacts") != null) {
            findings.add("BOM release central plugin must not set <excludeArtifacts>");
        }
        findings.sort(String::compareTo);
        return List.copyOf(findings);
    }

    /**
     * Finds the GPG execution that invokes the {@code sign} goal.
     *
     * @param plugin GPG plugin element, or {@code null}
     * @return signing execution, or {@code null} when absent
     */
    @Nullable
    private static Element signExecution(@Nullable final Element plugin) {
        if (plugin == null) {
            return null;
        }
        final Element executions = child(plugin, "executions");
        if (executions == null) {
            return null;
        }
        for (final Element execution : children(executions, "execution")) {
            final Element goals = child(execution, "goals");
            if (goals != null && children(goals, "goal").stream()
                    .anyMatch(goal -> "sign".equals(goal.getTextContent().strip()))) {
                return execution;
            }
        }
        return null;
    }

    /**
     * Returns the configured GPG argument sequence from a release plugin.
     *
     * @param plugin GPG plugin element, or {@code null}
     * @return immutable arguments in declaration order
     */
    @NotNull
    private static List<String> gpgArguments(@Nullable final Element plugin) {
        final Element signing = signExecution(plugin);
        final Element configuration = signing == null ? null : child(signing, "configuration");
        final Element arguments = configuration == null ? null : child(configuration, "gpgArguments");
        if (arguments == null) {
            return List.of();
        }
        return children(arguments, "arg").stream().map(argument -> argument.getTextContent().strip()).toList();
    }

    /**
     * Finds one direct configuration child of a plugin.
     *
     * @param plugin plugin element, or {@code null}
     * @param name configuration child name
     * @return matching configuration child, or {@code null} when absent
     */
    @Nullable
    private static Element configurationChild(@Nullable final Element plugin, @NotNull final String name) {
        final Element configuration = plugin == null ? null : child(plugin, "configuration");
        return configuration == null ? null : child(configuration, name);
    }

    /**
     * Extracts central-publishing exclusions from the release-profile plugin only.
     *
     * @param rootXml raw root POM XML
     * @return immutable exclusions
     */
    @NotNull
    static Set<String> publicationExclusions(@NotNull final String rootXml) {
        final Element plugin = profilePlugin(document(Objects.requireNonNull(rootXml, "rootXml")), "release",
                CENTRAL_PLUGIN);
        if (plugin == null) {
            return Set.of();
        }
        final Element configuration = child(plugin, "configuration");
        final Element exclusions = configuration == null ? null : child(configuration, "excludeArtifacts");
        if (exclusions == null) {
            return Set.of();
        }
        final Set<String> result = new LinkedHashSet<>();
        for (final Element exclusion : children(exclusions, "excludeArtifact")) {
            final String value = exclusion.getTextContent().strip();
            if (!value.isEmpty()) {
                result.add(value);
            }
        }
        return Set.copyOf(result);
    }

    /**
     * Finds one plugin declared directly in a named profile's build plugins section.
     *
     * @param project POM project element
     * @param profileId profile identifier
     * @param artifactId plugin artifact identifier
     * @return matching plugin, or {@code null} when absent
     */
    @Nullable
    private static Element profilePlugin(@NotNull final Element project, @NotNull final String profileId,
                                         @NotNull final String artifactId) {
        final Element profiles = child(project, "profiles");
        if (profiles == null) {
            return null;
        }
        for (final Element profile : children(profiles, "profile")) {
            if (!profileId.equals(childText(profile, "id"))) {
                continue;
            }
            final Element build = child(profile, "build");
            final Element plugins = build == null ? null : child(build, "plugins");
            if (plugins == null) {
                return null;
            }
            for (final Element plugin : children(plugins, "plugin")) {
                if (artifactId.equals(childText(plugin, "artifactId"))) {
                    return plugin;
                }
            }
        }
        return null;
    }

    /**
     * Requires a direct plugin child to equal an expected value.
     *
     * @param plugin plugin element, or {@code null}
     * @param element child element name
     * @param expected expected value
     * @param label finding label
     * @param findings destination
     */
    private static void requirePluginValue(@Nullable final Element plugin, @NotNull final String element,
                                           @Nullable final String expected, @NotNull final String label,
                                           @NotNull final List<String> findings) {
        final String actual = plugin == null ? null : childText(plugin, element);
        if (!Objects.equals(expected, actual)) {
            findings.add(label + " has no <" + element + ">" + expected + "</" + element + ">");
        }
    }

    /**
     * Requires a plugin configuration child to equal an expected value.
     *
     * @param plugin plugin element, or {@code null}
     * @param element configuration child element name
     * @param expected expected value
     * @param label finding label
     * @param findings destination
     */
    private static void requireConfigurationValue(@Nullable final Element plugin, @NotNull final String element,
                                                  @Nullable final String expected, @NotNull final String label,
                                                  @NotNull final List<String> findings) {
        final Element configuration = plugin == null ? null : child(plugin, "configuration");
        final String actual = configuration == null ? null : childText(configuration, element);
        if (!Objects.equals(expected, actual)) {
            findings.add(label + " has no <" + element + ">" + expected + "</" + element + ">");
        }
    }

    /**
     * Parses a test-owned POM fragment without resolving external entities.
     *
     * @param xml XML document text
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
            throw new IllegalArgumentException("cannot parse test POM", exception);
        }
    }

    /**
     * Returns the first direct child with a given element name.
     *
     * @param parent containing element
     * @param name element name
     * @return matching child, or {@code null} when absent
     */
    @Nullable
    private static Element child(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> matches = children(parent, name);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    /**
     * Returns every direct child with a given element name.
     *
     * @param parent containing element
     * @param name element name
     * @return mutable list in document order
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
     * Returns stripped direct-child text.
     *
     * @param parent containing element
     * @param name element name
     * @return stripped text, or {@code null} when absent
     */
    @Nullable
    private static String childText(@NotNull final Element parent, @NotNull final String name) {
        final Element child = child(parent, name);
        return child == null ? null : child.getTextContent().strip();
    }

    /**
     * Adds a finding when an optional metadata field is absent or blank.
     *
     * @param value metadata value
     * @param label finding label
     * @param element XML element name
     * @param findings destination
     */
    private static void requireNonBlank(@Nullable final String value, @NotNull final String label,
                                        @NotNull final String element, @NotNull final List<String> findings) {
        if (value == null || value.isBlank()) {
            findings.add(label + " has no non-blank <" + element + ">");
        }
    }

    /**
     * Reads one UTF-8 file.
     *
     * @param file file to read
     * @return complete text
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
     * Verifies metadata comparisons with test-owned POMs and literal sets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class CheckerItself {

        /**
         * Test-owned POM directory.
         */
        @TempDir
        @NotNull
        Path directory;

        @Test
        @DisplayName("reports missing root name and description")
        void reportsMissingRootNameAndDescription() {
            final Repository repository = SyntheticRepository.in(this.directory).build();

            assertThat(publicationMetadataViolations(repository)).contains(
                    "root pom has no non-blank direct <name>",
                    "root pom has no non-blank direct <description>");
        }

        @Test
        @DisplayName("reports a missing module description")
        void reportsMissingDescription() throws IOException {
            final Pom pom = this.pom("<project><name>Module</name></project>");

            assertThat(basicMetadataViolations("module", pom))
                    .containsExactly("module has no non-blank direct <description>");
        }

        @Test
        @DisplayName("reports an unpublished module omitted from central exclusions")
        void reportsMissingPublicationExclusion() {
            assertThat(exclusionViolations(Set.of("a", "b"), Set.of("a")))
                    .containsExactly("b is unpublished but absent from central excludeArtifacts");
        }

        @Test
        @DisplayName("reports a BOM parent, foreign group and version mismatch")
        void reportsInvalidBom() throws IOException {
            final Pom root = this.pom("""
                    <project><groupId>de.splatgames.aether.nodes</groupId><version>1</version>
                    <name>Root</name><description>Root.</description></project>
                    """);
            final Path bomFile = this.directory.resolve("bom.xml");
            final String xml = """
                    <project><parent><version>1</version></parent>
                    <groupId>de.splatgames.aether.nodes</groupId><version>2</version>
                    <dependencyManagement><dependencies><dependency>
                    <groupId>foreign</groupId><artifactId>x</artifactId><version>2</version>
                    </dependency></dependencies></dependencyManagement></project>
                    """;
            Files.writeString(bomFile, xml, StandardCharsets.UTF_8);
            final Pom bom = Pom.read(bomFile);

            assertThat(bomViolations(root, bom, xml)).contains(
                    "BOM must not have a parent",
                    "BOM version 2 differs from root 1",
                    "BOM entry x has a foreign groupId",
                    "BOM entry x does not use ${project.version}");
        }

        @Test
        @DisplayName("reads exclusions only from the release profile central plugin")
        void readsReleaseProfilePublicationExclusions() {
            final String xml = """
                    <project><build><pluginManagement><plugins><plugin>
                    <artifactId>central-publishing-maven-plugin</artifactId>
                    <configuration><excludeArtifacts><excludeArtifact>wrong</excludeArtifact></excludeArtifacts>
                    </configuration></plugin></plugins></pluginManagement></build><profiles><profile><id>release</id>
                    <build><plugins><plugin><artifactId>central-publishing-maven-plugin</artifactId><configuration>
                    <excludeArtifacts><excludeArtifact>right</excludeArtifact></excludeArtifacts>
                    </configuration></plugin></plugins></build></profile></profiles></project>
                    """;

            assertThat(publicationExclusions(xml)).containsExactly("right");
        }

        @Test
        @DisplayName("reports missing parentless BOM release plugins and mismatched pins")
        void reportsInvalidBomReleaseProfile() throws IOException {
            final Pom root = this.pom("""
                    <project><properties><plugin.gpg.version>gpg-version</plugin.gpg.version>
                    <plugin.central-publishing.version>central-version</plugin.central-publishing.version>
                    </properties><profiles><profile><id>release</id><build><plugins><plugin>
                    <artifactId>maven-gpg-plugin</artifactId><executions><execution><phase>verify</phase><goals>
                    <goal>sign</goal></goals><configuration><gpgArguments><arg>--pinentry-mode</arg><arg>loopback</arg>
                    </gpgArguments></configuration></execution></executions></plugin></plugins></build></profile>
                    </profiles>
                    </project>
                    """);
            final String bom = """
                    <project><profiles><profile><id>release</id><build><plugins><plugin>
                    <artifactId>maven-gpg-plugin</artifactId><version>wrong</version><executions><execution>
                    <phase>package</phase><goals><goal>sign</goal></goals><configuration><gpgArguments><arg>wrong</arg>
                    </gpgArguments></configuration></execution></executions></plugin><plugin>
                    <artifactId>central-publishing-maven-plugin</artifactId><version>wrong</version>
                    <extensions>false</extensions><configuration><publishingServerId>wrong</publishingServerId>
                    <autoPublish>true</autoPublish><excludeArtifacts><excludeArtifact>x</excludeArtifact>
                    </excludeArtifacts>
                    </configuration></plugin></plugins></build></profile></profiles></project>
                    """;

            assertThat(bomReleaseProfileViolations(root, bom)).contains(
                    "BOM release gpg plugin has no <version>gpg-version</version>",
                    "BOM release gpg plugin sign execution has no <phase>verify</phase>",
                    "BOM release gpg plugin gpgArguments differ from root",
                    "BOM release central plugin has no <version>central-version</version>",
                    "BOM release central plugin has no <extensions>true</extensions>",
                    "BOM release central plugin has no <publishingServerId>central</publishingServerId>",
                    "BOM release central plugin has no <autoPublish>false</autoPublish>",
                    "BOM release central plugin must not set <excludeArtifacts>");
        }

        @Test
        @DisplayName("reports direct, imported and absent BOM dependency management")
        void reportsBomDependencyManagementViolations() throws IOException {
            final Pom root = this.pom("""
                    <project><groupId>de.splatgames.aether.nodes</groupId><version>1</version>
                    <name>Root</name><description>Root.</description></project>
                    """);
            final Path bomFile = this.directory.resolve("bom.xml");
            final String xml = """
                    <project><groupId>de.splatgames.aether.nodes</groupId><version>1</version>
                    <dependencies><dependency><groupId>g</groupId><artifactId>direct</artifactId></dependency>
                    </dependencies><dependencyManagement><dependencies><dependency>
                    <groupId>de.splatgames.aether.nodes</groupId><artifactId>managed</artifactId>
                    <version>${project.version}</version><scope>import</scope></dependency>
                    </dependencies></dependencyManagement></project>
                    """;
            Files.writeString(bomFile, xml, StandardCharsets.UTF_8);

            assertThat(bomViolations(root, Pom.read(bomFile), xml)).contains(
                    "BOM has direct dependencies outside dependencyManagement",
                    "BOM entry managed uses import scope");
            assertThat(bomViolations(root, Pom.read(bomFile), """
                    <project><groupId>de.splatgames.aether.nodes</groupId><version>1</version></project>
                    """)).contains("BOM manages no dependencies");
        }

        @Test
        @DisplayName("requires direct project publication metadata and the root parent")
        void requiresDirectMetadataAndRootParent() throws IOException {
            final Pom root = this.pom("""
                    <project><groupId>g</groupId><artifactId>root</artifactId><version>1</version></project>
                    """);
            final Pom child = this.pom("""
                    <project><parent><groupId>g</groupId><artifactId>other</artifactId>
                    <version>1</version></parent><name>Child</name><description>Child.</description>
                    <organization><url>https://organization.test</url>
                    </organization><licenses><license><name>Apache</name></license></licenses><developers><developer>
                    <name>Developer</name></developer></developers>
                    <scm><connection>scm:git:https://source.test/child.git</connection></scm></project>
                    """);

            assertThat(inheritsRootMetadata(root, child)).isFalse();
            assertThat(publicationMetadataViolations("child", child)).containsExactly(
                    "child has no non-blank <url>", "child license has no non-blank <url>",
                    "child scm has no non-blank <url>", "child issueManagement has no non-blank <url>");
        }

        /**
         * Writes and parses one test-owned POM.
         *
         * @param xml complete POM XML
         * @return parsed POM
         * @throws IOException if writing fails
         */
        @NotNull
        private Pom pom(@NotNull final String xml) throws IOException {
            final Path file = this.directory.resolve("pom.xml");
            Files.writeString(file, xml, StandardCharsets.UTF_8);
            return Pom.read(file);
        }
    }
}

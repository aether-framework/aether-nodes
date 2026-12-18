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

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable view of the portions of a Maven POM used by repository checks.
 *
 * <p>Only direct children are interpreted for Maven structure. Dependency exclusions and plugin dependencies therefore
 * cannot be mistaken for project dependencies. XML parsing disables document types and entity expansion. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Pom {

    /**
     * Framework Maven group used to resolve the two parent-group property spellings.
     */
    private static final String NODES_GROUP = "de.splatgames.aether.nodes";

    /**
     * Source POM path.
     */
    private final Path file;

    /**
     * Direct project name, when present.
     */
    private final String name;

    /**
     * Direct project description, when present.
     */
    private final String description;

    /**
     * Direct project group id, when present.
     */
    private final String groupId;

    /**
     * Direct project artifact id, when present.
     */
    private final String artifactId;

    /**
     * Direct project version, when present.
     */
    private final String version;

    /**
     * Parent project group id, when present.
     */
    private final String parentGroupId;

    /**
     * Parent project artifact id, when present.
     */
    private final String parentArtifactId;

    /**
     * Parent project version, when present.
     */
    private final String parentVersion;

    /**
     * Direct project publication URL, when present.
     */
    private final String url;

    /**
     * Direct project license name, when present.
     */
    private final String licenseName;

    /**
     * Direct project license URL, when present.
     */
    private final String licenseUrl;

    /**
     * Direct project developer name, when present.
     */
    private final String developerName;

    /**
     * Direct source repository connection, when present.
     */
    private final String scmConnection;

    /**
     * Direct source repository browsing URL, when present.
     */
    private final String scmUrl;

    /**
     * Direct issue tracker URL, when present.
     */
    private final String issueUrl;

    /**
     * Direct project packaging, when present.
     */
    private final String packaging;

    /**
     * Direct project properties by element name.
     */
    private final Map<String, String> properties;

    /**
     * Modules in declaration order.
     */
    private final List<String> modules;

    /**
     * Dependencies in the checker's prescribed section order.
     */
    private final List<Dependency> dependencies;

    /**
     * Annotation processor coordinates in document order.
     */
    private final List<Coordinate> annotationProcessorPaths;

    /**
     * Searchable XML text with comments omitted.
     */
    private final String text;

    /**
     * Builds an immutable view from one parsed document.
     *
     * @param file source path
     * @param document securely parsed XML document
     */
    private Pom(@NotNull final Path file, @NotNull final Document document) {
        this.file = file;
        final Element project = document.getDocumentElement();
        this.name = childText(project, "name");
        this.description = childText(project, "description");
        this.groupId = childText(project, "groupId");
        this.artifactId = childText(project, "artifactId");
        this.version = childText(project, "version");
        final Element parent = child(project, "parent");
        this.parentGroupId = parent == null ? null : childText(parent, "groupId");
        this.parentArtifactId = parent == null ? null : childText(parent, "artifactId");
        this.parentVersion = parent == null ? null : childText(parent, "version");
        this.url = childText(project, "url");
        final Element licenses = child(project, "licenses");
        final Element license = licenses == null ? null : child(licenses, "license");
        this.licenseName = license == null ? null : childText(license, "name");
        this.licenseUrl = license == null ? null : childText(license, "url");
        final Element developers = child(project, "developers");
        final Element developer = developers == null ? null : child(developers, "developer");
        this.developerName = developer == null ? null : childText(developer, "name");
        final Element scm = child(project, "scm");
        this.scmConnection = scm == null ? null : childText(scm, "connection");
        this.scmUrl = scm == null ? null : childText(scm, "url");
        final Element issues = child(project, "issueManagement");
        this.issueUrl = issues == null ? null : childText(issues, "url");
        this.packaging = childText(project, "packaging");
        this.properties = readProperties(project);
        this.modules = readModules(project);
        this.dependencies = readDependencies(project);
        this.annotationProcessorPaths = readAnnotationProcessors(document);
        this.text = readText(document);
    }

    /**
     * Parses a Maven POM with external entities and document types disabled.
     *
     * @param file POM file to parse
     * @return immutable POM view
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalStateException if XML parser configuration or document syntax is invalid
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    @Contract("_ -> new")
    public static Pom read(@NotNull final Path file) {
        Objects.requireNonNull(file, "file");
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setExpandEntityReferences(false);
            factory.setNamespaceAware(false);
            final DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            final Document document = builder.parse(file.toFile());
            return new Pom(file, document);
        } catch (final ParserConfigurationException | SAXException exception) {
            throw new IllegalStateException("cannot parse " + file, exception);
        } catch (final IOException exception) {
            throw new UncheckedIOException("cannot read " + file, exception);
        }
    }

    /**
     * Returns the source POM path.
     *
     * @return path supplied to {@link #read(Path)}
     */
    @NotNull
    public Path file() {
        return this.file;
    }

    /**
     * Returns the direct project name.
     *
     * @return stripped project name, or {@code null} when absent
     */
    @Nullable
    public String name() {
        return this.name;
    }

    /**
     * Returns the direct project description.
     *
     * @return stripped project description, or {@code null} when absent
     */
    @Nullable
    public String description() {
        return this.description;
    }

    /**
     * Returns the direct project group id.
     *
     * @return stripped group id, or {@code null} when absent
     */
    @Nullable
    public String groupId() {
        return this.groupId;
    }

    /**
     * Returns the direct project artifact id.
     *
     * @return stripped artifact id, or {@code null} when absent
     */
    @Nullable
    public String artifactId() {
        return this.artifactId;
    }

    /**
     * Returns the direct project version.
     *
     * @return stripped project version, or {@code null} when absent
     */
    @Nullable
    public String version() {
        return this.version;
    }

    /**
     * Returns the parent project group id.
     *
     * @return stripped parent group id, or {@code null} when no parent or group id is present
     */
    @Nullable
    public String parentGroupId() {
        return this.parentGroupId;
    }

    /**
     * Returns the parent project artifact id.
     *
     * @return stripped parent artifact id, or {@code null} when no parent or artifact id is present
     */
    @Nullable
    public String parentArtifactId() {
        return this.parentArtifactId;
    }

    /**
     * Returns the parent project version.
     *
     * @return stripped parent version, or {@code null} when no parent or version is present
     */
    @Nullable
    public String parentVersion() {
        return this.parentVersion;
    }

    /**
     * Returns the direct project publication URL.
     *
     * @return stripped project URL, or {@code null} when absent
     */
    @Nullable
    public String url() {
        return this.url;
    }

    /**
     * Returns the direct project license name.
     *
     * @return stripped first license name, or {@code null} when absent
     */
    @Nullable
    public String licenseName() {
        return this.licenseName;
    }

    /**
     * Returns the direct project license URL.
     *
     * @return stripped first license URL, or {@code null} when absent
     */
    @Nullable
    public String licenseUrl() {
        return this.licenseUrl;
    }

    /**
     * Returns the direct project developer name.
     *
     * @return stripped first developer name, or {@code null} when absent
     */
    @Nullable
    public String developerName() {
        return this.developerName;
    }

    /**
     * Returns the direct source repository connection.
     *
     * @return stripped {@code scm} connection, or {@code null} when absent
     */
    @Nullable
    public String scmConnection() {
        return this.scmConnection;
    }

    /**
     * Returns the direct source repository browsing URL.
     *
     * @return stripped {@code scm} URL, or {@code null} when absent
     */
    @Nullable
    public String scmUrl() {
        return this.scmUrl;
    }

    /**
     * Returns the direct issue tracker URL.
     *
     * @return stripped {@code issueManagement} URL, or {@code null} when absent
     */
    @Nullable
    public String issueUrl() {
        return this.issueUrl;
    }

    /**
     * Returns the direct project packaging.
     *
     * @return stripped packaging, or {@code null} when absent
     */
    @Nullable
    public String packaging() {
        return this.packaging;
    }

    /**
     * Returns a direct project property.
     *
     * @param name property element name
     * @return stripped property value, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public String property(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.properties.get(name);
    }

    /**
     * Returns declared reactor modules in POM order.
     *
     * @return unmodifiable module names with surrounding whitespace stripped
     */
    @NotNull
    public @Unmodifiable List<String> modules() {
        return this.modules;
    }

    /**
     * Returns project and profile dependencies in deterministic section order.
     *
     * @return unmodifiable dependency descriptions
     */
    @NotNull
    public @Unmodifiable List<Dependency> dependencies() {
        return this.dependencies;
    }

    /**
     * Returns every configured annotation processor path in document order.
     *
     * @return unmodifiable processor coordinates
     */
    @NotNull
    public @Unmodifiable List<Coordinate> annotationProcessorPaths() {
        return this.annotationProcessorPaths;
    }

    /**
     * Returns XML text and attribute values with XML comments omitted.
     *
     * @return newline-separated searchable values in document order
     */
    @NotNull
    public String text() {
        return this.text;
    }

    /**
     * Reads direct project properties without interpreting Maven expressions.
     *
     * @param project project root element
     * @return immutable property map
     */
    @NotNull
    private static Map<String, String> readProperties(@NotNull final Element project) {
        final Element properties = child(project, "properties");
        if (properties == null) {
            return Map.of();
        }
        final Map<String, String> result = new LinkedHashMap<>();
        final NodeList nodes = properties.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof final Element element) {
                result.put(element.getTagName(), element.getTextContent().strip());
            }
        }
        return Map.copyOf(result);
    }

    /**
     * Reads module declarations from the direct modules section.
     *
     * @param project project root element
     * @return immutable module list
     */
    @NotNull
    private static List<String> readModules(@NotNull final Element project) {
        final Element modules = child(project, "modules");
        if (modules == null) {
            return List.of();
        }
        final List<String> result = new ArrayList<>();
        for (final Element module : children(modules, "module")) {
            result.add(module.getTextContent().strip());
        }
        return List.copyOf(result);
    }

    /**
     * Reads dependencies from project sections followed by each profile's sections.
     *
     * @param project project root element
     * @return immutable ordered dependency list
     */
    @NotNull
    private static List<Dependency> readDependencies(@NotNull final Element project) {
        final List<Dependency> result = new ArrayList<>();
        addDependencies(project, result);
        final Element profiles = child(project, "profiles");
        if (profiles != null) {
            for (final Element profile : children(profiles, "profile")) {
                addDependencies(profile, result);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Adds dependencies and managed dependencies directly below one project-like element.
     *
     * @param parent project or profile element
     * @param result destination in contract order
     */
    private static void addDependencies(@NotNull final Element parent, @NotNull final List<Dependency> result) {
        final Element direct = child(parent, "dependencies");
        if (direct != null) {
            addDependencyElements(direct, Section.DEPENDENCIES, result);
        }
        final Element management = child(parent, "dependencyManagement");
        final Element managed = management == null ? null : child(management, "dependencies");
        if (managed != null) {
            addDependencyElements(managed, Section.DEPENDENCY_MANAGEMENT, result);
        }
    }

    /**
     * Converts direct dependency children to immutable value records.
     *
     * @param dependencies enclosing dependencies element
     * @param section owning POM section
     * @param result destination list
     */
    private static void addDependencyElements(@NotNull final Element dependencies, @NotNull final Section section,
                                              @NotNull final List<Dependency> result) {
        for (final Element dependency : children(dependencies, "dependency")) {
            final String rawGroup = valueOrDefault(childText(dependency, "groupId"), "");
            final String group = "${project.groupId}".equals(rawGroup) || "${project.parent.groupId}".equals(rawGroup)
                    ? NODES_GROUP : rawGroup;
            result.add(new Dependency(
                    group,
                    valueOrDefault(childText(dependency, "artifactId"), ""),
                    valueOrDefault(childText(dependency, "scope"), "compile"),
                    valueOrDefault(childText(dependency, "type"), "jar"),
                    section));
        }
    }

    /**
     * Reads processor paths from every matching element, including plugin management.
     *
     * @param document parsed POM document
     * @return immutable processor coordinate list
     */
    @NotNull
    private static List<Coordinate> readAnnotationProcessors(@NotNull final Document document) {
        final List<Coordinate> result = new ArrayList<>();
        final NodeList containers = document.getElementsByTagName("annotationProcessorPaths");
        for (int index = 0; index < containers.getLength(); index++) {
            final Node node = containers.item(index);
            if (node instanceof final Element container) {
                for (final Element path : children(container, "path")) {
                    result.add(new Coordinate(
                            valueOrDefault(childText(path, "groupId"), ""),
                            valueOrDefault(childText(path, "artifactId"), "")));
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Collects searchable text iteratively while excluding complete comment subtrees.
     *
     * @param document parsed POM document
     * @return newline-separated text and attribute values
     */
    @NotNull
    private static String readText(@NotNull final Document document) {
        final List<String> values = new ArrayList<>();
        final Deque<Node> pending = new ArrayDeque<>();
        pending.push(document);
        while (!pending.isEmpty()) {
            final Node node = pending.pop();
            if (node.getNodeType() == Node.COMMENT_NODE) {
                continue;
            }
            if (node.getNodeType() == Node.TEXT_NODE || node.getNodeType() == Node.CDATA_SECTION_NODE) {
                final String value = node.getNodeValue().strip();
                if (!value.isEmpty()) {
                    values.add(value);
                }
            }
            if (node instanceof final Element element) {
                final NamedNodeMap attributes = element.getAttributes();
                for (int index = 0; index < attributes.getLength(); index++) {
                    final String value = attributes.item(index).getNodeValue().strip();
                    if (!value.isEmpty()) {
                        values.add(value);
                    }
                }
            }
            final NodeList children = node.getChildNodes();
            for (int index = children.getLength() - 1; index >= 0; index--) {
                pending.push(children.item(index));
            }
        }
        return String.join("\n", values);
    }

    /**
     * Returns a fallback when a direct child is absent.
     *
     * @param value optional child text
     * @param fallback fallback value
     * @return child text or fallback
     */
    @NotNull
    private static String valueOrDefault(@Nullable final String value, @NotNull final String fallback) {
        return value == null ? fallback : value;
    }

    /**
     * Finds the first direct child element with a given name.
     *
     * @param parent parent element
     * @param name element name
     * @return matching child or {@code null}
     */
    @Nullable
    private static Element child(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> matches = children(parent, name);
        return matches.isEmpty() ? null : matches.getFirst();
    }

    /**
     * Returns stripped text of a direct child.
     *
     * @param parent parent element
     * @param name element name
     * @return stripped text or {@code null}
     */
    @Nullable
    private static String childText(@NotNull final Element parent, @NotNull final String name) {
        final Element element = child(parent, name);
        return element == null ? null : element.getTextContent().strip();
    }

    /**
     * Finds all direct child elements with a given name.
     *
     * @param parent parent element
     * @param name element name
     * @return mutable list local to the parser operation
     */
    @NotNull
    private static List<Element> children(@NotNull final Element parent, @NotNull final String name) {
        final List<Element> matches = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node instanceof final Element element && name.equals(element.getTagName())) {
                matches.add(element);
            }
        }
        return matches;
    }

    /**
     * Describes one project dependency declaration.
     *
     * @param groupId dependency group id, possibly an unresolved Maven expression
     * @param artifactId dependency artifact id
     * @param scope explicit or defaulted dependency scope
     * @param type explicit or defaulted dependency type
     * @param section section that owns the declaration
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Dependency(@NotNull String groupId, @NotNull String artifactId, @NotNull String scope,
                             @NotNull String type, @NotNull Section section) {

        /**
         * Rejects null record components at construction.
         *
         * @param groupId dependency group id
         * @param artifactId dependency artifact id
         * @param scope dependency scope
         * @param type dependency type
         * @param section owning POM section
         * @throws NullPointerException if any component is {@code null}
         */
        public Dependency {
            Objects.requireNonNull(groupId, "groupId");
            Objects.requireNonNull(artifactId, "artifactId");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(section, "section");
        }
    }

    /**
     * Identifies the project section containing a dependency.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Section {

        /**
         * Direct project or profile dependencies.
         */
        DEPENDENCIES,

        /**
         * Managed project or profile dependencies.
         */
        DEPENDENCY_MANAGEMENT
    }

    /**
     * Identifies one Maven coordinate without a version.
     *
     * @param groupId coordinate group id
     * @param artifactId coordinate artifact id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Coordinate(@NotNull String groupId, @NotNull String artifactId) {

        /**
         * Rejects null record components at construction.
         *
         * @param groupId coordinate group id
         * @param artifactId coordinate artifact id
         * @throws NullPointerException if either component is {@code null}
         */
        public Coordinate {
            Objects.requireNonNull(groupId, "groupId");
            Objects.requireNonNull(artifactId, "artifactId");
        }
    }
}

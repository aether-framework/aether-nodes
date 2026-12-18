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

import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Builds minimal repository trees for architecture-checker self-tests.
 *
 * <p>A builder writes only below its supplied test directory. Module declaration order and file contents are preserved
 * exactly. Builders are mutable, confined to one test thread and single-use.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SyntheticRepository {

    /**
     * Common artifact prefix used for automatic module names.
     */
    private static final String ARTIFACT_PREFIX = "aether-nodes-";

    /**
     * Prevents utility-class instantiation.
     *
     * @throws AssertionError always
     */
    private SyntheticRepository() {
        throw new AssertionError("no instances");
    }

    /**
     * Starts a single-use repository builder rooted at a test directory.
     *
     * @param directory directory that will contain the synthetic root POM
     * @return new mutable builder
     * @throws NullPointerException if {@code directory} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    @Contract("_ -> new")
    public static Builder in(@NotNull final Path directory) {
        return new Builder(Objects.requireNonNull(directory, "directory"));
    }

    /**
     * Collects synthetic modules and files before writing one repository tree.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Root directory receiving all generated files.
         */
        private final Path directory;

        /**
         * Modules in declaration order, including their extra POM fragments.
         */
        private final List<ModuleEntry> modules = new ArrayList<>();

        /**
         * Arbitrary files in call order.
         */
        private final Map<String, String> files = new LinkedHashMap<>();

        /**
         * XML appended to the root project before its closing tag.
         */
        private final StringBuilder rootPomExtra = new StringBuilder();

        /**
         * Guards the single-use write operation.
         */
        private boolean built;

        /**
         * Creates an empty builder for a test-owned directory.
         *
         * @param directory output directory
         */
        private Builder(@NotNull final Path directory) {
            this.directory = directory.toAbsolutePath().normalize();
        }

        /**
         * Declares a module with no additional POM content.
         *
         * @param artifactId full module artifact id and directory name
         * @return the same builder
         * @throws NullPointerException if {@code artifactId} is {@code null}
         */
        @NotNull
        @CheckReturnValue
        @Contract("_ -> this")
        public Builder module(@NotNull final String artifactId) {
            return this.module(artifactId, "");
        }

        /**
         * Declares a module and appends an XML fragment to its generated POM.
         *
         * @param artifactId full module artifact id and directory name
         * @param extraPomXml XML inserted after generated properties
         * @return the same builder
         * @throws NullPointerException if either parameter is {@code null}
         */
        @NotNull
        @CheckReturnValue
        @Contract("_, _ -> this")
        public Builder module(@NotNull final String artifactId, @NotNull final String extraPomXml) {
            this.modules.add(new ModuleEntry(
                    Objects.requireNonNull(artifactId, "artifactId"),
                    Objects.requireNonNull(extraPomXml, "extraPomXml")));
            return this;
        }

        /**
         * Adds or replaces a file whose content is written verbatim as UTF-8.
         *
         * @param relativePath path below the synthetic repository root
         * @param content exact file content
         * @return the same builder
         * @throws NullPointerException if either parameter is {@code null}
         */
        @NotNull
        @CheckReturnValue
        @Contract("_, _ -> this")
        public Builder file(@NotNull final String relativePath, @NotNull final String content) {
            this.files.put(
                    Objects.requireNonNull(relativePath, "relativePath"),
                    Objects.requireNonNull(content, "content"));
            return this;
        }

        /**
         * Appends XML inside the generated root project.
         *
         * @param xml root-POM fragment
         * @return the same builder
         * @throws NullPointerException if {@code xml} is {@code null}
         */
        @NotNull
        @CheckReturnValue
        @Contract("_ -> this")
        public Builder rootPomExtra(@NotNull final String xml) {
            this.rootPomExtra.append(Objects.requireNonNull(xml, "xml"));
            return this;
        }

        /**
         * Writes the configured repository and opens it for checking.
         *
         * @return validated repository view
         * @throws IllegalStateException if the builder has already written a repository
         * @throws IllegalArgumentException if a module or file path escapes the test-owned directory
         * @throws UncheckedIOException if any directory or file cannot be written
         */
        @NotNull
        public Repository build() {
            if (this.built) {
                throw new IllegalStateException("repository already built");
            }
            this.built = true;
            try {
                Files.createDirectories(this.directory);
                write(this.resolveWithin("pom.xml"), this.rootPom());
                for (final ModuleEntry module : this.modules) {
                    write(this.resolveWithin(module.artifactId() + "/pom.xml"), modulePom(module));
                }
                for (final Map.Entry<String, String> file : this.files.entrySet()) {
                    write(this.resolveWithin(file.getKey()), file.getValue());
                }
            } catch (final IOException exception) {
                throw new UncheckedIOException("cannot build synthetic repository at " + this.directory, exception);
            }
            return Repository.at(this.directory);
        }

        /**
         * Resolves a generated path while confining all writes to the test-owned directory.
         *
         * @param relativePath configured relative output path
         * @return normalized path below the builder directory
         * @throws IllegalArgumentException if the path is absolute or escapes the builder directory
         */
        @NotNull
        private Path resolveWithin(@NotNull final String relativePath) {
            final Path configured = Path.of(relativePath);
            final Path resolved = this.directory.resolve(configured).normalize();
            if (configured.isAbsolute() || !resolved.startsWith(this.directory)) {
                throw new IllegalArgumentException("path escapes synthetic repository: " + relativePath);
            }
            return resolved;
        }

        /**
         * Renders the generated root POM with module entries in call order.
         *
         * @return complete root POM XML
         */
        @NotNull
        private String rootPom() {
            final StringBuilder xml = new StringBuilder();
            xml.append("<project><modelVersion>4.0.0</modelVersion>")
                    .append("<artifactId>aether-nodes-parent</artifactId><packaging>pom</packaging><modules>");
            for (final ModuleEntry module : this.modules) {
                xml.append("<module>").append(module.artifactId()).append("</module>");
            }
            xml.append("</modules>").append(this.rootPomExtra).append("</project>");
            return xml.toString();
        }

        /**
         * Renders one generated module POM.
         *
         * @param module module declaration
         * @return complete module POM XML
         */
        @NotNull
        private static String modulePom(@NotNull final ModuleEntry module) {
            return "<project><artifactId>" + module.artifactId() + "</artifactId><properties>"
                    + "<aether.automatic.module.name>" + automaticModuleName(module.artifactId())
                    + "</aether.automatic.module.name></properties>" + module.extraPomXml() + "</project>";
        }

        /**
         * Writes one UTF-8 file after creating its parent directory.
         *
         * @param file output file
         * @param content exact content
         * @throws IOException if directory creation or writing fails
         */
        private static void write(@NotNull final Path file, @NotNull final String content) throws IOException {
            final Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, content, StandardCharsets.UTF_8);
        }

        /**
         * Derives the manifest module name expected for an artifact.
         *
         * @param artifactId full artifact id
         * @return automatic module name
         * @throws IllegalArgumentException if the artifact id lacks the common prefix
         */
        @NotNull
        private static String automaticModuleName(@NotNull final String artifactId) {
            if (!artifactId.startsWith(ARTIFACT_PREFIX)) {
                throw new IllegalArgumentException("artifact id does not start with " + ARTIFACT_PREFIX + ": "
                        + artifactId);
            }
            final String suffix = artifactId.substring(ARTIFACT_PREFIX.length())
                    .replace('-', '.')
                    .toLowerCase(Locale.ROOT);
            if ("architecture.tests".equals(suffix)) {
                return ModuleMap.NODES_PACKAGE + ".architecture.tests";
            }
            if ("architecture-tests".equals(artifactId.substring(ARTIFACT_PREFIX.length()))) {
                return ModuleMap.NODES_PACKAGE + ".architecture.tests";
            }
            return ModuleMap.NODES_PACKAGE + "." + suffix;
        }
    }

    /**
     * Stores one module declaration and its raw extra POM XML.
     *
     * @param artifactId full module artifact id
     * @param extraPomXml raw XML appended to the generated module POM
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ModuleEntry(@NotNull String artifactId, @NotNull String extraPomXml) {
    }
}

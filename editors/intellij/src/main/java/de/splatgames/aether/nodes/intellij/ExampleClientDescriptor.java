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

package de.splatgames.aether.nodes.intellij;

import com.intellij.execution.ExecutionException;
import com.intellij.execution.configurations.GeneralCommandLine;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.platform.lsp.api.ProjectWideLspClientDescriptor;
import com.intellij.util.EnvironmentUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.FileNotFoundException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

/**
 * Describes the project-wide configuration language client and its server process.
 *
 * <p>Support depends only on a file's extension because the platform may cache the answer and users may remap the file
 * type. The default descriptor supplies standard-I/O communication, the lower-cased extension as the language
 * identifier, standard initialization and the platform's normal feature handling.
 *
 * <p>An adapted plugin can override the communication channel for socket transport or the descriptor customization
 * members for initialization options and feature switches. Several customization signatures expose platform-bundled
 * LSP4J types; the repository template intentionally leaves those members at their defaults.
 *
 * <p>Instances carry the immutable project roots held by the platform descriptor and the extension-provided plugin
 * directory. They are safe for the platform's concurrent client queries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExampleLspIntegrationProvider
 * @see ProjectWideLspClientDescriptor
 */
final class ExampleClientDescriptor extends ProjectWideLspClientDescriptor {

    /**
     * Directory holding the installed plugin, provided by the extension framework when available.
     */
    @Nullable
    private final Path pluginDirectory;

    /**
     * Creates a project-wide descriptor presented under the configured display name.
     *
     * @param project project whose base directories become the language-server roots
     * @param pluginDirectory directory holding the installed plugin, or {@code null} when it is unavailable
     * @throws NullPointerException if {@code project} is {@code null}
     */
    ExampleClientDescriptor(@NotNull final Project project, @Nullable final Path pluginDirectory) {
        super(Objects.requireNonNull(project, "project"), ExampleIdentity.DISPLAY_NAME);
        this.pluginDirectory = pluginDirectory;
    }

    /**
     * Tests support by extension without consulting mutable file-type associations or process configuration.
     *
     * @param file file considered by the LSP client manager
     * @return {@code true} when the extension is {@code conf}, compared without ASCII case distinctions
     * @throws NullPointerException if {@code file} is {@code null}
     */
    static boolean supports(@NotNull final VirtualFile file) {
        Objects.requireNonNull(file, "file");
        final String extension = file.getExtension();
        return extension != null && ExampleIdentity.FILE_EXTENSION.equalsIgnoreCase(extension);
    }

    /**
     * Tests whether the configuration language server handles a file.
     *
     * @param file file considered by the LSP client manager
     * @return {@code true} when the file has the configured extension, independent of its assigned file type
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @Override
    public boolean isSupportedFile(@NotNull final VirtualFile file) {
        return supports(file);
    }

    /**
     * Creates the Java command that launches the bundled or explicitly configured server over standard I/O.
     *
     * <p>The IDE runtime supplies Java unless {@code AETHER_NODES_CONF_JAVA_HOME} is non-blank. The bundled jar is used
     * unless {@code AETHER_NODES_CONF_SERVER_JAR} is non-blank. The extension framework supplies the installed-plugin
     * directory without relying on internal platform APIs. Invalid overrides fail visibly and never fall back.
     *
     * @return a command line containing Java, {@code -jar}, the server jar and {@code --stdio}
     * @throws ExecutionException if the selected Java executable or language-server jar is missing or invalid
     */
    @Override
    @NotNull
    public GeneralCommandLine createCommandLine() throws ExecutionException {
        final String configuredHome = EnvironmentUtil.getValue(ExampleIdentity.JAVA_HOME_VARIABLE);
        final String configuredJar = EnvironmentUtil.getValue(ExampleIdentity.SERVER_JAR_VARIABLE);
        final String runtimeHome = System.getProperty("java.home");
        final Path pluginDirectory = this.pluginDirectory;
        final boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
        try {
            final Path java = ExampleServerLocation.javaExecutable(configuredHome, runtimeHome, windows);
            final Path jar = ExampleServerLocation.serverJar(configuredJar, pluginDirectory);
            return new GeneralCommandLine(ExampleServerLocation.command(java, jar));
        } catch (final FileNotFoundException exception) {
            throw new ExecutionException(exception.getMessage());
        }
    }
}

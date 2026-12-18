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

import org.jetbrains.annotations.NotNull;

/**
 * Collects the language-specific identity values that an author changes when copying the template.
 *
 * <p>The corresponding literals in {@code plugin.xml} and {@code build.gradle.kts} must be changed at the same time.
 * The constants are immutable and safe to read from any thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExampleClientDescriptor
 */
final class ExampleIdentity {

    /**
     * Plugin identifier shared with the descriptor and installation lookup.
     */
    @NotNull
    static final String PLUGIN_ID = "de.splatgames.aether.nodes.intellij";

    /**
     * Name shown for the file type and in the Language Services widget.
     */
    @NotNull
    static final String DISPLAY_NAME = "Conf";

    /**
     * File extension and default Language Server Protocol language identifier.
     */
    @NotNull
    static final String FILE_EXTENSION = "conf";

    /**
     * File name of the bundled executable language-server jar.
     */
    @NotNull
    static final String SERVER_JAR_NAME = "aether-nodes-examples-conf-server.jar";

    /**
     * Directory containing the server below the plugin installation directory.
     */
    @NotNull
    static final String SERVER_DIRECTORY = "server";

    /**
     * Environment variable that overrides the bundled language-server jar.
     */
    @NotNull
    static final String SERVER_JAR_VARIABLE = "AETHER_NODES_CONF_SERVER_JAR";

    /**
     * Environment variable that overrides the IDE runtime used to launch the server.
     */
    @NotNull
    static final String JAVA_HOME_VARIABLE = "AETHER_NODES_CONF_JAVA_HOME";

    /**
     * Prevents construction of the constants holder.
     */
    private ExampleIdentity() {
    }
}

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

package de.splatgames.aether.nodes.process.isolation;

import org.jetbrains.annotations.NotNull;

/**
 * Prints worker JVM memory, locale, sanitized-variable presence, and arguments to standard error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EnvProbeMain {

    /**
     * Prevents fixture construction.
     */
    private EnvProbeMain() {
    }

    /**
     * Emits deterministic key-value probe lines and returns normally.
     *
     * @param arguments launcher arguments after the main class
     */
    public static void main(@NotNull final String @NotNull [] arguments) {
        System.err.println("maxMemory=" + Runtime.getRuntime().maxMemory());
        System.err.println("LC_ALL=" + System.getenv("LC_ALL"));
        System.err.println("sun.jnu.encoding=" + System.getProperty("sun.jnu.encoding"));
        System.err.println("JAVA_TOOL_OPTIONS=" + System.getenv().containsKey("JAVA_TOOL_OPTIONS"));
        System.err.println("JDK_JAVA_OPTIONS=" + System.getenv().containsKey("JDK_JAVA_OPTIONS"));
        System.err.println("_JAVA_OPTIONS=" + System.getenv().containsKey("_JAVA_OPTIONS"));
        System.err.println("CLASSPATH=" + System.getenv().containsKey("CLASSPATH"));
        for (int index = 0; index < arguments.length; index++) {
            System.err.println("arg." + index + '=' + arguments[index]);
        }
    }
}

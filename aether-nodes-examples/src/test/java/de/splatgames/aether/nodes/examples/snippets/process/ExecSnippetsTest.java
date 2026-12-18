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

package de.splatgames.aether.nodes.examples.snippets.process;

import de.splatgames.aether.nodes.process.exec.Command;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies every compiled process execution snippet against the current test JVM.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExecSnippetsTest {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("runTool returns the Java version banner")
    void runToolReturnsVersionBanner() {
        assertTrue(
                ExecSnippets.runTool(javaExecutable()).matches("(openjdk|java) version \".*"),
                "the first stderr line is a Java version banner");
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("boundedRun reports a successful direct exit")
    void boundedRunReportsExit() {
        assertEquals("exited 0", ExecSnippets.boundedRun(javaExecutable()));
        final String missing = Path.of("missing-aether-program").toAbsolutePath().toString();
        assertEquals("not started: PROGRAM_NOT_FOUND", ExecSnippets.boundedRun(missing));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("startAndAwait reports the settled outcome value")
    void startAndAwaitReportsOutcome() {
        assertEquals("exit Exited[code=0]", ExecSnippets.startAndAwait(javaExecutable()));
    }

    @Test
    @DisplayName("allowWindowsShellScript builds an explicit trusted-script command without launching it")
    void buildsTrustedScriptCommand() {
        final Command command = ExecSnippets.allowWindowsShellScript("trusted.bat");
        assertTrue(command.windowsShellScriptAllowed(), "the command carries the explicit Windows script opt-in");
    }

    /**
     * Resolves the executable of the current test JVM.
     *
     * @return absolute executable spelling
     */
    @NotNull
    private static String javaExecutable() {
        final String executable = System.getProperty("os.name", "").startsWith("Windows") ? "java.exe" : "java";
        return Path.of(System.getProperty("java.home"), "bin", executable).toAbsolutePath().normalize().toString();
    }
}

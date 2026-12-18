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

package de.splatgames.aether.nodes.examples.snippets.driver;

import de.splatgames.aether.nodes.driver.CompilerDriver;
import de.splatgames.aether.nodes.driver.ExitCode;
import de.splatgames.aether.nodes.driver.cli.StandardOptions;
import de.splatgames.aether.nodes.driver.watch.WatchOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Executes every non-terminating compiler-driver snippet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class DriverSnippetsTest {

    @Test
    @DisplayName("builds simple and configured facade examples")
    void buildsDrivers() {
        final CompilerDriver simple = DriverSnippets.simpleCompilerDriver();
        final CompilerDriver configured = DriverSnippets.configuredCompilerDriver();
        final CompilerDriver watched = DriverSnippets.watchOptionsDriver(
                DriverSnippets.compilerIdentityOf());
        final WatchOptions polling = DriverSnippets.pollingWatch();

        assertAll(
                () -> assertEquals("calc", simple.identity().language()),
                () -> assertEquals("calc", configured.identity().language()),
                () -> assertTrue(watched.options().contains(StandardOptions.WATCH)),
                () -> assertNotNull(polling.changeSource()),
                () -> assertEquals(Duration.ofMillis(50), polling.debounce()));
    }

    @Test
    @DisplayName("runs invocation, provider and identity examples")
    void runsNonMainExamples(@NotNull @TempDir final Path directory) {
        final CompilerDriver driver = DriverSnippets.simpleCompilerDriver();

        assertAll(
                () -> assertEquals(ExitCode.SUCCESS, DriverSnippets.runInvocation(driver, directory).exitCode()),
                () -> assertEquals("calc", new DriverSnippets.CalcProvider().language()),
                () -> assertEquals("calc", new DriverSnippets.CalcProvider().create().identity().language()),
                () -> assertEquals("calc", DriverSnippets.compilerIdentityOf().language()));
    }
}

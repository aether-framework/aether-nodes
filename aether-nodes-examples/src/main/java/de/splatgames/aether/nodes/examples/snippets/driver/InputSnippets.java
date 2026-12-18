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

import de.splatgames.aether.nodes.driver.input.Glob;
import de.splatgames.aether.nodes.driver.input.GlobOptions;
import de.splatgames.aether.nodes.driver.input.GlobResult;
import de.splatgames.aether.nodes.driver.input.InputScanner;
import de.splatgames.aether.nodes.driver.input.ScanResult;
import de.splatgames.aether.nodes.driver.input.ScannedUnit;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * Supplies complete source-scanning and portable-glob examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InputSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private InputSnippets() {
    }

    /**
     * Scans a conventional source directory for calculator-language files.
     *
     * @param workingDirectory project directory containing {@code src}
     * @return unit wire identities, or the first error message
     */
    @NotNull
    public static List<String> scanSources(@NotNull final Path workingDirectory) {
        // @formatter:off
        // @start region="scanSources"
        final ScanResult result = InputScanner.extensions(".calc")
                .scan(List.of(Path.of("src")), workingDirectory);
        if (result.hasErrors()) {
            return List.of(result.diagnostics().all().stream()
                    .filter(diagnostic -> diagnostic.severity().isError())
                    .findFirst()
                    .orElseThrow()
                    .message().toPlainString());
        }
        return result.units().stream()
                .map(ScannedUnit::id)
                .map(id -> id.toWire())
                .toList();
        // @end
        // @formatter:on
    }

    /**
     * Compiles and tries one anchored portable glob without throwing for malformed text.
     *
     * @param pattern user-supplied glob pattern
     * @return the match result, or the invalid-pattern message
     */
    @NotNull
    public static String compileGlob(@NotNull final String pattern) {
        // @formatter:off
        // @start region="compileGlob"
        final GlobResult result = Glob.compile(pattern, GlobOptions.defaults());
        if (result.isValid()) {
            return Boolean.toString(result.glob().matches("src/a/Main.calc"));
        }
        return result.problem().message().toPlainString();
        // @end
        // @formatter:on
    }
}

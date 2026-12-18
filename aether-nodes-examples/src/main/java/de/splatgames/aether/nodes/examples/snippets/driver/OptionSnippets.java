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

import de.splatgames.aether.nodes.driver.cache.Digest;
import de.splatgames.aether.nodes.driver.cache.KeyWriter;
import de.splatgames.aether.nodes.driver.cli.OptionKey;
import de.splatgames.aether.nodes.driver.cli.OptionSet;
import de.splatgames.aether.nodes.driver.cli.ParseOutcome;
import de.splatgames.aether.nodes.driver.cli.ParsedOptions;
import de.splatgames.aether.nodes.driver.cli.ValueParser;
import de.splatgames.aether.nodes.driver.input.UnitId;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Supplies complete typed-option declaration, parsing, and action-key examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OptionSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private OptionSnippets() {
    }

    /**
     * Declares one language-specific option beside the standard driver options.
     *
     * @return immutable option set containing the declaration
     */
    @NotNull
    public static OptionSet declareOptionKeys() {
        // @formatter:off
        // @start region="declareOptionKeys"
        final OptionKey<Integer> level = OptionKey.value("--opt-level", ValueParser.integer(0, 3))
                .adjacentShort('O')
                .metavar("level")
                .defaultValue(0)
                .help("optimisation level")
                .build();
        final OptionSet options = OptionSet.builder()
                .addAll(OptionSet.standard())
                .add(level)
                .build();
        // @end
        // @formatter:on
        return options;
    }

    /**
     * Parses one command line and exhaustively handles every outcome category.
     *
     * @param args command-line arguments
     * @param environment environment variables
     * @param workingDirectory argument-file base directory
     * @return compact result text for the example
     */
    @NotNull
    public static String parseCommandLine(@NotNull final List<String> args,
            @NotNull final Map<String, String> environment,
            @NotNull final Path workingDirectory) {
        // @formatter:off
        // @start region="parseCommandLine"
        final OptionKey<Integer> level = OptionKey.value("--opt-level", ValueParser.integer(0, 3))
                .adjacentShort('O')
                .metavar("level")
                .defaultValue(0)
                .help("optimisation level")
                .build();
        final OptionSet options = OptionSet.builder()
                .addAll(OptionSet.standard())
                .add(level)
                .build();
        final ParseOutcome outcome = options.parse(args, environment, workingDirectory, null);
        return switch (outcome) {
            case ParseOutcome.Parsed parsed ->
                    "level " + parsed.options().get(level) + " inputs " + parsed.options().operands();
            case ParseOutcome.Help help -> "help " + help.level();
            case ParseOutcome.Version _ -> "version";
            case ParseOutcome.Explain explain -> "explain " + explain.code();
            case ParseOutcome.Invalid invalid -> invalid.diagnostics().get(0).message().toPlainString();
        };
        // @end
        // @formatter:on
    }

    /**
     * Computes a deterministic action key from a unit, source bytes, and tracked options.
     *
     * @param bytes source bytes
     * @param options parsed driver options
     * @return lower-case SHA-256 action-key hex
     */
    @NotNull
    public static String computeActionKey(@NotNull final byte @NotNull [] bytes,
            @NotNull final ParsedOptions options) {
        // @formatter:off
        // @start region="computeActionKey"
        final KeyWriter key = KeyWriter.start("example/compile/v1")
                .put("unit", UnitId.parse("src:main.calc").toWire())
                .put("source", Digest.of(bytes));
        options.writeTracked(key);
        return key.finish().digest().toHex();
        // @end
        // @formatter:on
    }
}

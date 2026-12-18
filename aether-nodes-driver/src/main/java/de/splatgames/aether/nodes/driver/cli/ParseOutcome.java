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

package de.splatgames.aether.nodes.driver.cli;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Represents an ordinary parsed command line, an information request, or invalid input.
 *
 * <p>Every case carries all successfully parsed options, including an invalid case. A caller can therefore honor valid
 * diagnostic presentation options while reporting usage failures without reparsing. Required-option and conflict checks
 * do not block help, version, or explanation outcomes. Values are immutable and thread-safe. The outcome set is closed.
 *
 * <h2>Exhaustive handling</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=parseCommandLine :
 * final OptionKey<Integer> level = OptionKey.value("--opt-level", ValueParser.integer(0, 3))
 *         .adjacentShort('O')
 *         .metavar("level")
 *         .defaultValue(0)
 *         .help("optimisation level")
 *         .build();
 * final OptionSet options = OptionSet.builder()
 *         .addAll(OptionSet.standard())
 *         .add(level)
 *         .build();
 * final ParseOutcome outcome = options.parse(args, environment, workingDirectory, null);
 * return switch (outcome) {
 *     case ParseOutcome.Parsed parsed ->
 *             "level " + parsed.options().get(level) + " inputs " + parsed.options().operands();
 *     case ParseOutcome.Help help -> "help " + help.level();
 *     case ParseOutcome.Version _ -> "version";
 *     case ParseOutcome.Explain explain -> "explain " + explain.code();
 *     case ParseOutcome.Invalid invalid -> invalid.diagnostics().get(0).message().toPlainString();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OptionSet#parse(ExpandedArguments)
 */
public sealed interface ParseOutcome permits ParseOutcome.Parsed, ParseOutcome.Help, ParseOutcome.Version,
        ParseOutcome.Explain, ParseOutcome.Invalid {

    /**
     * Returns every successfully parsed option value and operand.
     *
     * @return immutable parsed options
     */
    @NotNull
    ParsedOptions options();

    /**
     * Indicates an ordinary command line with no usage diagnostics.
     *
     * @param options parsed options and operands
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Parsed(@NotNull ParsedOptions options) implements ParseOutcome {

        /**
         * Rejects missing parsed options.
         *
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Parsed {
            Objects.requireNonNull(options, "options");
        }
    }

    /**
     * Requests command-line help at one visibility level.
     *
     * @param level requested help visibility
     * @param options parsed options and operands
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Help(@NotNull HelpVisibility level, @NotNull ParsedOptions options) implements ParseOutcome {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Help {
            Objects.requireNonNull(level, "level");
            Objects.requireNonNull(options, "options");
        }
    }

    /**
     * Requests compiler version output.
     *
     * @param options parsed options and operands
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Version(@NotNull ParsedOptions options) implements ParseOutcome {

        /**
         * Rejects missing parsed options.
         *
         * @throws NullPointerException if {@code options} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Version {
            Objects.requireNonNull(options, "options");
        }
    }

    /**
     * Requests the explanation of raw diagnostic-code text.
     *
     * <p>The text is retained without validation; the explanation command owns code syntax and lookup.
     *
     * @param code raw code text
     * @param options parsed options and operands
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Explain(@NotNull String code, @NotNull ParsedOptions options) implements ParseOutcome {

        /**
         * Rejects missing components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Explain {
            Objects.requireNonNull(code, "code");
            Objects.requireNonNull(options, "options");
        }
    }

    /**
     * Contains one or more expansion, option, required-value, or conflict diagnostics.
     *
     * <p>Values whose parsing failed are absent, so their declaration defaults remain effective.
     *
     * @param diagnostics non-empty usage diagnostics in deterministic order
     * @param options every successfully parsed value and operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Invalid(@NotNull DiagnosticList diagnostics, @NotNull ParsedOptions options) implements ParseOutcome {

        /**
         * Validates the non-empty diagnostic list and parsed options.
         *
         * @throws NullPointerException if a component is {@code null}
         * @throws IllegalArgumentException if {@code diagnostics} is empty
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Invalid {
            Objects.requireNonNull(diagnostics, "diagnostics");
            Objects.requireNonNull(options, "options");
            if (diagnostics.isEmpty()) {
                throw new IllegalArgumentException("invalid parse outcome requires at least one diagnostic");
            }
        }
    }
}

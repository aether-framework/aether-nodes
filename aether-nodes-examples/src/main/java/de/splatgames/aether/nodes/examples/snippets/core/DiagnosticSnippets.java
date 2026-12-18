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

package de.splatgames.aether.nodes.examples.snippets.core;

import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.code.CodeRegistry;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpec;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.DiagnosticException;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * Supplies complete diagnostic-model examples included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DiagnosticSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private DiagnosticSnippets() {
    }

    /**
     * Builds an anchored error with a primary label and locationless help.
     *
     * @return {@code error "expected a number" @#0:7..9 (1 note)}
     */
    @NotNull
    public static String reportError() {
        final Span span = Span.of(0, 7, 9);
        // @formatter:off
        // @start region="reportError"
        final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected a number"))
                .primary(span, "not a number")
                .help("write an integer literal")
                .build();
        return diagnostic.toString();
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="messageTemplate"
    /**
     * Template shared by producers of one structured message shape.
     */
    private static final MessageTemplate EXPECTED = MessageTemplate.of("expected {expected}, found {found}");

    /**
     * Binds code-like and ordinary text arguments to a reusable template.
     *
     * @return {@code expected `integer`, found 80:tcp}
     */
    @NotNull
    public static String messageTemplate() {
        final Message message = EXPECTED.bind(
                Arg.code("expected", "integer"),
                Arg.text("found", "80:tcp"));
        return message.toPlainString();
    }
    // @end
    // @formatter:on

    /**
     * Binds the reusable message template within documentation-page width.
     *
     * <p>Shows the same template binding as {@link #messageTemplate()} with the template declaration on its own line.
     *
     * @return {@code expected `integer`, found 80:tcp}
     */
    @NotNull
    public static String messageTemplateFill() {
        // @formatter:off
        // @start region="messageTemplateFill"
        final MessageTemplate expected =
                MessageTemplate.of("expected {expected}, found {found}");
        final Message message = expected.bind(
                Arg.code("expected", "integer"),
                Arg.text("found", "80:tcp"));
        return message.toPlainString();
        // @end
        // @formatter:on
    }

    /**
     * Declares compact specification-backed codes and binds one message.
     *
     * @return the wire id and literal bound message
     */
    @NotNull
    public static String codeDeclaration() {
        // @formatter:off
        // @start region="codeDeclaration"
        /**
         * Compact declarations used by this example.
         *
         * @author Erik Pförtner
         * @since 0.1.0
         */
        @SuppressWarnings("ImmutableEnumChecker")
        enum DeclaredCodes implements CodeDeclaration {

            /**
             * Missing-value diagnostic without a reusable template.
             */
            MISSING(CodeSpec.of("DC0001", Severity.ERROR, "missing value")),

            /**
             * Invalid-value diagnostic with one named argument.
             */
            INVALID(CodeSpec.of("DC0002", Severity.ERROR, "invalid value", "value {value} is invalid"));

            /**
             * Shared code space initialized after every constant.
             */
            @NotNull
            static final CodeSpace SPACE = CodeSpace.numeric("DC").build();

            /**
             * Immutable declaration metadata.
             */
            @NotNull
            private final CodeSpec spec;

            /**
             * Stores one immutable specification.
             *
             * @param spec the declaration metadata
             */
            DeclaredCodes(@NotNull final CodeSpec spec) {
                this.spec = spec;
            }

            /**
             * Returns the stored declaration metadata.
             *
             * @return the immutable specification
             */
            @NotNull
            @Override
            public CodeSpec spec() {
                return this.spec;
            }

            /**
             * Returns the shared code space.
             *
             * @return the declaration space
             */
            @NotNull
            @Override
            public CodeSpace space() {
                return SPACE;
            }

            /**
             * Returns the stable wire id.
             *
             * @return the specification id
             */
            @NotNull
            @Override
            public String toString() {
                return this.spec.id();
            }
        }

        final Message message = DeclaredCodes.INVALID.message(Arg.code("value", "?"));
        return DeclaredCodes.INVALID + ": " + message.toPlainString();
        // @end
        // @formatter:on
    }

    // @formatter:off
    // @start region="codeEnum"
    /**
     * Diagnostic codes emitted by the miniature configuration language.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    enum ConfigCodes implements DiagnosticCode {

        /**
         * A port value is not a valid integer.
         */
        INVALID_PORT("MC2004", Severity.ERROR, "invalid port", null),

        /**
         * A later configuration key hides an earlier key.
         */
        SHADOWED_KEY("MC3001", Severity.WARNING, "shadowed key",
                new LintInfo("shadowed-key", LintLevel.WARN, "configuration"));

        /**
         * Code-space metadata, initialized after every enum constant.
         */
        static final CodeSpace SPACE = CodeSpace.numeric("MC")
                .displayName("Mini Config")
                .build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Default severity.
         */
        @NotNull
        private final Severity severity;

        /**
         * Short stable description.
         */
        @NotNull
        private final String summary;

        /**
         * Optional lint policy.
         */
        @Nullable
        private final LintInfo lint;

        /**
         * Creates one code without touching {@link #SPACE} during enum construction.
         *
         * @param id the stable wire id
         * @param severity the default severity
         * @param summary the stable description
         * @param lint the optional lint policy
         */
        ConfigCodes(@NotNull final String id, @NotNull final Severity severity,
                    @NotNull final String summary, @Nullable final LintInfo lint) {
            this.id = id;
            this.severity = severity;
            this.summary = summary;
            this.lint = lint;
        }

        /**
         * Returns the stable wire id.
         *
         * @return this constant's id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the owning code space after enum initialization has completed.
         *
         * @return the miniature configuration code space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the default severity.
         *
         * @return this constant's severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return this.severity;
        }

        /**
         * Returns the stable description.
         *
         * @return this constant's summary
         */
        @NotNull
        @Override
        public String summary() {
            return this.summary;
        }

        /**
         * Returns optional lint policy.
         *
         * @return lint policy, or {@code null} for an unconditional diagnostic
         */
        @Nullable
        @Override
        public LintInfo lint() {
            return this.lint;
        }

        /**
         * Returns the wire representation.
         *
         * @return this constant's id
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }
    // @end
    // @formatter:on

    /**
     * Reads values from the safely initialized example code enum.
     *
     * @return {@code MC2004 shadowed-key Mini Config}
     */
    @NotNull
    public static String codeEnum() {
        return ConfigCodes.INVALID_PORT + " " + ConfigCodes.SHADOWED_KEY.lint().name()
                + " " + ConfigCodes.SPACE.displayName();
    }

    /**
     * Registers a warning code with its default lint level and finds it by lint name.
     *
     * @return the registered {@code shadowed-key} lint code
     */
    @NotNull
    public static DiagnosticCode declareLint() {
        // @formatter:off
        // @start region="declareLint"
        final CodeSpace space = CodeSpace.numeric("LC").displayName("Lint example").build();
        final LintInfo info = new LintInfo("shadowed-key", LintLevel.WARN, "configuration");
        final DiagnosticCode lint = new DiagnosticCode() {
            @NotNull
            @Override
            public String id() { return "LC0001"; }
            @NotNull
            @Override
            public CodeSpace space() { return space; }
            @NotNull
            @Override
            public Severity defaultSeverity() { return Severity.WARNING; }
            @NotNull
            @Override
            public String summary() { return "shadowed configuration key"; }
            @NotNull
            @Override
            public LintInfo lint() { return info; }
        };
        final CodeRegistry registry = CodeRegistry.builder().add(lint).build();
        return registry.findLint("shadowed-key");
        // @end
        // @formatter:on
    }

    /**
     * Builds a registry and performs numeric id and lint-group lookups.
     *
     * @return {@code MC2004 [MC3001]}
     */
    @NotNull
    public static String codeRegistry() {
        // @formatter:off
        // @start region="codeRegistry"
        final CodeRegistry registry = CodeRegistry.builder()
                .addEnum(ConfigCodes.class)
                .build();
        final DiagnosticCode found = registry.find("mc2004");
        return found + " " + registry.lints("configuration");
        // @end
        // @formatter:on
    }

    /**
     * Reads the first line of the code's committed class-path explanation.
     *
     * @return {@code # MC2004}
     */
    @NotNull
    public static String explainCode() {
        // @formatter:off
        // @start region="explainCode"
        final DiagnosticCode code = ConfigCodes.INVALID_PORT;
        final String markdown = code.space().explanation(code);
        return markdown == null ? "no explanation" : markdown.lines().findFirst().orElse("");
        // @end
        // @formatter:on
    }

    /**
     * Attaches one machine-applicable replacement alternative to an error.
     *
     * @return {@code error "invalid port" @#0:7..9 (1 suggestion)}
     */
    @NotNull
    public static String suggestFix() {
        final Span span = Span.of(0, 7, 9);
        // @formatter:off
        // @start region="suggestFix"
        final Suggestion suggestion = Suggestion.of(
                Message.text("replace with an integer"),
                Applicability.MACHINE_APPLICABLE,
                List.of(TextEdit.replace(span, "80")));
        return Diagnostic.error(span, "invalid port")
                .withSuggestions(List.of(suggestion))
                .toString();
        // @end
        // @formatter:on
    }

    /**
     * Chooses the nearest name and ranks accepted candidates deterministically.
     *
     * @return {@code port [port]}
     */
    @NotNull
    public static String didYouMean() {
        // @formatter:off
        // @start region="didYouMean"
        final String best = EditDistance.bestMatch("prot", List.of("port", "protocol"));
        final List<String> ranked = EditDistance.rank(
                "prot", List.of("protocol", "port", "host"), value -> value, 2);
        return best + " " + ranked;
        // @end
        // @formatter:on
    }

    /**
     * Converts an error batch into an eager one-line exception at an embedding boundary.
     *
     * @return {@code config.mc:1:8: error: invalid port}
     */
    @NotNull
    public static String failFast() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("config.mc", "port = xx\n"));
        final Span span = unit.span(7, 9);
        // @formatter:off
        // @start region="failFast"
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(
                Diagnostic.error(span, "invalid port")));
        try {
            diagnostics.throwIfErrors(sources);
            return "ok";
        } catch (final DiagnosticException exception) {
            return exception.getMessage();
        }
        // @end
        // @formatter:on
    }
}

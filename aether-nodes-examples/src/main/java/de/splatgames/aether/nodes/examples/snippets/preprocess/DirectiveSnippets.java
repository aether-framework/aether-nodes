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

package de.splatgames.aether.nodes.examples.snippets.preprocess;

import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.preprocess.PreprocessCodes;
import de.splatgames.aether.nodes.preprocess.directive.Condition;
import de.splatgames.aether.nodes.preprocess.directive.ConditionEvaluator;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.preprocess.directive.Directive;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveContext;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveLine;
import de.splatgames.aether.nodes.preprocess.directive.DirectiveOutcome;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies conditional keyword, directive line, condition evaluator, and directive handler examples.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DirectiveSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private DirectiveSnippets() {
    }

    /**
     * Configures custom basic names and two defined-name forms.
     *
     * @return the configured names in component order
     */
    @NotNull
    public static String conditionalKeywords() {
        // @formatter:off
        // @start region="conditionalKeywords"
        final ConditionalKeywords keywords = ConditionalKeywords
                .of("if", "elseif", "else", "end")
                .withDefinedForms("ifdef", "ifndef", null, null);
        return keywords.names().toString();
        // @end
        // @formatter:on
    }

    /**
     * Builds a directive line with a space-and-tab-trimmed argument.
     *
     * @return the selected name, argument text, and argument span
     */
    @NotNull
    public static String directiveLine() {
        // @formatter:off
        // @start region="directiveLine"
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "main.cfg", "  %version  3.1 \nname = demo\n"));
        final DirectiveLine line = DirectiveLine.of(
                unit, unit.span(0, 16), unit.span(3, 10));
        return line.name() + " [" + line.argumentText() + "] " + line.argument();
        // @end
        // @formatter:on
    }

    /**
     * Creates an evaluator accepting {@code on} and {@code off}.
     *
     * @return the evaluator used by the compiled tests
     */
    @NotNull
    public static ConditionEvaluator<DirectiveContext> conditionEvaluator() {
        // @formatter:off
        // @start region="conditionEvaluator"
        final ConditionEvaluator<DirectiveContext> evaluator = (context, line) -> {
            return switch (line.argumentText()) {
                case "on" -> Condition.of(true);
                case "off" -> Condition.of(false);
                default -> {
                    final ErrorReported proof = context.diagnostics().error(
                            PreprocessCodes.INVALID_CONDITION,
                            line.argument(),
                            Arg.text("detail", "expected on or off, found " + line.argumentText()));
                    yield new Condition.Invalid(proof);
                }
            };
        };
        return evaluator;
        // @end
        // @formatter:on
    }

    /**
     * Creates an echo directive that copies non-empty arguments.
     *
     * @return the handler used by the compiled tests
     */
    @NotNull
    public static Directive<DirectiveContext> directiveHandler() {
        // @formatter:off
        // @start region="directiveHandler"
        final Directive<DirectiveContext> echo = (context, line) -> {
            if (line.argument().length() == 0) {
                final ErrorReported proof = context.diagnostics().error(
                        line.nameSpan(), "echo needs text");
                return new DirectiveOutcome.Failed(proof);
            }
            return new DirectiveOutcome.EmitCopy(line.argument());
        };
        return echo;
        // @end
        // @formatter:on
    }
}

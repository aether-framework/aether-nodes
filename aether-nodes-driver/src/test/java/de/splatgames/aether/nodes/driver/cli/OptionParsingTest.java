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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies option parsing across spellings, precedence, repetition, provenance, and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OptionParsingTest {

    @Test
    @DisplayName("an empty standard command line is an ordinary parsed outcome")
    void parsesEmptyCommandLine() {
        final ParseOutcome outcome = StandardOptions.ALL.parse(ExpandedArguments.of(List.of()));
        assertThat(outcome).isInstanceOf(ParseOutcome.Parsed.class);
        assertThat(outcome.options().operands()).isEmpty();
    }

    @Test
    @DisplayName("unknown options carry bounded deterministic suggestions")
    void suggestsNearbyOptions() {
        final ParseOutcome.Invalid transposed = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--outptu"))));
        final ParseOutcome.Invalid negated = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--no-wrror"))));
        final ParseOutcome.Invalid distant = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--zzzzzz"))));

        assertAll(
                () -> assertThat(codeIds(transposed)).containsExactly("AN0800"),
                () -> assertThat(transposed.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("unknown option `--outptu`"),
                () -> assertThat(transposed.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("a similar option exists: `--output`"),
                () -> assertThat(negated.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("a similar option exists: `--no-werror`"),
                () -> assertThat(distant.diagnostics().get(0).notes()).isEmpty());
    }

    @Test
    @DisplayName("hidden candidates are omitted and lexical order breaks suggestion ties")
    void filtersAndOrdersSuggestions() {
        final OptionKey<Boolean> hidden = OptionKey.flag("--secret")
                .visibility(HelpVisibility.HIDDEN).build();
        final OptionKey<Boolean> cat = OptionKey.flag("--cat").build();
        final OptionKey<Boolean> bat = OptionKey.flag("--bat").build();
        final OptionSet set = OptionSet.builder().add(hidden).add(cat).add(bat).build();

        final ParseOutcome.Invalid hiddenResult = invalid(set.parse(ExpandedArguments.of(List.of("--secrex"))));
        final ParseOutcome.Invalid tieResult = invalid(set.parse(ExpandedArguments.of(List.of("--dat"))));
        assertAll(
                () -> assertThat(hiddenResult.diagnostics().get(0).notes()).isEmpty(),
                () -> assertThat(tieResult.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("a similar option exists: `--bat`"));
    }

    @Test
    @DisplayName("flags accept strict attached booleans and generated negations")
    void parsesFlagsAndNegations() {
        final ParseOutcome trueResult = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--werror")));
        final ParseOutcome falseResult = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--werror=false")));
        final ParseOutcome negatedResult = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--no-werror")));
        final ParseOutcome.Invalid invalidBoolean = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--werror=maybe"))));
        final ParseOutcome.Invalid emptyBoolean = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--werror="))));
        final ParseOutcome.Invalid negatedValue = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--no-werror=true"))));
        final ParseOutcome.Invalid nonFlagNegation = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--no-output"))));

        assertAll(
                () -> assertThat(trueResult.options().get(StandardOptions.WERROR)).isTrue(),
                () -> assertThat(falseResult.options().get(StandardOptions.WERROR)).isFalse(),
                () -> assertThat(negatedResult.options().get(StandardOptions.WERROR)).isFalse(),
                () -> assertThat(invalidBoolean.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("invalid value `maybe` for option `--werror`: expected true or false"),
                () -> assertThat(emptyBoolean.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("invalid value `` for option `--werror`: expected true or false"),
                () -> assertThat(codeIds(negatedValue)).containsExactly("AN0804"),
                () -> assertThat(codeIds(nonFlagNegation)).containsExactly("AN0800"));
    }

    @Test
    @DisplayName("value options consume attached or following text unconditionally")
    void parsesValueOptions() {
        final ParseOutcome separated = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--output", "--werror")));
        final ParseOutcome attached = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--output=a=b")));
        final ParseOutcome.Invalid missingLong = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--output"))));
        final ParseOutcome.Invalid missingShort = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("-o"))));
        final ParseOutcome.Invalid empty = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--output="))));

        assertAll(
                () -> assertThat(separated.options().get(StandardOptions.OUTPUT)).isEqualTo(Path.of("--werror")),
                () -> assertThat(separated.options().get(StandardOptions.WERROR)).isFalse(),
                () -> assertThat(attached.options().get(StandardOptions.OUTPUT)).isEqualTo(Path.of("a=b")),
                () -> assertThat(missingLong.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("option `--output` requires a value"),
                () -> assertThat(missingShort.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("option `-o` requires a value"),
                () -> assertThat(empty.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("invalid value `` for option `--output`: expected a non-empty path"));
    }

    @Test
    @DisplayName("adjacent options consume all suffix text without short-option bundling")
    void parsesAdjacentValues() {
        final ParseOutcome adjacent = StandardOptions.ALL.parse(ExpandedArguments.of(
                List.of("-Wunused", "-W", "unused", "-W=x", "-Werror")));
        final ParseOutcome.Invalid output = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("-ofile"))));
        final ParseOutcome.Invalid bundle = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("-hv"))));
        final ParseOutcome.Invalid number = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("-5"))));
        final ParseOutcome.Invalid equals = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("-o=out"))));

        assertAll(
                () -> assertThat(adjacent.options().getAll(StandardOptions.WARN))
                        .containsExactly("unused", "unused", "=x", "error"),
                () -> assertThat(codeIds(output)).containsExactly("AN0800"),
                () -> assertThat(codeIds(bundle)).containsExactly("AN0800"),
                () -> assertThat(codeIds(number)).containsExactly("AN0800"),
                () -> assertThat(equals.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("unknown option `-o=out`"),
                () -> assertThat(equals.diagnostics().get(0).notes().getFirst().message().toPlainString())
                        .isEqualTo("a similar option exists: `-o`"));
    }

    @Test
    @DisplayName("operands interleave until a double dash ends option recognition")
    void parsesOperandsAndDoubleDash() {
        final ParseOutcome outcome = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("a", "-", "--", "--help", "-5", "--")));
        assertAll(
                () -> assertThat(outcome).isInstanceOf(ParseOutcome.Parsed.class),
                () -> assertThat(outcome.options().operands())
                        .containsExactly("a", "-", "--help", "-5", "--"),
                () -> assertThat(outcome.options().get(StandardOptions.HELP)).isFalse());
    }

    @Test
    @DisplayName("last-wins retains occurrences while error repetition keeps only the first")
    void appliesRepetitionPolicies() {
        final ParseOutcome limits = StandardOptions.ALL.parse(ExpandedArguments.of(
                List.of("--error-limit", "5", "--error-limit", "7")));
        final OptionKey<String> once = OptionKey.value("--once", ValueParser.string())
                .repetition(Repetition.ERROR).build();
        final OptionSet set = OptionSet.builder().add(once).build();
        final ParseOutcome.Invalid twice = invalid(set.parse(ExpandedArguments.of(
                List.of("--once", "first", "--once", "second"))));
        final ParseOutcome.Invalid three = invalid(set.parse(ExpandedArguments.of(
                List.of("--once", "first", "--once", "second", "--once", "third"))));

        assertAll(
                () -> assertThat(limits.options().get(StandardOptions.ERROR_LIMIT)).isEqualTo(7),
                () -> assertThat(limits.options().occurrences()).hasSize(2),
                () -> assertThat(codeIds(twice)).containsExactly("AN0803"),
                () -> assertThat(twice.options().get(once)).isEqualTo("first"),
                () -> assertThat(twice.options().occurrences()).hasSize(1),
                () -> assertThat(codeIds(three)).containsExactly("AN0803", "AN0803"));
    }

    @Test
    @DisplayName("append occurrences preserve interleaved command-line sequence")
    void preservesGlobalOccurrenceOrder() {
        final ParseOutcome outcome = StandardOptions.ALL.parse(ExpandedArguments.of(
                List.of("-W", "a", "-A", "b", "-W", "c")));
        assertThat(outcome.options().occurrences())
                .extracting(
                        value -> value.key().longName(),
                        OptionValue::value,
                        OptionValue::sequence)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("--warn", "a", 0),
                        org.assertj.core.groups.Tuple.tuple("--allow", "b", 1),
                        org.assertj.core.groups.Tuple.tuple("--warn", "c", 2));
    }

    @Test
    @DisplayName("diagnostics win before information requests")
    void givesDiagnosticsHighestPrecedence() {
        final ParseOutcome outcome = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--help", "--bogus")));
        assertThat(outcome).isInstanceOf(ParseOutcome.Invalid.class);
    }

    @Test
    @DisplayName("information requests follow help, version, and explain precedence")
    void selectsInformationRequests() {
        final ParseOutcome bothHelp = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--help", "--help-advanced")));
        final ParseOutcome version = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--version", "--explain", "AN0800")));
        final ParseOutcome explain = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--explain", "AN0800")));
        final ParseOutcome disabledHelp = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--help=false")));

        assertAll(
                () -> assertThat(bothHelp).isInstanceOf(ParseOutcome.Help.class),
                () -> assertThat(((ParseOutcome.Help) bothHelp).level()).isEqualTo(HelpVisibility.ADVANCED),
                () -> assertThat(version).isInstanceOf(ParseOutcome.Version.class),
                () -> assertThat(explain).isEqualTo(new ParseOutcome.Explain("AN0800", explain.options())),
                () -> assertThat(disabledHelp).isInstanceOf(ParseOutcome.Parsed.class));
    }

    @Test
    @DisplayName("help bypasses required checks while ordinary parsing reports sorted missing keys")
    void checksRequiredOptionsOnlyForOrdinaryParsing() {
        final OptionKey<String> zed = OptionKey.value("--zed", ValueParser.string()).required().build();
        final OptionKey<String> alpha = OptionKey.value("--alpha", ValueParser.string()).required().build();
        final OptionSet set = OptionSet.builder().addAll(StandardOptions.ALL).add(zed).add(alpha).build();
        final ParseOutcome help = set.parse(ExpandedArguments.of(List.of("--help")));
        final ParseOutcome.Invalid invalid = invalid(set.parse(ExpandedArguments.of(List.of())));

        assertAll(
                () -> assertThat(help).isInstanceOf(ParseOutcome.Help.class),
                () -> assertThat(codeIds(invalid)).containsExactly("AN0809", "AN0809"),
                () -> assertThat(invalid.diagnostics().all())
                        .extracting(diagnostic -> diagnostic.message().toPlainString())
                        .containsExactly("missing required option `--alpha`", "missing required option `--zed`"));
    }

    @Test
    @DisplayName("required flags must be effectively true")
    void checksRequiredFlags() {
        final OptionKey<Boolean> required = OptionKey.flag("--required")
                .defaultValue(null).required().build();
        final OptionSet set = OptionSet.builder().add(required).build();
        final ParseOutcome.Invalid disabled = invalid(set.parse(
                ExpandedArguments.of(List.of("--required=false"))));
        final ParseOutcome enabled = set.parse(ExpandedArguments.of(List.of("--required")));

        assertAll(
                () -> assertThat(codeIds(disabled)).containsExactly("AN0809"),
                () -> assertThat(enabled).isInstanceOf(ParseOutcome.Parsed.class));
    }

    @Test
    @DisplayName("conflicts require both keys to be given and flags to be effectively true")
    void checksConflicts() {
        final ParseOutcome.Invalid conflict = invalid(StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--watch", "--print-plan"))));
        final ParseOutcome disabled = StandardOptions.ALL.parse(
                ExpandedArguments.of(List.of("--watch", "--print-plan=false")));

        assertAll(
                () -> assertThat(codeIds(conflict)).containsExactly("AN0810"),
                () -> assertThat(conflict.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("options `--watch` and `--print-plan` cannot be combined"),
                () -> assertThat(disabled).isInstanceOf(ParseOutcome.Parsed.class));
    }

    @Test
    @DisplayName("argument-file and environment origins add machine-independent notes")
    void attachesOriginNotes() {
        final ExpandedArguments arguments = new ExpandedArguments(
                List.of("--bogus", "--unknown"),
                List.of(
                        new ValueOrigin.ArgumentFile(Path.of("args.txt"), 3, 0),
                        new ValueOrigin.Environment("CALC_OPTIONS", 0)),
                DiagnosticList.empty());
        final ParseOutcome.Invalid invalid = invalid(StandardOptions.ALL.parse(arguments));

        assertAll(
                () -> assertThat(invalid.diagnostics().get(0).notes().getLast().message().toPlainString())
                        .isEqualTo("in @args.txt line 3"),
                () -> assertThat(invalid.diagnostics().get(1).notes().getLast().message().toPlainString())
                        .isEqualTo("in environment variable CALC_OPTIONS"));
    }

    @Test
    @DisplayName("environment tokens precede command-line tokens")
    void parsesEnvironmentBeforeArguments() {
        final ParseOutcome outcome = StandardOptions.ALL.parse(
                List.of("--error-limit=2"),
                Map.of("CALC_OPTIONS", "--error-limit=1"),
                Path.of("."),
                "CALC_OPTIONS");
        assertAll(
                () -> assertThat(outcome.options().get(StandardOptions.ERROR_LIMIT)).isEqualTo(2),
                () -> assertThat(outcome.options().occurrences()).hasSize(2),
                () -> assertThat(outcome.options().occurrences().get(0).origin())
                        .isEqualTo(new ValueOrigin.Environment("CALC_OPTIONS", 0)),
                () -> assertThat(outcome.options().occurrences().get(1).origin())
                        .isEqualTo(new ValueOrigin.CommandLine(0)));
    }

    /**
     * Requires and narrows an invalid result.
     *
     * @param outcome parse result
     * @return invalid result
     */
    @NotNull
    private static ParseOutcome.Invalid invalid(@NotNull final ParseOutcome outcome) {
        assertThat(outcome).isInstanceOf(ParseOutcome.Invalid.class);
        return (ParseOutcome.Invalid) outcome;
    }

    /**
     * Extracts non-null code identifiers in diagnostic order.
     *
     * @param invalid invalid result
     * @return diagnostic identifiers
     */
    @NotNull
    private static List<String> codeIds(@NotNull final ParseOutcome.Invalid invalid) {
        return invalid.diagnostics().all().stream()
                .map(Diagnostic::code)
                .map(code -> Objects.requireNonNull(code, "diagnostic code").id())
                .toList();
    }
}

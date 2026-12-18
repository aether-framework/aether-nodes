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

package de.splatgames.aether.nodes.preprocess;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Declares diagnostics produced while preprocessing source input.
 *
 * <p>The enum owns the {@code AN04xx} framework range. Constants are immutable and thread-safe. Additional
 * preprocessing diagnostics may be added in later releases, so a switch that must remain source-compatible requires a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum PreprocessCodes implements DiagnosticCode {

    /**
     * Reports an include request that matched no resource.
     */
    INCLUDE_NOT_FOUND(
            "AN0400",
            Severity.ERROR,
            "include not found",
            "cannot find include {request}"),

    /**
     * Reports an include request refused by the configured resource policy.
     */
    INCLUDE_DENIED(
            "AN0401",
            Severity.ERROR,
            "include denied",
            "include of {request} is denied: {reason}"),

    /**
     * Reports a canonical resource already present on the active include stack.
     */
    INCLUDE_CYCLE(
            "AN0402",
            Severity.ERROR,
            "include cycle",
            "include cycle: {resource} is already being included"),

    /**
     * Reports an include that would exceed the configured structural depth.
     */
    INCLUDE_DEPTH_EXCEEDED(
            "AN0403",
            Severity.ERROR,
            "include depth limit reached",
            "include depth limit of {limit} reached"),

    /**
     * Reports an include request that a resolver cannot interpret.
     */
    INVALID_INCLUDE_REQUEST(
            "AN0404",
            Severity.ERROR,
            "invalid include request",
            "invalid include request {request}: {reason}"),

    /**
     * Reports an active directive for which no handler is registered.
     */
    UNKNOWN_DIRECTIVE(
            "AN0420",
            Severity.ERROR,
            "unknown directive",
            "unknown directive {name}"),

    /**
     * Reports a conditional branch or terminator without an opener in the current source unit.
     */
    UNMATCHED_CONDITIONAL(
            "AN0421",
            Severity.ERROR,
            "conditional directive without opener",
            "{keyword} without a matching {opener}"),

    /**
     * Reports a conditional branch after the group's first else branch.
     */
    CONDITIONAL_AFTER_ELSE(
            "AN0422",
            Severity.ERROR,
            "conditional branch after else",
            "{keyword} after {elseKeyword}"),

    /**
     * Reports a conditional group left open at the end of its source unit.
     */
    UNTERMINATED_CONDITIONAL(
            "AN0423",
            Severity.ERROR,
            "unterminated conditional",
            "unterminated {keyword}"),

    /**
     * Reports the first conditional opener beyond the configured nesting limit.
     */
    CONDITIONAL_NESTING_TOO_DEEP(
            "AN0424",
            Severity.ERROR,
            "conditional nesting too deep",
            "conditional nesting too deep (limit {limit})"),

    /**
     * Reports a condition whose directive argument is empty.
     */
    MISSING_CONDITION(
            "AN0425",
            Severity.ERROR,
            "missing condition",
            "{keyword} has no condition"),

    /**
     * Reports a condition that cannot be evaluated.
     */
    INVALID_CONDITION(
            "AN0426",
            Severity.ERROR,
            "invalid condition",
            "invalid condition: {detail}"),

    /**
     * Reports division or remainder by zero in an evaluated conditional operand.
     */
    DIVISION_BY_ZERO_IN_CONDITION(
            "AN0427",
            Severity.ERROR,
            "division by zero in condition",
            "division by zero in condition"),

    /**
     * Reports overflow in an evaluated conditional integer operation.
     */
    OVERFLOW_IN_CONDITION(
            "AN0428",
            Severity.WARNING,
            "integer overflow in condition",
            "integer overflow in condition"),

    /**
     * Reports an undefined identifier under the strict condition policy.
     */
    UNDEFINED_IDENTIFIER_IN_CONDITION(
            "AN0429",
            Severity.ERROR,
            "undefined identifier in condition",
            "undefined identifier {name} in condition"),

    /**
     * Reports a directive whose argument does not match the handler's grammar.
     */
    DIRECTIVE_EXPECTS(
            "AN0430",
            Severity.ERROR,
            "malformed directive argument",
            "{directive} expects {expected}"),

    /**
     * Reports non-blank text following a complete directive argument.
     */
    EXTRA_DIRECTIVE_TEXT(
            "AN0431",
            Severity.WARNING,
            "extra text after directive",
            "extra tokens after {directive}"),

    /**
     * Reports a directive recognized while token macro arguments are being collected.
     */
    DIRECTIVE_IN_MACRO_ARGUMENTS(
            "AN0432",
            Severity.ERROR,
            "directive inside macro arguments",
            "directive {name} inside macro arguments is not allowed"),

    /**
     * Reports a line-remapping directive whose number is invalid.
     */
    INVALID_LINE_NUMBER(
            "AN0433",
            Severity.ERROR,
            "invalid line number",
            "invalid line number {text}"),

    /**
     * Reports an explicit error directive.
     */
    ERROR_DIRECTIVE(
            "AN0434",
            Severity.ERROR,
            "error directive",
            "{message}"),

    /**
     * Reports an explicit warning directive.
     */
    WARNING_DIRECTIVE(
            "AN0435",
            Severity.WARNING,
            "warning directive",
            "{message}"),

    /**
     * Reports an active unknown directive ignored under warning policy.
     */
    UNKNOWN_DIRECTIVE_IGNORED(
            "AN0436",
            Severity.WARNING,
            "unknown directive ignored",
            "unknown directive {name} (ignored)"),

    /**
     * Reports replacement of a macro by a non-equivalent definition.
     */
    MACRO_REDEFINED(
            "AN0440",
            Severity.WARNING,
            "macro redefined",
            "macro {name} redefined"),

    /**
     * Reports a macro invocation whose closing delimiter is missing.
     */
    UNTERMINATED_INVOCATION(
            "AN0441",
            Severity.ERROR,
            "unterminated macro invocation",
            "unterminated invocation of macro {name}"),

    /**
     * Reports a macro invocation with the wrong number of arguments.
     */
    MACRO_ARGUMENT_COUNT(
            "AN0442",
            Severity.ERROR,
            "wrong macro argument count",
            "macro {name} expects {expected} arguments, found {found}"),

    /**
     * Reports two spellings that cannot form one valid token.
     */
    INVALID_PASTE(
            "AN0443",
            Severity.ERROR,
            "invalid token paste",
            "pasting {left} and {right} does not give a valid token"),

    /**
     * Reports a stringize operator not followed by a parameter.
     */
    STRINGIZE_WITHOUT_PARAMETER(
            "AN0444",
            Severity.ERROR,
            "stringize operator without parameter",
            "{operator} must be followed by a macro parameter"),

    /**
     * Reports a paste operator at either edge of a macro body.
     */
    PASTE_AT_BODY_EDGE(
            "AN0445",
            Severity.ERROR,
            "paste operator at body edge",
            "{operator} cannot appear at either end of a macro body"),

    /**
     * Reports a parameter name declared more than once by one macro.
     */
    DUPLICATE_MACRO_PARAMETER(
            "AN0446",
            Severity.ERROR,
            "duplicate macro parameter",
            "duplicate macro parameter {name}"),

    /**
     * Reports a substitution invocation that does not close on its line.
     */
    UNTERMINATED_SUBSTITUTION(
            "AN0447",
            Severity.ERROR,
            "unterminated substitution",
            "unterminated substitution"),

    /**
     * Reports an invocation whose macro name has no definition.
     */
    UNKNOWN_MACRO(
            "AN0448",
            Severity.ERROR,
            "unknown macro",
            "unknown macro {name}"),

    /**
     * Reports a painted macro name that is deliberately kept verbatim.
     */
    MACRO_SELF_REFERENCE(
            "AN0449",
            Severity.WARNING,
            "macro refers to itself",
            "macro {name} refers to itself and is not expanded again",
            new LintInfo("self-reference", LintLevel.ALLOW, null)),

    /**
     * Reports a stringize rule that cannot produce one token.
     */
    STRINGIZE_FAILED(
            "AN0450",
            Severity.ERROR,
            "cannot stringize argument",
            "cannot stringize the argument of {name}"),

    /**
     * Reports use of a variadic name outside a variadic body.
     */
    VARIADIC_NAME_MISUSE(
            "AN0451",
            Severity.ERROR,
            "variadic name outside a variadic macro body",
            "{name} is only allowed in the body of a variadic macro"),

    /**
     * Reports an optional variadic group without complete parentheses.
     */
    MALFORMED_OPTIONAL_GROUP(
            "AN0452",
            Severity.ERROR,
            "malformed optional variadic group",
            "{name} must be followed by a complete parenthesized group"),

    /**
     * Reports an optional variadic group nested inside another one.
     */
    NESTED_OPTIONAL_GROUP(
            "AN0453",
            Severity.ERROR,
            "nested optional variadic group",
            "{name} cannot appear inside another {name} group"),

    /**
     * Reports an invocation that matches no pattern rule.
     */
    PATTERN_NO_MATCH(
            "AN0460",
            Severity.ERROR,
            "no pattern rule matches",
            "no rule of macro {name} matches this invocation"),

    /**
     * Reports an invocation with more than one locally valid pattern parse.
     */
    PATTERN_AMBIGUITY(
            "AN0461",
            Severity.ERROR,
            "pattern macro local ambiguity",
            "local ambiguity in macro {name}: {detail}"),

    /**
     * Reports a metavariable transcribed outside the repetition depth where it was bound.
     */
    METAVARIABLE_DEPTH(
            "AN0462",
            Severity.ERROR,
            "metavariable used at a shallower repetition depth",
            "metavariable {name} is used at repetition depth {used} but bound at depth {bound}"),

    /**
     * Reports metavariables in one output repetition with different iteration counts.
     */
    METAVARIABLE_COUNT_MISMATCH(
            "AN0463",
            Severity.ERROR,
            "metavariable repetition counts differ",
            "metavariable {name} repeats {left} times but {other} repeats {right} times"),

    /**
     * Reports an output repetition that contains no repeating metavariable.
     */
    REPETITION_WITHOUT_METAVARIABLE(
            "AN0464",
            Severity.ERROR,
            "repetition without repeating metavariable",
            "repetition in the transcriber uses no repeating metavariable"),

    /**
     * Reports a transcriber reference for which the matcher declares no binding.
     */
    UNKNOWN_METAVARIABLE(
            "AN0465",
            Severity.ERROR,
            "unknown metavariable",
            "unknown metavariable {name}"),

    /**
     * Reports a fragment followed by a token outside its configured follow set.
     */
    FRAGMENT_FOLLOW_RESTRICTION(
            "AN0466",
            Severity.ERROR,
            "fragment followed by a disallowed token",
            "fragment {name} may not be followed by {token}"),

    /**
     * Reports a matcher repetition whose body can consume no tokens.
     */
    EMPTY_REPETITION(
            "AN0467",
            Severity.ERROR,
            "repetition can match empty input",
            "repetition can match an empty sequence"),

    /**
     * Reports a matcher position that exceeded its configured thread-state bound.
     */
    PATTERN_STATE_LIMIT(
            "AN0468",
            Severity.ERROR,
            "pattern match state limit reached",
            "macro {name} needs more than {limit} match states"),

    /**
     * Reports the second and later declarations of one metavariable in a rule.
     */
    DUPLICATE_METAVARIABLE(
            "AN0469",
            Severity.ERROR,
            "duplicate metavariable",
            "duplicate metavariable {name}"),

    /**
     * Reports a syntax-context derivation refused by the hygiene layer's fixed bound.
     */
    HYGIENE_DERIVATION_EXCEEDED(
            "AN0470",
            Severity.BUG,
            "syntax context derivation too long",
            "syntax context derivation exceeded {limit} steps"),

    /**
     * Reports hygiene information discarded by a reduced provenance mode.
     */
    HYGIENE_IGNORED(
            "AN0471",
            Severity.WARNING,
            "macro hygiene ignored",
            "hygiene of macro {name} is ignored because provenance detail is {detail}"),

    /**
     * Reports refusal of preprocessing work after the configured number of steps.
     */
    STEP_LIMIT_EXCEEDED(
            "AN0480",
            Severity.ERROR,
            "preprocessing step limit reached",
            "preprocessing stopped after {limit} steps"),

    /**
     * Reports output that would exceed the configured total output limit.
     */
    OUTPUT_LIMIT_EXCEEDED(
            "AN0481",
            Severity.ERROR,
            "preprocessing output limit reached",
            "preprocessing output exceeds {limit} {unit}"),

    /**
     * Reports one macro expansion whose own output would exceed its limit.
     */
    INVOCATION_OUTPUT_LIMIT_EXCEEDED(
            "AN0482",
            Severity.ERROR,
            "macro expansion output limit reached",
            "expansion of {name} produces more than {limit} {unit}"),

    /**
     * Reports a macro expansion beyond the effective depth limit.
     */
    EXPANSION_DEPTH_EXCEEDED(
            "AN0483",
            Severity.ERROR,
            "macro expansion depth limit reached",
            "expansion depth limit of {limit} reached while expanding {name}");

    /**
     * Stores the stable framework wire id.
     */
    @NotNull
    private final String id;

    /**
     * Stores the declared default severity.
     */
    @NotNull
    private final Severity severity;

    /**
     * Stores the short English condition summary.
     */
    @NotNull
    private final String summary;

    /**
     * Stores the parsed reusable message shape.
     */
    @NotNull
    private final MessageTemplate template;

    /**
     * Stores optional lint policy metadata.
     */
    @Nullable
    private final LintInfo lint;

    /**
     * Creates a non-lint preprocessing code declaration.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by the reporter
     * @throws NullPointerException if a required argument is {@code null}
     */
    PreprocessCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template) {
        this(id, severity, summary, template, null);
    }

    /**
     * Creates one immutable preprocessing code declaration with optional lint metadata.
     *
     * @param id the stable framework id
     * @param severity the default severity
     * @param summary the lower-case summary without a trailing period
     * @param template the message pattern bound by the reporter
     * @param lint the lint policy metadata, or {@code null} for an ordinary diagnostic
     * @throws NullPointerException if a required argument is {@code null}
     */
    PreprocessCodes(@NotNull final String id,
            @NotNull final Severity severity,
            @NotNull final String summary,
            @NotNull final String template,
            @Nullable final LintInfo lint) {
        this.id = Objects.requireNonNull(id, "id");
        this.severity = Objects.requireNonNull(severity, "severity");
        this.summary = Objects.requireNonNull(summary, "summary");
        this.template = MessageTemplate.of(Objects.requireNonNull(template, "template"));
        this.lint = lint;
    }

    /**
     * Returns the stable framework wire id.
     *
     * @return the declaring constant's stable {@code AN} identifier
     */
    @NotNull
    @Override
    public String id() {
        return this.id;
    }

    /**
     * Returns the reserved framework code space.
     *
     * @return {@link CodeSpace#FRAMEWORK}
     */
    @NotNull
    @Override
    public CodeSpace space() {
        return CodeSpace.FRAMEWORK;
    }

    /**
     * Returns the default severity of the declaring diagnostic.
     *
     * @return the declared severity
     */
    @NotNull
    @Override
    public Severity defaultSeverity() {
        return this.severity;
    }

    /**
     * Returns the stable short English condition summary.
     *
     * @return the declaring constant's configured summary
     */
    @NotNull
    @Override
    public String summary() {
        return this.summary;
    }

    /**
     * Returns the parsed template used by the declaring diagnostic.
     *
     * @return the non-null reusable template
     */
    @NotNull
    @Override
    public MessageTemplate template() {
        return this.template;
    }

    /**
     * Returns optional lint policy metadata.
     *
     * @return the lint declaration for {@link #MACRO_SELF_REFERENCE}, otherwise {@code null}
     */
    @Nullable
    @Override
    public LintInfo lint() {
        return this.lint;
    }

    /**
     * Returns the stable wire representation.
     *
     * @return the same value as {@link #id()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.id;
    }
}

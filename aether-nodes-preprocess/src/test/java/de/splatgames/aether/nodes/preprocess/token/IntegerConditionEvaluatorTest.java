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

package de.splatgames.aether.nodes.preprocess.token;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSet;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.kind.SyntaxKind;
import de.splatgames.aether.nodes.preprocess.PreprocessRequest;
import de.splatgames.aether.nodes.preprocess.directive.ConditionalKeywords;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies C-style integer condition parsing, value semantics, and diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class IntegerConditionEvaluatorTest {

    /**
     * Kind registry deliberately incompatible with the fixture vocabulary.
     */
    @NotNull
    private static final EnumKinds<ForeignKind> FOREIGN = EnumKinds.of(ForeignKind.class);

    @Test
    @DisplayName("64-bit signed and unsigned arithmetic follows preprocessor conversions")
    void evaluatesArithmeticGoldens() {
        final Map<String, List<String>> cases = new LinkedHashMap<>();
        cases.put("-1 > 0u", List.of());
        cases.put("0x7fffffffffffffff + 1 < 0", List.of("AN0428"));
        cases.put("18446744073709551615 > 0", List.of());
        cases.put("18446744073709551616 == 0", List.of("AN0428"));
        cases.put("(-9223372036854775807-1) / -1 < 0", List.of("AN0428"));
        cases.put("(-9223372036854775807-1) % -1 == 0", List.of());
        cases.put("-(-9223372036854775807-1) < 0", List.of("AN0428"));
        cases.put("0x8000000000000000 > 0", List.of());
        cases.put("-1u > 0", List.of());
        cases.put("9223372036854775807 * 2 == -2", List.of("AN0428"));
        cases.put("5 / -2 == -2 && 5 % -2 == 1 && -5 % 2 == -1", List.of());
        cases.put("(1 ? -1 : 0u) > 0", List.of());
        cases.put("(0 ? 1u : -1) > 0", List.of());
        cases.put("!0u == 1 && (1 == 1) - 2 < 0", List.of());

        for (final Map.Entry<String, List<String>> entry : cases.entrySet()) {
            final MiniCpp.Run run = run(entry.getKey(), IntegerConditionEvaluator.IdentifierPolicy.ZERO);
            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output()))
                            .as(entry.getKey()).isEqualTo("T"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics()))
                            .as(entry.getKey()).containsExactlyElementsOf(entry.getValue()));
        }
    }

    @Test
    @DisplayName("shift edge cases never inherit Java shift-count masking")
    void evaluatesShiftEdges() {
        final Map<String, List<String>> cases = new LinkedHashMap<>();
        cases.put("(1 << 63) < 0", List.of("AN0428"));
        cases.put("(1 << 64) == 0", List.of("AN0428"));
        cases.put("(-1 << 1) == -2", List.of());
        cases.put("(-1 << 63) < 0", List.of());
        cases.put("(1 << -1) == 0", List.of());
        cases.put("(3 << -64) == 0", List.of());
        cases.put("(2 >> -1) == 4", List.of());
        cases.put("(-8 >> 64) == -1", List.of());
        cases.put("(-1 >> 0xffffffffffffffffu) == -1", List.of());
        cases.put("(1u << 64) == 0", List.of());
        cases.put("(0 << 70) == 0", List.of());

        for (final Map.Entry<String, List<String>> entry : cases.entrySet()) {
            final MiniCpp.Run run = run(entry.getKey(), IntegerConditionEvaluator.IdentifierPolicy.ZERO);
            assertAll(
                    () -> assertThat(MiniCpp.spellings(run.output()))
                            .as(entry.getKey()).isEqualTo("T"),
                    () -> assertThat(MiniCpp.codes(run.diagnostics()))
                            .as(entry.getKey()).containsExactlyElementsOf(entry.getValue()));
        }
    }

    @Test
    @DisplayName("integer and character literal forms have deterministic accepted spellings")
    void parsesLiteralForms() {
        final String expression = "010 == 8 && 0b101 == 5 && 0X1f == 31 && 10ull == 10"
                + " && 1uLL == 1 && 'a' == 97 && L'a' == 97 && u8'a' == 97"
                + " && '\\n' == 10 && '\\x41' == 65 && '\\101' == 65";
        final MiniCpp.Run run = run(expression, IntegerConditionEvaluator.IdentifierPolicy.ZERO);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("T"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty());
    }

    @Test
    @DisplayName("short-circuited values suppress evaluation diagnostics but not syntax errors")
    void suppressesOnlyDeadEvaluationProblems() {
        final List<String> quiet = List.of(
                "0 && UNDEF", "0 && (0x7fffffffffffffff + 1)",
                "1 || (1 / 0)", "0 ? 1 / 0 : 2");
        for (final String expression : quiet) {
            final MiniCpp.Run run = run(expression, IntegerConditionEvaluator.IdentifierPolicy.ERROR);
            assertThat(MiniCpp.codes(run.diagnostics())).as(expression).isEmpty();
        }
        final MiniCpp.Run malformed = run("0 && 1.0", IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        assertThat(MiniCpp.codes(malformed.diagnostics())).containsExactly("AN0426");
    }

    @Test
    @DisplayName("strict undefined identifiers and live arithmetic faults are all reported in order")
    void reportsLiveEvaluationProblems() {
        final MiniCpp.Run undefined = run(
                "UNDEF1 + UNDEF2", IntegerConditionEvaluator.IdentifierPolicy.ERROR);
        final MiniCpp.Run division = run(
                "1 / 0 + 2 % 0", IntegerConditionEvaluator.IdentifierPolicy.ZERO);

        assertAll(
                () -> assertThat(MiniCpp.codes(undefined.diagnostics()))
                        .containsExactly("AN0429", "AN0429"),
                () -> assertThat(MiniCpp.codes(division.diagnostics()))
                        .containsExactly("AN0427", "AN0427"));
    }

    @Test
    @DisplayName("a promoted overflow warning makes the condition invalid")
    void returnsInvalidForPromotedOverflow() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder().warningsAsErrors(true).build();
        final MiniCpp.Run run = runWithPolicy("9223372036854775807 + 1", policy);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEmpty(),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).containsExactly("AN0428"),
                () -> assertThat(run.diagnostics().snapshot().all().getFirst().severity())
                        .isEqualTo(Severity.ERROR),
                () -> assertThat(run.output().errorProof()).isNotNull());
    }

    @Test
    @DisplayName("defined operands stay protected through condition macro expansion")
    void evaluatesDefinedForms() {
        final MiniCpp.Run run = runDocument(
                "#define X 7\n#if defined X && defined(X) && !defined Y\nT\n#endif",
                IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        final MiniCpp.Run missing = run("defined(", IntegerConditionEvaluator.IdentifierPolicy.ZERO);

        assertAll(
                () -> assertThat(MiniCpp.spellings(run.output())).isEqualTo("T"),
                () -> assertThat(MiniCpp.codes(run.diagnostics())).isEmpty(),
                () -> assertThat(MiniCpp.codes(missing.diagnostics())).containsExactly("AN0426"),
                () -> assertThat(message(missing.diagnostics()))
                        .isEqualTo("invalid condition: operator defined requires an identifier"));
    }

    @Test
    @DisplayName("invalid literals and grammar forms report stable syntax details")
    void reportsSyntaxDetails() {
        final Map<String, String> cases = new LinkedHashMap<>();
        cases.put("08", "invalid condition: invalid integer constant 08");
        cases.put("0b2", "invalid condition: invalid integer constant 0b2");
        cases.put("0b", "invalid condition: invalid integer constant 0b");
        cases.put("0x", "invalid condition: invalid integer constant 0x");
        cases.put("1lul", "invalid condition: invalid integer constant 1lul");
        cases.put("1lL", "invalid condition: invalid integer constant 1lL");
        cases.put("1.0", "invalid condition: floating constant 1.0 is not allowed");
        cases.put("1e5", "invalid condition: floating constant 1e5 is not allowed");
        cases.put("0e5", "invalid condition: floating constant 0e5 is not allowed");
        cases.put("01e5", "invalid condition: floating constant 01e5 is not allowed");
        cases.put("0x1p3", "invalid condition: floating constant 0x1p3 is not allowed");
        cases.put("'ab'", "invalid condition: invalid character constant 'ab'");
        cases.put("''", "invalid condition: invalid character constant ''");
        cases.put("'\\q'", "invalid condition: invalid character constant '\\q'");
        cases.put("1 +", "invalid condition: operator + has no right operand");
        cases.put("* 1", "invalid condition: operator * has no left operand");
        cases.put("1 2", "invalid condition: missing binary operator before 2");
        cases.put("1 (2)", "invalid condition: missing binary operator before (");
        cases.put("(1", "invalid condition: missing ) in condition");
        cases.put("1 )", "invalid condition: missing ( in condition");
        cases.put("1 ? 2", "invalid condition: ? without following :");
        cases.put("1, 2", "invalid condition: token , is not valid in conditions");

        for (final Map.Entry<String, String> entry : cases.entrySet()) {
            final MiniCpp.Run run = run(entry.getKey(), IntegerConditionEvaluator.IdentifierPolicy.ZERO);
            assertAll(
                    () -> assertThat(MiniCpp.codes(run.diagnostics()))
                            .as(entry.getKey()).containsExactly("AN0426"),
                    () -> assertThat(message(run.diagnostics()))
                            .as(entry.getKey()).isEqualTo(entry.getValue()));
        }
    }

    @Test
    @DisplayName("prefix-only operators after operands report the misplaced operator")
    void rejectsPrefixOnlyOperatorsAfterOperands() {
        final MiniCpp.Run bang = run("1 ! 2", IntegerConditionEvaluator.IdentifierPolicy.ZERO);
        final MiniCpp.Run tilde = run("1 ~", IntegerConditionEvaluator.IdentifierPolicy.ZERO);

        assertAll(
                () -> assertThat(MiniCpp.codes(bang.diagnostics())).containsExactly("AN0426"),
                () -> assertThat(message(bang.diagnostics()))
                        .isEqualTo("invalid condition: missing binary operator before !"),
                () -> assertThat(bang.diagnostics().snapshot().all().getFirst().anchorSpan())
                        .isEqualTo(bang.root().span(6, 7)),
                () -> assertThat(MiniCpp.codes(tilde.diagnostics())).containsExactly("AN0426"),
                () -> assertThat(message(tilde.diagnostics()))
                        .isEqualTo("invalid condition: missing binary operator before ~"),
                () -> assertThat(tilde.diagnostics().snapshot().all().getFirst().anchorSpan())
                        .isEqualTo(tilde.root().span(6, 7)));
    }

    @Test
    @DisplayName("operator classification validates category and registry invariants")
    void validatesOperatorKinds() {
        final Map<String, de.splatgames.aether.nodes.kind.SyntaxKind> unknown = Map.of(
                "**", MiniCpp.KINDS.kind(MiniCpp.Kind.STAR));
        final Map<String, de.splatgames.aether.nodes.kind.SyntaxKind> duplicate = Map.of(
                "+", MiniCpp.KINDS.kind(MiniCpp.Kind.PLUS),
                "-", MiniCpp.KINDS.kind(MiniCpp.Kind.PLUS));
        final Map<String, de.splatgames.aether.nodes.kind.SyntaxKind> halfParentheses = Map.of(
                "(", MiniCpp.KINDS.kind(MiniCpp.Kind.L_PAREN));

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() ->
                        IntegerConditionEvaluator.of(null, MiniCpp.OPERATORS)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> newKinds(unknown)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> newKinds(duplicate)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> newKinds(halfParentheses)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new IntegerConditionEvaluator.OperatorKinds(
                                Map.of("+", MiniCpp.KINDS.kind(MiniCpp.Kind.WHITESPACE)),
                                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER)),
                                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR)))));
    }

    @Test
    @DisplayName("operator classifications reject overlap and foreign registries and retain value semantics")
    void validatesCompleteOperatorClassification() {
        final KindSet integers = KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER));
        final KindSet characters = KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR));
        final Map<String, SyntaxKind> swapped = new LinkedHashMap<>(MiniCpp.OPERATORS.operators());
        swapped.put("+", MiniCpp.KINDS.kind(MiniCpp.Kind.MINUS));
        swapped.put("-", MiniCpp.KINDS.kind(MiniCpp.Kind.PLUS));
        final IntegerConditionEvaluator.OperatorKinds equal = new IntegerConditionEvaluator.OperatorKinds(
                MiniCpp.OPERATORS.operators(), integers, characters);
        final IntegerConditionEvaluator.OperatorKinds different = new IntegerConditionEvaluator.OperatorKinds(
                swapped, integers, characters);
        final IntegerConditionEvaluator.OperatorKinds foreign = foreignKinds();

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        newKinds(Map.of(")", MiniCpp.KINDS.kind(MiniCpp.Kind.R_PAREN)))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        newKinds(Map.of("+", MiniCpp.KINDS.kind(MiniCpp.Kind.ROOT)))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new IntegerConditionEvaluator.OperatorKinds(
                                Map.of("+", MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER)),
                                integers, characters)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new IntegerConditionEvaluator.OperatorKinds(Map.of(), integers, integers)),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        new IntegerConditionEvaluator.OperatorKinds(
                                Map.of(), integers,
                                KindSet.of(FOREIGN.kind(ForeignKind.CHAR)))),
                () -> assertThat(equal).isEqualTo(MiniCpp.OPERATORS),
                () -> assertThat(equal.hashCode()).isEqualTo(MiniCpp.OPERATORS.hashCode()),
                () -> assertThat(different).isNotEqualTo(equal),
                () -> assertThat(different.hashCode()).isNotEqualTo(equal.hashCode()),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> {
                    final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                            .conditionals(ConditionalKeywords.c(), IntegerConditionEvaluator.of(
                                    IntegerConditionEvaluator.IdentifierPolicy.ZERO, foreign));
                    MiniCpp.run(builder, "#if 1\nT\n#endif", Map.of());
                }));
    }

    @Test
    @DisplayName("accessors and summaries are bounded and deterministic")
    void exposesConfiguration() {
        final IntegerConditionEvaluator evaluator = IntegerConditionEvaluator.of(
                IntegerConditionEvaluator.IdentifierPolicy.ZERO, MiniCpp.OPERATORS);

        assertAll(
                () -> assertThat(IntegerConditionEvaluator.IdentifierPolicy.values())
                        .containsExactly(
                                IntegerConditionEvaluator.IdentifierPolicy.ZERO,
                                IntegerConditionEvaluator.IdentifierPolicy.ERROR),
                () -> assertThat(evaluator.policy())
                        .isEqualTo(IntegerConditionEvaluator.IdentifierPolicy.ZERO),
                () -> assertThat(evaluator.kinds()).isSameAs(MiniCpp.OPERATORS),
                () -> assertThat(evaluator.toString())
                        .isEqualTo("IntegerConditionEvaluator[policy=ZERO, operators=24]"),
                () -> assertThat(MiniCpp.OPERATORS.toString()).startsWith("OperatorKinds[operators=24,"));
    }

    /**
     * Runs one expression between an if and endif directive.
     *
     * @param expression condition expression
     * @param policy ordinary identifier policy
     * @return completed fixture run
     */
    @NotNull
    private static MiniCpp.Run run(@NotNull final String expression,
            @NotNull final IntegerConditionEvaluator.IdentifierPolicy policy) {
        return runDocument("#if " + expression + "\nT\n#endif", policy);
    }

    /**
     * Runs one complete directive document with a selected evaluator policy.
     *
     * @param source complete source text
     * @param policy ordinary identifier policy
     * @return completed fixture run
     */
    @NotNull
    private static MiniCpp.Run runDocument(@NotNull final String source,
            @NotNull final IntegerConditionEvaluator.IdentifierPolicy policy) {
        final TokenPreprocessor.Builder builder = MiniCpp.directiveBuilder()
                .conditionals(ConditionalKeywords.c(), IntegerConditionEvaluator.of(policy, MiniCpp.OPERATORS));
        return MiniCpp.run(builder, source, Map.of());
    }

    /**
     * Runs one expression with a selected effective diagnostic policy.
     *
     * @param expression condition expression
     * @param policy effective diagnostic policy
     * @return completed fixture run
     */
    @NotNull
    private static MiniCpp.Run runWithPolicy(@NotNull final String expression,
            @NotNull final DiagnosticPolicy policy) {
        final TokenPreprocessor engine = MiniCpp.directiveBuilder().build();
        final SourceMap sources = SourceMap.create();
        final SourceUnit root = sources.addRoot(
                SourceText.of("condition.c", "#if " + expression + "\nT\n#endif"));
        final Diagnostics diagnostics = Diagnostics.create(policy);
        final ExpandedTokens output = engine.run(PreprocessRequest.of(root, diagnostics));
        return new MiniCpp.Run(root, diagnostics, output);
    }

    /**
     * Creates a classification backed entirely by a foreign registry.
     *
     * @return valid foreign classification
     */
    @NotNull
    private static IntegerConditionEvaluator.OperatorKinds foreignKinds() {
        return new IntegerConditionEvaluator.OperatorKinds(
                Map.of("+", FOREIGN.kind(ForeignKind.PLUS)),
                KindSet.of(FOREIGN.kind(ForeignKind.NUMBER)),
                KindSet.of(FOREIGN.kind(ForeignKind.CHAR)));
    }

    /**
     * Creates a classification with fixture literal sets and a custom operator map.
     *
     * @param operators custom operator map
     * @return validated classification
     */
    @NotNull
    private static IntegerConditionEvaluator.OperatorKinds newKinds(
            @NotNull final Map<String, de.splatgames.aether.nodes.kind.SyntaxKind> operators) {
        return new IntegerConditionEvaluator.OperatorKinds(
                operators,
                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.NUMBER)),
                KindSet.of(MiniCpp.KINDS.kind(MiniCpp.Kind.CHAR)));
    }

    /**
     * Returns the first diagnostic's plain message.
     *
     * @param diagnostics source collector
     * @return exact message text
     */
    @NotNull
    private static String message(@NotNull final Diagnostics diagnostics) {
        final Diagnostic diagnostic = diagnostics.snapshot().all().getFirst();
        return diagnostic.message().toPlainString();
    }

    /**
     * Declares a minimal incompatible condition kind registry.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ForeignKind implements KindDeclaration {
        /**
         * Integer literal.
         */
        NUMBER(KindSpec.token()),
        /**
         * Character literal.
         */
        CHAR(KindSpec.token()),
        /**
         * Addition operator.
         */
        PLUS(KindSpec.fixed("+")),
        /**
         * Error token.
         */
        UNKNOWN(KindSpec.errorToken()),
        /**
         * End of input.
         */
        EOF(KindSpec.eof()),
        /**
         * Root node.
         */
        ROOT(KindSpec.node()),
        /**
         * Error node.
         */
        ERROR(KindSpec.errorNode());

        /**
         * Registration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Creates one declaration.
         *
         * @param spec registration properties
         */
        ForeignKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns the registration properties.
         *
         * @return immutable kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}

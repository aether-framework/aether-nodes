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

package de.splatgames.aether.nodes.testkit.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.code.ExplanationRequirement;
import de.splatgames.aether.nodes.diagnostic.code.LintInfo;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyle;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies declaration rules V1 through V13, deterministic ordering and public API misuse handling.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeSpaceVerifierTest {

    /**
     * Default unrestricted numeric fixture space.
     */
    private static final CodeSpace SPACE = CodeSpace.numeric("ZZ").build();

    @Test
    @DisplayName("V1 reports malformed numeric and identifier ids without running dependent rules")
    void reportsInvalidIds() {
        final CodeSpace identifier = CodeSpace.identifier("net-kit").build();

        assertAll(
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0000", "invalid id")))
                        .containsExactly("V1 ZZ0000: not a valid id for code space ZZ (numeric form)"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZX001", "invalid id")))
                        .containsExactly("V1 ZZX001: not a valid id for code space ZZ (numeric form)"),
                () -> assertThat(verify(SPACE, code(SPACE, "zz2004", "invalid id")))
                        .containsExactly("V1 zz2004: not a valid id for code space ZZ (numeric form)"),
                () -> assertThat(verify(identifier, code(identifier, "net-kit:bad", "invalid id")))
                        .containsExactly(
                                "V1 net-kit:bad: not a valid id for code space net-kit (identifier form)"),
                () -> assertThat(verify(identifier, code(identifier, "ZZ0001", "invalid id")))
                        .containsExactly("V1 ZZ0001: not a valid id for code space net-kit (identifier form)"));
    }

    @Test
    @DisplayName("V2 distinguishes duplicate references from repeated occurrences of one reference")
    void detectsDistinctDuplicateIdsByIdentity() {
        final TestCode first = code(SPACE, "ZZ0001", "first");
        final TestCode second = code(SPACE, "ZZ0001", "second");
        final TestCode alongsideEnumBody = code(SampleCodes.SPACE, "ZZ0001", "alongside enum body");
        final String implementation = "de.splatgames.aether.nodes.testkit.diagnostic.TestCode";

        assertAll(
                () -> assertThat(CodeSpaceVerifier.verify(SPACE, List.of(first, second), List.of()))
                        .containsExactly("V2 ZZ0001: declared 2 times: " + implementation + ", " + implementation),
                () -> assertThat(CodeSpaceVerifier.verify(SPACE, List.of(first, first), List.of())).isEmpty(),
                () -> assertThat(CodeSpaceVerifier.verify(
                        SampleCodes.SPACE,
                        List.of(SampleCodes.FIRST, alongsideEnumBody),
                        List.of())).containsExactly(
                                "V2 ZZ0001: declared 2 times: SampleCodes.FIRST, " + implementation));
    }

    @Test
    @DisplayName("repeated references with a failed rule produce one problem")
    void ignoresRepeatedBrokenReferences() {
        final TestCode broken = code(SPACE, "ZZ0001", "  ");

        assertThat(CodeSpaceVerifier.verify(SPACE, List.of(broken, broken), List.of()))
                .containsExactly("V4 ZZ0001: summary is blank");
    }

    @Test
    @DisplayName("V3 reports a foreign key and a distinct same-key space identity")
    void reportsForeignSpaceIdentity() {
        final CodeSpace otherKey = CodeSpace.numeric("ZY").build();
        final CodeSpace sameKey = CodeSpace.numeric("ZZ").build();

        assertAll(
                () -> assertThat(verify(SPACE, code(otherKey, "ZZ0001", "foreign")))
                        .containsExactly("V3 ZZ0001: is declared in code space ZY, not in ZZ"),
                () -> assertThat(verify(SPACE, code(sameKey, "ZZ0001", "foreign")))
                        .containsExactly(
                                "V3 ZZ0001: is declared in a different CodeSpace instance with the key ZZ"));
    }

    @Test
    @DisplayName("V4 reports null blank overlong and lower-case-style summary violations")
    void checksLowercaseSummaryContract() {
        final String exactly120 = "x".repeat(120);
        final String overlong = "x".repeat(121);
        final String astralAtLimit = "x".repeat(118) + "\uD83D\uDE00";
        final String astralOverLimit = "x".repeat(119) + "\uD83D\uDE00";

        assertAll(
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", null)))
                        .containsExactly("V4 ZZ0001: summary() returned null"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "  ")))
                        .containsExactly("V4 ZZ0001: summary is blank"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", overlong)))
                        .containsExactly("V4 ZZ0001: summary is 121 UTF-16 units long, more than 120"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", exactly120))).isEmpty(),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", astralAtLimit))).isEmpty(),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", astralOverLimit)))
                        .containsExactly("V4 ZZ0001: summary is 121 UTF-16 units long, more than 120"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "Invalid port")))
                        .containsExactly("V4 ZZ0001: summary starts with an upper-case letter; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "invalid port. ")))
                        .containsExactly("V4 ZZ0001: summary ends with a period; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD"),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "UTF-8 is required"))).isEmpty(),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "2 files are invalid"))).isEmpty(),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "I/O failed"))).isEmpty(),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "A file is missing"))).isEmpty(),
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0001", "`port` is required"))).isEmpty());
    }

    @Test
    @DisplayName("V4 sentence style checks the initial and terminal characters independently")
    void checksSentenceSummaryContract() {
        final CodeSpace sentence = CodeSpace.numeric("ZS")
                .messageStyle(MessageStyle.SENTENCE)
                .build();

        assertAll(
                () -> assertThat(verify(sentence, code(sentence, "ZS0001", "invalid port")))
                        .containsExactly(
                                "V4 ZS0001: summary does not end in \".\", \"?\" or \"!\"; "
                                        + "code space ZS uses SENTENCE",
                                "V4 ZS0001: summary starts with a lower-case letter; code space ZS uses SENTENCE"),
                () -> assertThat(verify(sentence, code(sentence, "ZS0001", "Invalid port."))).isEmpty());
    }

    @Test
    @DisplayName("V5 checks declared and caller-supplied ranges but leaves unrestricted spaces alone")
    void checksNumericRanges() {
        final CodeSpace ranged = CodeSpace.numeric("ZR")
                .range(100, 199, "first")
                .build();
        final TestCode outside = code(ranged, "ZR0203", "outside range");
        final CodeRange allowed = new CodeRange(100, 199, "allowed");

        assertAll(
                () -> assertThat(verify(SPACE, code(SPACE, "ZZ0203", "unrestricted"))).isEmpty(),
                () -> assertThat(verify(ranged, outside))
                        .containsExactly("V5 ZR0203: number 203 is outside every declared range of code space ZR"),
                () -> assertThat(verify(ranged, code(ranged, "ZR0150", "inside"))).isEmpty(),
                () -> assertThat(CodeSpaceVerifier.verify(ranged, List.of(outside), List.of(allowed)))
                        .containsExactly(
                                "V5 ZR0203: number 203 is outside every declared range of code space ZR",
                                "V5 ZR0203: number 203 is outside the allowed ranges [100-199]"),
                () -> assertThat(CodeSpaceVerifier.verify(
                        ranged,
                        List.of(code(ranged, "ZR0150", "inside")),
                        List.of(allowed))).isEmpty());
    }

    @Test
    @DisplayName("identifier spaces reject numeric allowed ranges as caller misuse")
    void rejectsRangesForIdentifierSpace() {
        final CodeSpace identifier = CodeSpace.identifier("net-kit").build();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeSpaceVerifier.verify(
                        identifier,
                        List.of(code(identifier, "net-kit:BAD", "bad value")),
                        List.of(new CodeRange(1, 10, "unused"))))
                .withMessage("allowed ranges do not apply to the identifier-form code space `net-kit`");
    }

    @Test
    @DisplayName("V6 reports both a wrong and null string representation")
    void checksStringRepresentation() {
        final DiagnosticCode wrong = new WrongStringCode("ZZ0001", "ZZ0001!");
        final DiagnosticCode missing = new WrongStringCode("ZZ0002", null);

        assertAll(
                () -> assertThat(verify(SPACE, wrong))
                        .containsExactly("V6 ZZ0001: toString() returns \"ZZ0001!\" instead of the id"),
                () -> assertThat(verify(SPACE, missing))
                        .containsExactly("V6 ZZ0002: toString() returns null instead of the id"));
    }

    @Test
    @DisplayName("V7 resolves exact and lower-case numeric ids and does not resolve an unknown id")
    void acceptsResolvableRegistry() {
        assertThat(CodeSpaceVerifier.verify(
                SPACE,
                List.of(code(SPACE, "ZZ0001", "first"), code(SPACE, "ZZ0002", "second")),
                List.of())).isEmpty();
    }

    @Test
    @DisplayName("identifier codes use their suffix explanation path and reserve the default unknown probe")
    void verifiesIdentifierCodes() {
        final CodeSpace missing = CodeSpace.identifier("net-kit")
                .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
                .explanations(code -> null)
                .build();
        final CodeSpace complete = CodeSpace.identifier("net-kit")
                .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
                .explanations(code -> "# " + code.id() + "\n")
                .build();

        assertAll(
                () -> assertThat(verify(missing, code(missing, "net-kit:BAD_PORT", "bad port")))
                        .containsExactly("V10 net-kit:BAD_PORT: requires the explanation resource "
                                + "META-INF/aether-nodes/explain/net-kit/BAD_PORT.md, which is missing"),
                () -> assertThat(CodeSpaceVerifier.verify(
                        complete,
                        List.of(
                                code(complete, "net-kit:BAD_PORT", "bad port"),
                                code(complete, "net-kit:UNKNOWN_CODE", "reserved probe")),
                        List.of())).isEmpty());
    }

    @Test
    @DisplayName("V7 reports unstable ids for self lower-case and unknown probes")
    void reportsUnstableRegistryLookups() {
        final UnstableCode unstable = new UnstableCode();

        assertThat(verify(SPACE, unstable)).containsExactly(
                "V7 ZZ: a registry of these codes resolves the unknown id ZZ9999",
                "V7 ZZ0001: a registry of these codes does not resolve its own id",
                "V7 ZZ0001: a registry of these codes does not resolve the lower-case spelling zz0001");
    }

    @Test
    @DisplayName("V7 is skipped when V2 prevents a meaningful registry")
    void skipsRegistryAfterDuplicateId() {
        final TestCode first = code(SPACE, "ZZ0001", "first");
        final TestCode second = code(SPACE, "ZZ0001", "second");

        assertThat(CodeSpaceVerifier.verify(SPACE, List.of(first, second), List.of()))
                .allMatch(problem -> problem.startsWith("V2 "));
    }

    @Test
    @DisplayName("V7 converts a production-registry rejection to a space-keyed problem")
    void reportsRegistryRejection() {
        final CodeSpace sameKey = CodeSpace.numeric("ZZ").build();
        final RegistryRejectedCode unstable = new RegistryRejectedCode("ZZ0001", sameKey);
        final TestCode stable = code(SPACE, "ZZ0002", "stable declaration");

        assertThat(CodeSpaceVerifier.verify(SPACE, List.of(unstable, stable), List.of()))
                .containsExactly("V7 ZZ: the code registry rejected these codes: "
                        + "two distinct code spaces share the key ZZ");
    }

    @Test
    @DisplayName("V8 requires a template only for active framework declarations")
    void checksFrameworkTemplateRequirement() {
        final TestCode active = testCode(
                CodeSpace.FRAMEWORK, "AN1197", Severity.BUG, "active bug", null, null, false);
        final TestCode retired = testCode(
                CodeSpace.FRAMEWORK, "AN1198", Severity.ERROR, "retired error", null, null, true);
        final TestCode foreign = code(SPACE, "ZZ0001", "ordinary code");

        assertAll(
                () -> assertThat(verify(CodeSpace.FRAMEWORK, active)).containsExactly(
                        "V8 AN1197: has no message template; every active framework code declares one"),
                () -> assertThat(verify(CodeSpace.FRAMEWORK, retired)).isEmpty(),
                () -> assertThat(verify(SPACE, foreign)).isEmpty());
    }

    @Test
    @DisplayName("V9 checks lint severity unique names and group-name disjointness")
    void checksLintMetadata() {
        final LintInfo firstLint = new LintInfo("unused-port", LintLevel.WARN, null);
        final LintInfo secondLint = new LintInfo("shadowed-port", LintLevel.WARN, "unused-port");
        final TestCode wrongSeverity = testCode(
                SPACE, "ZZ0001", Severity.ERROR, "unused port", null, firstLint, false);
        final TestCode duplicateName = testCode(
                SPACE, "ZZ0002", Severity.WARNING, "duplicate lint", null, firstLint, false);
        final TestCode groupCollision = testCode(
                SPACE, "ZZ0003", Severity.WARNING, "group collision", null, secondLint, false);

        assertAll(
                () -> assertThat(verify(SPACE, wrongSeverity)).containsExactly(
                        "V9 ZZ0001: is a lint but its default severity is ERROR, not WARNING"),
                () -> assertThat(CodeSpaceVerifier.verify(
                        SPACE,
                        List.of(testCode(
                                        SPACE,
                                        "ZZ0001",
                                        Severity.WARNING,
                                        "first lint",
                                        null,
                                        firstLint,
                                        false),
                                duplicateName),
                        List.of())).containsExactly(
                                "V9 ZZ0001: lint name \"unused-port\" is also declared by ZZ0002"),
                () -> assertThat(CodeSpaceVerifier.verify(
                        SPACE,
                        List.of(testCode(
                                        SPACE,
                                        "ZZ0001",
                                        Severity.WARNING,
                                        "first lint",
                                        null,
                                        firstLint,
                                        false),
                                groupCollision),
                        List.of())).containsExactly(
                                "V9 ZZ0003: lint group \"unused-port\" is also the lint name of ZZ0001"),
                () -> assertThat(verify(
                        SPACE,
                        testCode(
                                SPACE,
                                "ZZ0004",
                                Severity.WARNING,
                                "valid lint",
                                null,
                                secondLint,
                                false))).isEmpty());
    }

    @Test
    @DisplayName("V10 applies each explanation requirement only to active non-bug severities")
    void checksRequiredExplanations() {
        final CodeSpace errors = CodeSpace.numeric("XE")
                .explanationRequirement(ExplanationRequirement.ERRORS_AND_WARNINGS)
                .explanations(code -> null)
                .build();
        final CodeSpace all = CodeSpace.numeric("XA")
                .explanationRequirement(ExplanationRequirement.ALL)
                .explanations(code -> null)
                .build();
        final CodeSpace none = CodeSpace.numeric("XN")
                .explanationRequirement(ExplanationRequirement.NONE)
                .explanations(code -> null)
                .build();

        assertAll(
                () -> assertThat(verify(errors, code(errors, "XE0001", "missing error")))
                        .containsExactly("V10 XE0001: requires the explanation resource "
                                + "META-INF/aether-nodes/explain/XE/XE0001.md, which is missing"),
                () -> assertThat(verify(
                        errors,
                        testCode(errors, "XE0002", Severity.HINT, "hint", null, null, false))).isEmpty(),
                () -> assertThat(verify(
                        errors,
                        testCode(errors, "XE0003", Severity.BUG, "bug", null, null, false))).isEmpty(),
                () -> assertThat(verify(
                        errors,
                        testCode(errors, "XE0004", Severity.ERROR, "retired", null, null, true))).isEmpty(),
                () -> assertThat(verify(
                        all,
                        testCode(all, "XA0001", Severity.HINT, "hint", null, null, false)))
                        .containsExactly("V10 XA0001: requires the explanation resource "
                                + "META-INF/aether-nodes/explain/XA/XA0001.md, which is missing"),
                () -> assertThat(verify(none, code(none, "XN0001", "none required"))).isEmpty());
    }

    @Test
    @DisplayName("V11 reports BOM CR unpaired-surrogate size heading and source failures")
    void checksExplanationContent() {
        assertAll(
                () -> assertExplanationProblem(
                        "XB", "\uFEFF# XB0001\ntext", "starts with a byte-order mark"),
                () -> assertExplanationProblem(
                        "XC", "# XC0001\r\ntext", "contains a carriage return at offset 8"),
                () -> assertExplanationProblem(
                        "XS", "# XS0001\na\uD800b", "is not valid UTF-8: unpaired surrogate at offset 10"),
                () -> assertExplanationProblem(
                        "XH", "wrong heading\n", "starts with \"wrong heading\" instead of \"# XH0001\""),
                () -> assertExplanationProblem(
                        "XQ", "", "starts with \"\" instead of \"# XQ0001\""));
    }

    @Test
    @DisplayName("V11 accepts the byte limit and reports one byte more from a custom source")
    void checksExplanationByteLimit() {
        final String heading = "# XZ0001\n";
        final String atLimit = heading + "x".repeat(65_536 - heading.length());
        final String overLimit = atLimit + "x";
        final CodeSpace accepted = explanationSpace("XZ", atLimit);
        final CodeSpace oversized = explanationSpace("XY", overLimit.replace("XZ0001", "XY0001"));

        assertAll(
                () -> assertThat(verify(accepted, code(accepted, "XZ0001", "accepted"))).isEmpty(),
                () -> assertThat(verify(oversized, code(oversized, "XY0001", "oversized")))
                        .containsExactly("V11 XY0001: explanation META-INF/aether-nodes/explain/XY/XY0001.md "
                                + "is 65537 bytes, more than 65536"));
    }

    @Test
    @DisplayName("V11 converts explanation-source exceptions to stable problems")
    void reportsExplanationSourceFailures() {
        final CodeSpace stateFailure = CodeSpace.numeric("XI")
                .explanations(code -> {
                    throw new IllegalStateException("resource too large");
                })
                .build();
        final CodeSpace otherFailure = CodeSpace.numeric("XJ")
                .explanations(code -> {
                    throw new IllegalArgumentException("broken source");
                })
                .build();

        assertAll(
                () -> assertThat(verify(stateFailure, code(stateFailure, "XI0001", "state failure")))
                        .containsExactly("V11 XI0001: explanation META-INF/aether-nodes/explain/XI/XI0001.md "
                                + "cannot be read: resource too large"),
                () -> assertThat(verify(otherFailure, code(otherFailure, "XJ0001", "other failure")))
                        .containsExactly("V11 XJ0001: the explanation source failed for "
                                + "META-INF/aether-nodes/explain/XJ/XJ0001.md: "
                                + "IllegalArgumentException: broken source"));
    }

    @Test
    @DisplayName("V11 propagates errors from an explanation source unchanged")
    void propagatesExplanationSourceErrors() {
        final AssertionError failure = new AssertionError("broken source invariant");
        final CodeSpace space = CodeSpace.numeric("XE")
                .explanations(code -> {
                    throw failure;
                })
                .build();

        assertThatThrownBy(() -> verify(space, code(space, "XE0001", "error source")))
                .isSameAs(failure);
    }

    @Test
    @DisplayName("V11 reads a valid committed class-path explanation")
    void acceptsClasspathExplanation() {
        assertThat(verify(SampleCodes.SPACE, SampleCodes.FIRST)).isEmpty();
    }

    @Test
    @DisplayName("V12 checks both message style rules and label line breaks")
    void checksTemplateRules() {
        final TestCode upper = testCode(
                SPACE,
                "ZZ0001",
                Severity.INFO,
                "valid summary",
                MessageTemplate.of("Expected value."),
                null,
                false);
        final CodeSpace sentence = CodeSpace.numeric("ZT").messageStyle(MessageStyle.SENTENCE).build();
        final TestCode lowerSentence = testCode(
                sentence,
                "ZT0001",
                Severity.INFO,
                "Valid summary.",
                MessageTemplate.of("expected value"),
                null,
                false);

        assertAll(
                () -> assertThat(verify(SPACE, upper)).containsExactly(
                        "V12 ZZ0001: template ends with a period; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD",
                        "V12 ZZ0001: template starts with an upper-case letter; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD"),
                () -> assertThat(verify(sentence, lowerSentence)).containsExactly(
                        "V12 ZT0001: template does not end in \".\", \"?\" or \"!\"; "
                                + "code space ZT uses SENTENCE",
                        "V12 ZT0001: template starts with a lower-case letter; code space ZT uses SENTENCE"),
                () -> assertThat(CodeSpaceVerifier.verify(
                        LabelCodes.EXPECTED_LABEL.space(),
                        List.of(LabelCodes.EXPECTED_LABEL),
                        List.of())).containsExactly("V12 XL0001: label template contains a line break"),
                () -> assertThat(CodeSpaceVerifier.verify(
                        LabelCodes.EXPECTED.space(),
                        List.of(LabelCodes.EXPECTED),
                        List.of())).isEmpty());
    }

    @Test
    @DisplayName("V13 rejects illegal in framework summaries and templates only")
    void checksFrameworkTerminology() {
        final TestCode framework = testCode(
                CodeSpace.FRAMEWORK,
                "AN1196",
                Severity.BUG,
                "Illegal state",
                MessageTemplate.of("{count} files are illegally encoded"),
                null,
                false);
        final TestCode extension = testCode(
                SPACE,
                "ZZ0001",
                Severity.BUG,
                "Illegal state",
                MessageTemplate.of("{count} files are illegally encoded"),
                null,
                false);

        assertAll(
                () -> assertThat(verify(CodeSpace.FRAMEWORK, framework)).containsExactly(
                        "V4 AN1196: summary starts with an upper-case letter; "
                                + "code space AN uses LOWERCASE_NO_PERIOD",
                        "V13 AN1196: summary contains \"illegal\"; framework messages say \"invalid\"",
                        "V13 AN1196: template contains \"illegal\"; framework messages say \"invalid\""),
                () -> assertThat(verify(SPACE, extension)).containsExactly(
                        "V4 ZZ0001: summary starts with an upper-case letter; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD"));
    }

    @Test
    @DisplayName("case-insensitive checks remain stable under the Turkish default locale")
    void usesRootLocale() {
        final Locale original = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            final TestCode framework = testCode(
                    CodeSpace.FRAMEWORK,
                    "AN1195",
                    Severity.BUG,
                    "ILLEGAL state",
                    MessageTemplate.of("invalid state"),
                    null,
                    false);

            assertThat(verify(CodeSpace.FRAMEWORK, framework))
                    .contains("V13 AN1195: summary contains \"illegal\"; framework messages say \"invalid\"");
            assertThat(verify(SPACE, code(SPACE, "ZZ0001", "valid"))).isEmpty();
        } finally {
            Locale.setDefault(original);
        }
    }

    @Test
    @DisplayName("problem ordering and returned-list immutability are deterministic")
    void sortsDeterministicallyAndReturnsUnmodifiableList() {
        final TestCode first = code(SPACE, "ZZ0002", "Invalid value.");
        final TestCode second = code(SPACE, "ZZ0001", "Invalid value.");

        final List<String> firstRun = CodeSpaceVerifier.verify(SPACE, List.of(first, second), List.of());
        final List<String> secondRun = CodeSpaceVerifier.verify(SPACE, List.of(first, second), List.of());

        assertAll(
                () -> assertThat(firstRun).containsExactly(
                        "V4 ZZ0001: summary ends with a period; code space ZZ uses LOWERCASE_NO_PERIOD",
                        "V4 ZZ0001: summary starts with an upper-case letter; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD",
                        "V4 ZZ0002: summary ends with a period; code space ZZ uses LOWERCASE_NO_PERIOD",
                        "V4 ZZ0002: summary starts with an upper-case letter; "
                                + "code space ZZ uses LOWERCASE_NO_PERIOD"),
                () -> assertThat(secondRun).isEqualTo(firstRun),
                () -> assertThatThrownBy(() -> firstRun.add("mutation"))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("verify rejects null arguments elements and mandatory accessor results")
    void rejectsNulls() {
        final List<DiagnosticCode> nullElement = new ArrayList<>();
        nullElement.add(null);
        final TestCode nullId = new TestCode(SPACE, null, Severity.INFO, "summary", null, null, false);
        final TestCode nullSpace = new TestCode(null, "ZZ0001", Severity.INFO, "summary", null, null, false);
        final TestCode nullSeverity = new TestCode(SPACE, "ZZ0001", null, "summary", null, null, false);

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpaceVerifier.verify(null, List.of(), List.of()))
                        .withMessage("space"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpaceVerifier.verify(SPACE, null, List.of()))
                        .withMessage("codes"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpaceVerifier.verify(SPACE, nullElement, List.of())),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> CodeSpaceVerifier.verify(SPACE, List.of(), null))
                        .withMessage("allowedRanges"),
                () -> assertThatNullPointerException().isThrownBy(() -> verify(SPACE, nullId))
                        .withMessageContaining("TestCode.id()"),
                () -> assertThatNullPointerException().isThrownBy(() -> verify(SPACE, nullSpace))
                        .withMessageContaining("TestCode.space()"),
                () -> assertThatNullPointerException().isThrownBy(() -> verify(SPACE, nullSeverity))
                        .withMessageContaining("TestCode.defaultSeverity()"));
    }

    /**
     * Creates an ordinary active error code in one line.
     *
     * @param space owning space
     * @param id wire id
     * @param summary summary, including intentional null
     * @return test declaration
     */
    @NotNull
    private static TestCode code(@NotNull final CodeSpace space,
            @NotNull final String id,
            @Nullable final String summary) {
        return testCode(space, id, Severity.ERROR, summary, null, null, false);
    }

    /**
     * Creates a fully configured declaration fixture.
     *
     * @param space owning space
     * @param id wire id
     * @param severity default severity
     * @param summary summary, including intentional null
     * @param template optional template
     * @param lint optional lint metadata
     * @param retired retirement state
     * @return test declaration
     */
    @NotNull
    private static TestCode testCode(@NotNull final CodeSpace space,
            @NotNull final String id,
            @NotNull final Severity severity,
            @Nullable final String summary,
            @Nullable final MessageTemplate template,
            @Nullable final LintInfo lint,
            final boolean retired) {
        return new TestCode(space, id, severity, summary, template, lint, retired);
    }

    /**
     * Runs verification for one declaration without range restrictions.
     *
     * @param space expected owning space
     * @param code declaration
     * @return rendered problems
     */
    @NotNull
    private static List<String> verify(@NotNull final CodeSpace space, @NotNull final DiagnosticCode code) {
        return CodeSpaceVerifier.verify(space, List.of(code), List.of());
    }

    /**
     * Builds a custom-source space returning one fixed explanation.
     *
     * @param prefix numeric prefix
     * @param explanation returned explanation text
     * @return configured space
     */
    @NotNull
    private static CodeSpace explanationSpace(@NotNull final String prefix,
            @NotNull final String explanation) {
        return CodeSpace.numeric(prefix).explanations(code -> explanation).build();
    }

    /**
     * Asserts that fixed explanation text produces one problem containing the expected fragment.
     *
     * @param prefix numeric prefix
     * @param explanation returned explanation text
     * @param fragment required problem fragment
     */
    private static void assertExplanationProblem(@NotNull final String prefix,
            @NotNull final String explanation,
            @NotNull final String fragment) {
        final CodeSpace space = explanationSpace(prefix, explanation);
        final String id = prefix + "0001";

        assertThat(verify(space, code(space, id, "explanation fixture")))
                .singleElement()
                .asString()
                .contains(fragment);
    }

    /**
     * Supplies a declaration whose debug representation intentionally violates V6.
     *
     * @param id stable wire id
     * @param rendered configured debug result, including null
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record WrongStringCode(@NotNull String id, @Nullable String rendered) implements DiagnosticCode {

        /**
         * Returns the shared fixture space.
         *
         * @return numeric fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns informational severity.
         *
         * @return {@link Severity#INFO}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.INFO;
        }

        /**
         * Returns a valid summary.
         *
         * @return {@code wrong rendering}
         */
        @NotNull
        @Override
        public String summary() {
            return "wrong rendering";
        }

        /**
         * Returns the deliberately broken representation.
         *
         * @return configured value, including null
         */
        @Nullable
        @Override
        public String toString() {
            return this.rendered;
        }
    }

    /**
     * Changes its owning space after metadata capture so production-registry construction rejects the declarations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RegistryRejectedCode implements DiagnosticCode {

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Distinct same-key space returned after metadata capture.
         */
        @NotNull
        private final CodeSpace laterSpace;

        /**
         * Number of owning-space reads already performed.
         */
        private int spaceReads;

        /**
         * Creates one declaration whose first owning-space read remains valid.
         *
         * @param id stable wire id
         * @param laterSpace distinct same-key space returned later
         */
        private RegistryRejectedCode(@NotNull final String id, @NotNull final CodeSpace laterSpace) {
            this.id = id;
            this.laterSpace = laterSpace;
        }

        /**
         * Returns the stable wire id.
         *
         * @return configured id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the expected space once and a distinct same-key space thereafter.
         *
         * @return expected space for metadata capture, then the configured later space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            this.spaceReads++;
            return this.spaceReads == 1 ? SPACE : this.laterSpace;
        }

        /**
         * Returns informational severity.
         *
         * @return {@link Severity#INFO}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.INFO;
        }

        /**
         * Returns a valid summary.
         *
         * @return {@code registry rejection}
         */
        @NotNull
        @Override
        public String summary() {
            return "registry rejection";
        }

        /**
         * Returns the stable wire id.
         *
         * @return configured id
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }

    /**
     * Changes its id after the verifier's metadata snapshot to expose all V7 lookup checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class UnstableCode implements DiagnosticCode {

        /**
         * Number of id reads already performed.
         */
        private int reads;

        /**
         * Creates the initially stable fixture.
         */
        private UnstableCode() {
        }

        /**
         * Returns one id for the metadata snapshot and another for registry construction.
         *
         * @return {@code ZZ0001} once, then {@code ZZ9999}
         */
        @NotNull
        @Override
        public String id() {
            this.reads++;
            return this.reads == 1 ? "ZZ0001" : "ZZ9999";
        }

        /**
         * Returns the shared fixture space.
         *
         * @return numeric fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns informational severity.
         *
         * @return {@link Severity#INFO}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.INFO;
        }

        /**
         * Returns a valid summary.
         *
         * @return {@code unstable id}
         */
        @NotNull
        @Override
        public String summary() {
            return "unstable id";
        }

        /**
         * Returns the id captured by the verifier before registry construction.
         *
         * @return {@code ZZ0001}
         */
        @NotNull
        @Override
        public String toString() {
            return "ZZ0001";
        }
    }
}

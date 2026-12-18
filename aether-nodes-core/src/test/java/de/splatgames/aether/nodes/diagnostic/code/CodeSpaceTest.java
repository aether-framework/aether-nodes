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

package de.splatgames.aether.nodes.diagnostic.code;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.MessageStyle;
import java.net.URI;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies code-space grammars, builder policy, declarations and framework ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeSpaceTest {

    @Test
    @DisplayName("numeric factories enforce prefix grammar and framework reservation")
    void validatesNumericPrefixes() {
        assertAll(
                () -> assertThat(CodeSpace.numeric("MC").build().key()).isEqualTo("MC"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.numeric("AN"))
                        .withMessageContaining("reserved"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.numeric("A")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.numeric("ABCDE")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.numeric("Ab")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.numeric("A1")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.numeric("")),
                () -> assertThatNullPointerException().isThrownBy(() -> CodeSpace.numeric(null))
                        .withMessage("prefix"));
    }

    @Test
    @DisplayName("identifier factories enforce namespace grammar and reservations")
    void validatesIdentifierNamespaces() {
        assertAll(
                () -> assertThat(CodeSpace.identifier("net-kit").build().key()).isEqualTo("net-kit"),
                () -> assertThat(CodeSpace.identifier("n").build().key()).isEqualTo("n"),
                () -> assertThat(CodeSpace.identifier("a".repeat(32)).build().key()).hasSize(32),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("aether-x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("aether")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("an")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("Net")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("net_kit")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("-net")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> CodeSpace.identifier("net-")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeSpace.identifier("a".repeat(33))));
    }

    @Test
    @DisplayName("numeric acceptance is exact ASCII case-sensitive and excludes zero")
    void acceptsNumericIds() {
        final CodeSpace space = CodeSpace.numeric("MC").build();

        assertAll(
                () -> assertThat(space.accepts("MC0001")).isTrue(),
                () -> assertThat(space.accepts("MC9999")).isTrue(),
                () -> assertThat(space.accepts("MC0000")).isFalse(),
                () -> assertThat(space.accepts("mc0001")).isFalse(),
                () -> assertThat(space.accepts("MC0001 ")).isFalse(),
                () -> assertThat(space.accepts("MC0001\n")).isFalse(),
                () -> assertThat(space.accepts("MC٠٠٠١")).isFalse());
    }

    @Test
    @DisplayName("identifier acceptance requires the exact namespace and upper-case part")
    void acceptsIdentifierIds() {
        final CodeSpace space = CodeSpace.identifier("net-kit").build();

        assertAll(
                () -> assertThat(space.accepts("net-kit:BAD_PORT")).isTrue(),
                () -> assertThat(space.accepts("net-kit:X1")).isTrue(),
                () -> assertThat(space.accepts("net-kit:" + "A".repeat(64))).isTrue(),
                () -> assertThat(space.accepts("net-kit:" + "A".repeat(65))).isFalse(),
                () -> assertThat(space.accepts("other:BAD_PORT")).isFalse(),
                () -> assertThat(space.accepts("net-kit:bad_port")).isFalse(),
                () -> assertThat(space.accepts("net-kit:BAD__PORT")).isFalse());
    }

    @Test
    @DisplayName("builder defaults are copied and each build has identity")
    void appliesDefaultsAndCopiesBuilder() {
        final CodeSpace.Builder builder = CodeSpace.numeric("MC");
        final CodeSpace first = builder.build();
        final CodeSpace second = builder.displayName("Mini Compiler")
                .messageStyle(MessageStyle.SENTENCE)
                .explanationRequirement(ExplanationRequirement.ALL)
                .build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first).isNotEqualTo(CodeSpace.numeric("MC").build()),
                () -> assertThat(first.displayName()).isEqualTo("MC"),
                () -> assertThat(first.documentationBase()).isNull(),
                () -> assertThat(first.messageStyle()).isEqualTo(MessageStyle.LOWERCASE_NO_PERIOD),
                () -> assertThat(first.explanationRequirement()).isEqualTo(ExplanationRequirement.NONE),
                () -> assertThat(first.ranges()).isEmpty(),
                () -> assertThat(second.displayName()).isEqualTo("Mini Compiler"),
                () -> assertThat(second.messageStyle()).isEqualTo(MessageStyle.SENTENCE));
    }

    @Test
    @DisplayName("documentation bases must be absolute hierarchical fragment-free directories")
    void validatesDocumentationBases() {
        final CodeSpace.Builder builder = CodeSpace.numeric("MC");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        builder.documentationBase(URI.create("https://example.invalid/codes"))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        builder.documentationBase(URI.create("mailto:x@y"))),
                () -> assertThatIllegalArgumentException().isThrownBy(() ->
                        builder.documentationBase(URI.create("https://example.invalid/codes/#part"))),
                () -> assertThat(builder.documentationBase(URI.create("https://example.invalid/codes/"))
                        .build().documentationBase()).hasToString("https://example.invalid/codes/"),
                () -> assertThat(builder.documentationBase(null).build().documentationBase()).isNull());
    }

    @Test
    @DisplayName("documentation links append numeric and identifier ids without URI resolution")
    void appendsDocumentationIds() {
        final CodeSpace numeric = CodeSpace.numeric("MC")
                .documentationBase(URI.create("https://example.invalid/codes/"))
                .build();
        final DiagnosticCode numericCode = numeric.declare("MC2004", Severity.ERROR, "invalid port");
        final CodeSpace identifier = CodeSpace.identifier("net-kit")
                .documentationBase(URI.create("https://example.invalid/codes/"))
                .build();
        final DiagnosticCode identifierCode = identifier.declare(
                "net-kit:BAD_PORT", Severity.ERROR, "invalid port");

        assertAll(
                () -> assertThat(numeric.documentationFor(numericCode))
                        .hasToString("https://example.invalid/codes/MC2004"),
                () -> assertThat(identifier.documentationFor(identifierCode))
                        .hasToString("https://example.invalid/codes/net-kit:BAD_PORT"),
                () -> assertThat(numeric.documentationFor(identifierCode)).isNull(),
                () -> assertThat(CodeSpace.numeric("ZZ").build().documentationFor(numericCode)).isNull());
    }

    @Test
    @DisplayName("code-space lookups reject codes owned by a distinct same-key space")
    void rejectsSameKeyForeignCodes() {
        final CodeSpace space = CodeSpace.numeric("MC")
                .documentationBase(URI.create("https://example.invalid/codes/"))
                .range(2_000, 2_999, "two")
                .build();
        final DiagnosticCode foreign = CodeSpace.numeric("MC").build()
                .declare("MC2004", Severity.ERROR, "foreign");

        assertAll(
                () -> assertThat(space.documentationFor(foreign)).isNull(),
                () -> assertThat(space.rangeOf(foreign)).isNull());
    }

    @Test
    @DisplayName("ranges reject invalid overlap and identifier-space use")
    void validatesRanges() {
        final CodeSpace.Builder numeric = CodeSpace.numeric("MC").range(1, 10, "one");

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> numeric.range(1, 0, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> numeric.range(0, 5, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> numeric.range(1, 10_000, "x")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> numeric.range(10, 20, "overlap"))
                        .withMessageContaining("overlaps"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeSpace.identifier("net").range(1, 2, "x")));
    }

    @Test
    @DisplayName("ranges sort by first endpoint and classify only accepted numeric codes")
    void classifiesNumericRanges() {
        final CodeSpace space = CodeSpace.numeric("MC")
                .range(3_000, 3_999, "three")
                .range(1, 999, "one")
                .range(2_000, 2_999, "two")
                .build();
        final DiagnosticCode allocated = space.declare("MC2004", Severity.ERROR, "allocated");
        final DiagnosticCode gap = space.declare("MC1500", Severity.ERROR, "gap");
        final DiagnosticCode identifier = CodeSpace.identifier("net").build()
                .declare("net:X", Severity.ERROR, "identifier");

        assertAll(
                () -> assertThat(space.ranges()).extracting(CodeRange::first).containsExactly(1, 2_000, 3_000),
                () -> assertThat(space.rangeOf(allocated)).isEqualTo(new CodeRange(2_000, 2_999, "two")),
                () -> assertThat(space.rangeOf(gap)).isNull(),
                () -> assertThat(space.rangeOf(identifier)).isNull());
    }

    @Test
    @DisplayName("declaration validates ids and summaries but not numeric allocations")
    void declaresAdHocCodes() {
        final CodeSpace numeric = CodeSpace.numeric("MC").build();
        final DiagnosticCode code = numeric.declare("MC2004", Severity.ERROR, "invalid port");
        final DiagnosticCode equal = numeric.declare("MC2004", Severity.WARNING, "different summary");
        final DiagnosticCode equalAcrossSpace = CodeSpace.numeric("MC").build()
                .declare("MC2004", Severity.INFO, "other");

        assertAll(
                () -> assertThat(code).isNotSameAs(equal).isEqualTo(equal).isEqualTo(equalAcrossSpace),
                () -> assertThat(code).hasSameHashCodeAs(equalAcrossSpace),
                () -> assertThat(code.id()).isEqualTo("MC2004"),
                () -> assertThat(code.space()).isSameAs(numeric),
                () -> assertThat(code.defaultSeverity()).isEqualTo(Severity.ERROR),
                () -> assertThat(code.summary()).isEqualTo("invalid port"),
                () -> assertThat(code.template()).isNull(),
                () -> assertThat(code.lint()).isNull(),
                () -> assertThat(code.retired()).isFalse(),
                () -> assertThat(code.toString()).isEqualTo("MC2004"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> numeric.declare("other:X", Severity.ERROR, "bad")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> numeric.declare("MC2004", Severity.ERROR, " ")));
    }

    @Test
    @DisplayName("templated declaration retains its pattern and id-based equality")
    void declaresAdHocCodesWithTemplates() {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode templated = space.declare(
                "MC2004", Severity.ERROR, "invalid port", "port {port} is invalid");
        final DiagnosticCode plain = space.declare("MC2004", Severity.WARNING, "other summary");

        assertAll(
                () -> assertThat(templated.template())
                        .hasToString("port {port} is invalid"),
                () -> assertThat(templated).isEqualTo(plain).hasSameHashCodeAs(plain));
    }

    @Test
    @DisplayName("templated declaration rejects invalid pattern and existing invalid metadata")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsInvalidTemplatedDeclarations() {
        final CodeSpace space = CodeSpace.numeric("MC").build();

        assertAll(
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> space.declare(
                                "MC2004", Severity.ERROR, "invalid port", null))
                        .withMessage("pattern"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> space.declare(
                                "MC2004", Severity.ERROR, "invalid port", "{")),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> space.declare(
                                "other:X", Severity.ERROR, "invalid port", "port {port}"))
                        .withMessage("code other:X does not match NUMERIC space MC"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> space.declare(
                                "MC2004", Severity.ERROR, " ", "port {port}"))
                        .withMessage("diagnostic code summary must not be blank: MC2004"));
    }

    @Test
    @DisplayName("spaces default to the shared classpath explanation source")
    void defaultsExplanationSource() {
        final CodeSpace space = CodeSpace.numeric("ZZ").build();

        assertAll(
                () -> assertThat(space.explanations()).isSameAs(ExplanationSource.classpath()),
                () -> assertThat(space.explanations()).isSameAs(space.explanations()),
                () -> assertThat(CodeSpace.FRAMEWORK.explanations())
                        .isSameAs(ExplanationSource.classpath()));
    }

    @Test
    @DisplayName("configured explanation source serves accepted codes")
    void findsConfiguredExplanations() {
        final ExplanationSource source = code -> "# " + code.id();
        final CodeSpace space = CodeSpace.numeric("ZZ").explanations(source).build();
        final DiagnosticCode code = space.declare("ZZ0001", Severity.ERROR, "fixture");

        assertAll(
                () -> assertThat(space.explanations()).isSameAs(source),
                () -> assertThat(space.explanation(code)).isEqualTo("# ZZ0001"),
                () -> assertThat(CodeSpace.numeric("ZY").explanations(ExplanationSource.none()).build()
                        .explanation(CodeSpace.numeric("ZY").build()
                                .declare("ZY0001", Severity.ERROR, "fixture"))).isNull());
    }

    @Test
    @DisplayName("explanation rejects null and ignores foreign codes without consulting the source")
    void validatesExplanationLookup() {
        final ExplanationSource source = code -> {
            throw new AssertionError("foreign code reached explanation source");
        };
        final CodeSpace space = CodeSpace.numeric("ZZ").explanations(source).build();
        final DiagnosticCode foreign = CodeSpace.numeric("ZY").build()
                .declare("ZY0001", Severity.ERROR, "fixture");
        final DiagnosticCode sameKeyForeign = CodeSpace.numeric("ZZ").build()
                .declare("ZZ0001", Severity.ERROR, "fixture");

        assertAll(
                () -> assertThat(space.explanation(foreign)).isNull(),
                () -> assertThat(space.explanation(sameKeyForeign)).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> space.explanation(null))
                        .withMessage("code"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                CodeSpace.numeric("ZZ").explanations(null))
                        .withMessage("source"));
    }

    @Test
    @DisplayName("reused builders retain explicit explanation sources without changing built spaces")
    void copiesExplanationSourceFromReusableBuilder() {
        final CodeSpace.Builder builder = CodeSpace.numeric("ZZ");
        final CodeSpace before = builder.build();
        final ExplanationSource source = ExplanationSource.none();
        final CodeSpace first = builder.explanations(source).build();
        final CodeSpace second = builder.build();
        final CodeSpace fresh = CodeSpace.numeric("ZY").build();

        assertAll(
                () -> assertThat(before.explanations()).isSameAs(ExplanationSource.classpath()),
                () -> assertThat(first.explanations()).isSameAs(source),
                () -> assertThat(second.explanations()).isSameAs(source),
                () -> assertThat(fresh.explanations()).isSameAs(ExplanationSource.classpath()));
    }

    @Test
    @DisplayName("framework space exposes the complete contiguous allocation table")
    void exposesFrameworkSpace() {
        final CodeSpace space = CodeSpace.FRAMEWORK;
        final List<CodeRange> ranges = space.ranges();
        final DiagnosticCode infrastructure = space.declare("AN1101", Severity.ERROR, "limit reached");

        assertAll(
                () -> assertThat(space.key()).isEqualTo("AN"),
                () -> assertThat(space.form()).isEqualTo(CodeForm.NUMERIC),
                () -> assertThat(space.displayName()).isEqualTo("Aether Nodes"),
                () -> assertThat(space.messageStyle()).isEqualTo(MessageStyle.LOWERCASE_NO_PERIOD),
                () -> assertThat(space.explanationRequirement())
                        .isEqualTo(ExplanationRequirement.ERRORS_AND_WARNINGS),
                () -> assertThat(space.documentationBase()).isNull(),
                () -> assertThat(space.documentationFor(infrastructure)).isNull(),
                () -> assertThat(ranges).hasSize(22),
                () -> assertThat(ranges.getFirst().first()).isEqualTo(1),
                () -> assertThat(ranges.getLast().last()).isEqualTo(1_199),
                () -> assertThat(ranges).allSatisfy(range ->
                        assertThat(range.first()).isLessThanOrEqualTo(range.last())),
                () -> assertThat(space.rangeOf(infrastructure).category()).isEqualTo("diagnostics infrastructure"));
        for (int index = 1; index < ranges.size(); index++) {
            assertThat(ranges.get(index).first()).isEqualTo(ranges.get(index - 1).last() + 1);
        }
    }
}

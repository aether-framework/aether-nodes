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

package de.splatgames.aether.nodes;

import de.splatgames.aether.nodes.LanguageBuilderTest.LanguageTestSupport;

import de.splatgames.aether.nodes.control.ControlCodes;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeSpace;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.nodes.diagnostic.report.ReportingCodes;
import de.splatgames.aether.nodes.lex.LexCodes;
import de.splatgames.aether.nodes.parse.ParseCodes;
import de.splatgames.aether.nodes.pipeline.PipelineCodes;
import de.splatgames.aether.nodes.source.resource.SourceCodes;
import de.splatgames.aether.nodes.syntax.SyntaxCodes;
import de.splatgames.aether.nodes.tree.TreeCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies complete framework-code registration and language-code composition.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LanguageCodesTest {

    @Test
    @DisplayName("default registry exposes the first code from every core area")
    void registersCoreAreas() {
        final Language language = LanguageTestSupport.valueLanguage();

        assertAll(
                () -> assertThat(language.codes().find("AN0001")).isSameAs(SourceCodes.CANNOT_READ),
                () -> assertThat(language.codes().find("AN0100")).isSameAs(LexCodes.UNEXPECTED_CHARACTER),
                () -> assertThat(language.codes().find("AN0200")).isSameAs(ParseCodes.EXPECTED_TOKEN),
                () -> assertThat(language.codes().find("AN0301")).isSameAs(SyntaxCodes.LOSSLESS_MISMATCH),
                () -> assertThat(language.codes().find("AN0310")).isSameAs(TreeCodes.ATTRIBUTE_CYCLE),
                () -> assertThat(language.codes().find("AN0500")).isSameAs(PipelineCodes.PHASE_FAILED),
                () -> assertThat(language.codes().find("AN0600")).isSameAs(ControlCodes.STEP_LIMIT_EXCEEDED),
                () -> assertThat(language.codes().find("AN1101")).isSameAs(ReportingCodes.ERROR_LIMIT_REACHED),
                () -> assertThat(language.codes().spaces()).containsExactly(CodeSpace.FRAMEWORK));
    }

    @Test
    @DisplayName("default registry contains every constant of all eight core code enums")
    void registersEveryCoreConstant() {
        final Language language = LanguageTestSupport.valueLanguage();

        assertAll(
                () -> assertRegistered(language, SourceCodes.values()),
                () -> assertRegistered(language, LexCodes.values()),
                () -> assertRegistered(language, ParseCodes.values()),
                () -> assertRegistered(language, SyntaxCodes.values()),
                () -> assertRegistered(language, TreeCodes.values()),
                () -> assertRegistered(language, PipelineCodes.values()),
                () -> assertRegistered(language, ControlCodes.values()),
                () -> assertRegistered(language, ReportingCodes.values()));
    }

    @Test
    @DisplayName("language code enum establishes its space and registers its constants")
    void registersLanguageCodes() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .codes(TinyCodes.class)
                .build();

        assertAll(
                () -> assertThat(language.codeSpace()).isSameAs(TinyCodes.SPACE),
                () -> assertThat(language.codes().find("tiny:BAD_VALUE")).isSameAs(TinyCodes.BAD_VALUE),
                () -> assertThat(language.codes().spaces())
                        .containsExactly(CodeSpace.FRAMEWORK, TinyCodes.SPACE));
    }

    @Test
    @DisplayName("toBuilder preserves registered language codes and first code space")
    void copiesLanguageCodes() {
        final Language original = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .codes(TinyCodes.class)
                .build();

        final Language copy = original.toBuilder().build();

        assertAll(
                () -> assertThat(copy.codeSpace()).isSameAs(TinyCodes.SPACE),
                () -> assertThat(copy.codes().find("tiny:BAD_VALUE")).isSameAs(TinyCodes.BAD_VALUE),
                () -> assertThat(copy.codes().codes()).hasSize(frameworkCodeCount() + 1));
    }

    @Test
    @DisplayName("colliding language code is rejected when the language is built")
    void rejectsCollidingCodeAtBuild() {
        final Language.Builder builder = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .codes(CollidingCodes.class);

        assertThatIllegalArgumentException()
                .isThrownBy(builder::build)
                .withMessageContaining("duplicate diagnostic code id AN0100")
                .withMessageContaining(LexCodes.class.getName())
                .withMessageContaining(CollidingCodes.class.getName());
    }

    @Test
    @DisplayName("empty code enum adds nothing and does not establish a code space")
    void ignoresEmptyCodeEnum() {
        final Language language = Language.builder(
                        "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .codes(EmptyCodes.class)
                .build();

        assertAll(
                () -> assertThat(language.codeSpace()).isNull(),
                () -> assertThat(language.codes().codes()).hasSize(frameworkCodeCount()),
                () -> assertThat(language.codes().spaces()).containsExactly(CodeSpace.FRAMEWORK));
    }

    @Test
    @DisplayName("languages without own codes share the framework registry")
    void sharesFrameworkRegistry() {
        final Language first = LanguageTestSupport.valueLanguage();
        final Language second = LanguageTestSupport.valueLanguage();

        assertThat(first.codes()).isSameAs(second.codes());
    }

    @Test
    @DisplayName("code registration rejects a null enum class")
    void rejectsNullCodeEnum() {
        final Language.Builder builder = Language.builder(
                "tiny", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER);

        assertThatNullPointerException()
                .isThrownBy(() -> builder.codes(null))
                .withMessage("codes");
    }

    /**
     * Returns the number of codes a language registers when it declares none of its own.
     *
     * <p>The assertions below are about what a language adds to that baseline, not about how many codes the framework
     * happens to ship; the exact set is pinned by the code lock files.
     *
     * @return the framework code count
     */
    private static int frameworkCodeCount() {
        return Language.builder("baseline", LanguageTestSupport.KINDS, LanguageTestSupport.LEXER)
                .build()
                .codes()
                .codes()
                .size();
    }

    /**
     * Asserts that every supplied declaration is found by id and identity.
     *
     * @param language the language registry under test
     * @param codes declarations from one enum
     */
    private static void assertRegistered(@NotNull final Language language,
                                         @NotNull final DiagnosticCode[] codes) {
        for (final DiagnosticCode code : codes) {
            assertThat(language.codes().find(code.id())).isSameAs(code);
        }
    }

    /**
     * Declares one language-owned identifier code.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum TinyCodes implements DiagnosticCode {

        /**
         * Test language failure.
         */
        BAD_VALUE;

        /**
         * Identifier-form space used by the test language.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.identifier("tiny").build();

        /**
         * Returns the stable identifier code.
         *
         * @return the test id
         */
        @NotNull
        @Override
        public String id() {
            return "tiny:BAD_VALUE";
        }

        /**
         * Returns the test language's code space.
         *
         * @return the shared test space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns error severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the test summary.
         *
         * @return a stable lower-case summary
         */
        @NotNull
        @Override
        public String summary() {
            return "bad value";
        }

        /**
         * Returns the stable wire id.
         *
         * @return {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }

    /**
     * Declares one distinct constant that deliberately reuses a framework id.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum CollidingCodes implements DiagnosticCode {

        /**
         * Deliberate collision with {@link LexCodes#UNEXPECTED_CHARACTER}.
         */
        COLLISION;

        /**
         * Returns the colliding id.
         *
         * @return {@code AN0100}
         */
        @NotNull
        @Override
        public String id() {
            return "AN0100";
        }

        /**
         * Returns the framework space to reach id validation.
         *
         * @return {@link CodeSpace#FRAMEWORK}
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return CodeSpace.FRAMEWORK;
        }

        /**
         * Returns error severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the test summary.
         *
         * @return a stable lower-case summary
         */
        @NotNull
        @Override
        public String summary() {
            return "collision";
        }
    }

    /**
     * Exercises empty enum handling without declaring any code.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum EmptyCodes implements DiagnosticCode {
        ;

        /**
         * Cannot be called because the enum has no instances.
         *
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public String id() {
            throw new AssertionError("no constants");
        }

        /**
         * Cannot be called because the enum has no instances.
         *
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public CodeSpace space() {
            throw new AssertionError("no constants");
        }

        /**
         * Cannot be called because the enum has no instances.
         *
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            throw new AssertionError("no constants");
        }

        /**
         * Cannot be called because the enum has no instances.
         *
         * @return never returns
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public String summary() {
            throw new AssertionError("no constants");
        }
    }
}

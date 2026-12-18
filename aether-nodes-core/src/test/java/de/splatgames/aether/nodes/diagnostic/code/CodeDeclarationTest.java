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

import de.splatgames.aether.nodes.Language;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.kind.EnumKinds;
import de.splatgames.aether.nodes.kind.KindDeclaration;
import de.splatgames.aether.nodes.kind.KindSpec;
import de.splatgames.aether.nodes.lex.Lexer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies specification-backed diagnostic-code declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeDeclarationTest {

    /**
     * Complete kind mapping for the language registration test.
     */
    @NotNull
    private static final EnumKinds<FixtureKind> KINDS = EnumKinds.of(FixtureKind.class);

    /**
     * Minimal lexer needed to construct the language registration fixture.
     */
    @NotNull
    private static final Lexer LEXER = context -> {
        context.advanceCodePoint();
        return KINDS.kind(FixtureKind.ERROR_TOKEN);
    };

    @Test
    @DisplayName("metadata defaults delegate to the stored specification")
    void delegatesMetadata() {
        final CodeDeclaration declaration = DeclaredCodes.INVALID;

        assertAll(
                () -> assertThat(declaration.spec()).isSameAs(DeclaredCodes.INVALID.spec()),
                () -> assertThat(declaration.id()).isEqualTo("DC0002"),
                () -> assertThat(declaration.space()).isSameAs(DeclaredCodes.SPACE),
                () -> assertThat(declaration.defaultSeverity()).isEqualTo(Severity.WARNING),
                () -> assertThat(declaration.summary()).isEqualTo("invalid value"),
                () -> assertThat(declaration.template()).isSameAs(declaration.spec().template()),
                () -> assertThat(declaration.lint()).isNull(),
                () -> assertThat(declaration.retired()).isFalse(),
                () -> assertThat(declaration.toString()).isEqualTo("DC0002"));
    }

    @Test
    @DisplayName("message helper binds the declaration template")
    void bindsMessageTemplate() {
        assertThat(DeclaredCodes.INVALID.message(Arg.code("value", "?"))
                .toPlainString()).isEqualTo("value `?` is invalid");
    }

    @Test
    @DisplayName("message helper rejects declarations without a template")
    void rejectsMissingTemplate() {
        assertThatIllegalStateException()
                .isThrownBy(DeclaredCodes.MISSING::message)
                .withMessage("DC0001 declares no message template");
    }

    @Test
    @DisplayName("message helper rejects a null argument array by name")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsNullArguments() {
        assertThatNullPointerException()
                .isThrownBy(() -> DeclaredCodes.INVALID.message((Arg[]) null))
                .withMessage("args");
    }

    @Test
    @DisplayName("message helper propagates template binding failures")
    void propagatesBindingFailures() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(DeclaredCodes.INVALID::message)
                        .withMessageContaining("value"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> DeclaredCodes.INVALID.message((Arg) null))
                        .withMessage("args[0]"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> DeclaredCodes.INVALID.message(
                                Arg.code("value", "?"), Arg.code("other", "?")))
                        .withMessageContaining("other"));
    }

    @Test
    @DisplayName("code registry accepts a specification-backed enum")
    void registersInCodeRegistry() {
        final CodeRegistry registry = CodeRegistry.builder()
                .addEnum(DeclaredCodes.class)
                .build();

        assertThat(registry.codes()).containsExactly(DeclaredCodes.MISSING, DeclaredCodes.INVALID);
    }

    @Test
    @DisplayName("language builder accepts a specification-backed enum")
    void registersInLanguage() {
        final Language language = Language.builder("declared", KINDS, LEXER)
                .codes(DeclaredCodes.class)
                .build();

        assertAll(
                () -> assertThat(language.codeSpace()).isSameAs(DeclaredCodes.SPACE),
                () -> assertThat(language.codes().find("DC0001")).isSameAs(DeclaredCodes.MISSING),
                () -> assertThat(language.codes().find("DC0002")).isSameAs(DeclaredCodes.INVALID));
    }

    /**
     * Declares specification-backed fixture codes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum DeclaredCodes implements CodeDeclaration {

        /**
         * Code without a reusable headline template.
         */
        MISSING(CodeSpec.of("DC0001", Severity.ERROR, "missing value")),

        /**
         * Code with one named message argument.
         */
        INVALID(CodeSpec.of(
                "DC0002", Severity.WARNING, "invalid value", "value {value} is invalid"));

        /**
         * Shared numeric code space initialized after the constants.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("DC").build();

        /**
         * Immutable metadata stored without reading {@link #SPACE}.
         */
        @NotNull
        private final CodeSpec spec;

        /**
         * Stores immutable declaration metadata.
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
         * Returns the shared fixture code space.
         *
         * @return the fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the stable wire id rather than the enum constant name.
         *
         * @return the specification id
         */
        @NotNull
        @Override
        public String toString() {
            return this.spec.id();
        }
    }

    /**
     * Declares the required vocabulary roles for language construction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum FixtureKind implements KindDeclaration {

        /**
         * Error token returned by the minimal lexer.
         */
        ERROR_TOKEN(KindSpec.errorToken()),

        /**
         * End-of-input token appended by the lexer driver.
         */
        EOF(KindSpec.eof()),

        /**
         * Ordinary node available to language consumers.
         */
        FILE(KindSpec.node()),

        /**
         * Error node required by the vocabulary contract.
         */
        ERROR_NODE(KindSpec.errorNode());

        /**
         * Immutable declaration properties.
         */
        @NotNull
        private final KindSpec spec;

        /**
         * Stores immutable kind properties.
         *
         * @param spec the kind specification
         */
        FixtureKind(@NotNull final KindSpec spec) {
            this.spec = spec;
        }

        /**
         * Returns immutable kind properties.
         *
         * @return the kind specification
         */
        @NotNull
        @Override
        public KindSpec spec() {
            return this.spec;
        }
    }
}

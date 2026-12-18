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
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable registry lookup, ordering, builder reuse and every structural conflict.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CodeRegistryTest {

    @Test
    @DisplayName("empty is shared while an empty build is distinct and behaves identically")
    void suppliesEmptyRegistry() {
        final CodeRegistry shared = CodeRegistry.empty();
        final CodeRegistry built = CodeRegistry.builder().build();

        assertAll(
                () -> assertThat(shared).isSameAs(CodeRegistry.empty()),
                () -> assertThat(shared).isNotSameAs(built),
                () -> assertThat(shared.find("ZZ0001")).isNull(),
                () -> assertThat(shared.findLint("unused-key")).isNull(),
                () -> assertThat(shared.lints("cleanup")).isEmpty(),
                () -> assertThat(shared.codes()).isEmpty(),
                () -> assertThat(shared.spaces()).isEmpty(),
                () -> assertThat(shared.toString()).isEqualTo("CodeRegistry[spaces=0, codes=0]"));
    }

    @Test
    @DisplayName("find resolves exact and case-folded numeric ids only")
    void findsCodesById() {
        final CodeRegistry registry = registry();

        assertAll(
                () -> assertThat(registry.find("ZZ0001")).isSameAs(ZzCodes.PLAIN),
                () -> assertThat(registry.find("zz0001")).isSameAs(ZzCodes.PLAIN),
                () -> assertThat(registry.find("Zz0001")).isSameAs(ZzCodes.PLAIN),
                () -> assertThat(registry.find("ZZ00010")).isNull(),
                () -> assertThat(registry.find("z0001")).isNull(),
                () -> assertThat(registry.find("ZZ0099")).isNull(),
                () -> assertThat(registry.find("")).isNull(),
                () -> assertThat(registry.find("nonsense")).isNull());
    }

    @Test
    @DisplayName("identifier ids remain case-sensitive")
    void findsIdentifierCodesExactly() {
        final CodeRegistry registry = registry();

        assertAll(
                () -> assertThat(registry.find("zz-kit:BAD_PORT")).isSameAs(IdentifierCodes.BAD_PORT),
                () -> assertThat(registry.find("zz-kit:bad_port")).isNull(),
                () -> assertThat(registry.find("ZZ-KIT:BAD_PORT")).isNull());
    }

    @Test
    @DisplayName("numeric folding is independent of the default locale")
    void foldsNumericIdsWithoutLocale() {
        final CodeRegistry registry = registry();
        final Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr"));
            assertAll(
                    () -> assertThat(registry.find("zz0001")).isSameAs(ZzCodes.PLAIN),
                    () -> assertThat(registry.find("ı0001")).isNull());
        } finally {
            Locale.setDefault(previous);
        }
    }

    @Test
    @DisplayName("lint lookup distinguishes exact names from groups")
    void findsLintsAndGroups() {
        final CodeRegistry registry = registry();

        assertAll(
                () -> assertThat(registry.findLint("unused-key")).isSameAs(ZzCodes.LINT_A),
                () -> assertThat(registry.findLint("cleanup")).isNull(),
                () -> assertThat(registry.findLint("nothing")).isNull(),
                () -> assertThat(registry.lints("cleanup"))
                        .containsExactly(ZzCodes.LINT_A, ZzCodes.LINT_B),
                () -> assertThat(registry.lints("unused-key")).containsExactly(ZzCodes.LINT_A),
                () -> assertThat(registry.lints("nothing")).isEmpty());
    }

    @Test
    @DisplayName("codes and spaces have deterministic total order and include retired codes")
    void ordersRegistryContents() {
        final CodeRegistry registry = registry();

        assertAll(
                () -> assertThat(registry.codes()).extracting(DiagnosticCode::id)
                        .containsExactly("ZZ0001", "ZZ0002", "ZZ0003", "ZZ0004", "ZZ0005", "zz-kit:BAD_PORT"),
                () -> assertThat(registry.spaces()).extracting(CodeSpace::key)
                        .containsExactly("ZZ", "zz-kit"),
                () -> assertThat(registry.find("ZZ0005")).isSameAs(ZzCodes.RETIRED),
                () -> assertThat(registry.toString()).isEqualTo("CodeRegistry[spaces=2, codes=6]"));
    }

    @Test
    @DisplayName("every returned list is unmodifiable")
    void returnsUnmodifiableLists() {
        final CodeRegistry registry = registry();

        assertAll(
                () -> assertThatThrownBy(() -> registry.codes().add(ZzCodes.PLAIN))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> registry.spaces().add(ZzCodes.SPACE))
                        .isInstanceOf(UnsupportedOperationException.class),
                () -> assertThatThrownBy(() -> registry.lints("cleanup").add(ZzCodes.PLAIN))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("addEnum registers constants and accepts an empty diagnostic enum")
    void addsEnumConstants() {
        final CodeRegistry registry = CodeRegistry.builder()
                .addEnum(ZzCodes.class)
                .addEnum(EmptyCodes.class)
                .build();

        assertThat(registry.codes()).containsExactly(
                ZzCodes.PLAIN, ZzCodes.BODY, ZzCodes.LINT_A, ZzCodes.LINT_B, ZzCodes.RETIRED);
    }

    @Test
    @DisplayName("a raw addEnum call rejects a class that is not an enum")
    @SuppressWarnings({"rawtypes", "unchecked"})
    void rejectsNonEnumClass() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeRegistry.builder().addEnum((Class) String.class))
                .withMessage("not an enum class: java.lang.String");
    }

    @Test
    @DisplayName("distinct code spaces cannot share a registry key")
    void rejectsDistinctSpacesWithSameKey() {
        final CodeSpace first = CodeSpace.numeric("MC").build();
        final CodeSpace second = CodeSpace.numeric("MC").build();
        final DiagnosticCode firstCode = first.declare("MC2004", Severity.ERROR, "first");
        final DiagnosticCode secondCode = second.declare("MC2004", Severity.ERROR, "second");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeRegistry.builder().add(firstCode).add(secondCode).build())
                .withMessage("two distinct code spaces share the key MC");
    }

    @Test
    @DisplayName("different enums may use the same code-space object")
    void acceptsSharedSpaceAcrossEnums() {
        final CodeRegistry registry = CodeRegistry.builder()
                .add(ZzCodes.PLAIN)
                .add(OtherZzCodes.OTHER)
                .build();

        assertAll(
                () -> assertThat(registry.spaces()).containsExactly(ZzCodes.SPACE),
                () -> assertThat(registry.codes()).containsExactly(ZzCodes.PLAIN, OtherZzCodes.OTHER));
    }

    @Test
    @DisplayName("unequal codes cannot share an id in one space")
    void rejectsDuplicateIds() {
        final DiagnosticCode declared = ZzCodes.SPACE.declare("ZZ0001", Severity.ERROR, "declared");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeRegistry.builder().add(ZzCodes.PLAIN).add(declared).build())
                .withMessageContaining("duplicate diagnostic code id ZZ0001")
                .withMessageContaining(ZzCodes.class.getName())
                .withMessageContaining(declared.getClass().getName());
    }

    @Test
    @DisplayName("duplicate lint names identify both claiming codes")
    void rejectsDuplicateLintNames() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CodeRegistry.builder()
                        .add(ConflictCodes.DUPLICATE_A)
                        .add(ConflictCodes.DUPLICATE_B)
                        .build())
                .withMessage("duplicate lint name duplicate-key: ZX0001 and ZX0002");
    }

    @Test
    @DisplayName("lint groups cannot equal lint names regardless of addition order")
    void rejectsGroupsThatAreLintNames() {
        assertAll(
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeRegistry.builder()
                                .add(ConflictCodes.GROUP_NAME)
                                .add(ConflictCodes.GROUP_MEMBER)
                                .build())
                        .withMessage("lint group owner is also the lint name of ZX0003"),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeRegistry.builder()
                                .add(ConflictCodes.GROUP_MEMBER)
                                .add(ConflictCodes.GROUP_NAME)
                                .build())
                        .withMessage("lint group owner is also the lint name of ZX0003"));
    }

    @Test
    @DisplayName("re-adding one reference is idempotent but distinct declarations conflict")
    void deduplicatesSameReferenceAndRejectsDistinctDeclarations() {
        final CodeSpace space = CodeSpace.numeric("MC").build();
        final DiagnosticCode first = space.declare("MC2004", Severity.ERROR, "first");
        final DiagnosticCode distinct = space.declare("MC2004", Severity.WARNING, "second");

        assertAll(
                () -> assertThat(CodeRegistry.builder()
                        .add(ZzCodes.PLAIN)
                        .add(ZzCodes.PLAIN)
                        .build().codes()).containsExactly(ZzCodes.PLAIN),
                () -> assertThat(CodeRegistry.builder().add(first).add(first).build().codes())
                        .containsExactly(first),
                () -> assertThatIllegalArgumentException()
                        .isThrownBy(() -> CodeRegistry.builder().add(first).add(distinct).build())
                        .withMessageContaining("duplicate diagnostic code id MC2004")
                        .withMessageContaining("severity=ERROR, summary=first")
                        .withMessageContaining("severity=WARNING, summary=second"));
    }

    @Test
    @DisplayName("public parameters reject null with their parameter names")
    void rejectsNullArguments() {
        final CodeRegistry.Builder builder = CodeRegistry.builder();
        final CodeRegistry registry = CodeRegistry.empty();

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> builder.add(null))
                        .withMessage("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.addAll(null))
                        .withMessage("codes"),
                () -> assertThatNullPointerException().isThrownBy(() ->
                                builder.addAll(Collections.singletonList(null)))
                        .withMessage("code"),
                () -> assertThatNullPointerException().isThrownBy(() -> builder.addEnum(null))
                        .withMessage("codeEnum"),
                () -> assertThatNullPointerException().isThrownBy(() -> registry.find(null))
                        .withMessage("id"),
                () -> assertThatNullPointerException().isThrownBy(() -> registry.findLint(null))
                        .withMessage("lintName"),
                () -> assertThatNullPointerException().isThrownBy(() -> registry.lints(null))
                        .withMessage("nameOrGroup"));
    }

    @Test
    @DisplayName("builder reuse leaves earlier registries unchanged")
    void reusesBuilderWithoutMutatingRegistries() {
        final CodeRegistry.Builder builder = CodeRegistry.builder().add(ZzCodes.PLAIN);
        final CodeRegistry first = builder.build();
        final CodeRegistry second = builder.add(ZzCodes.BODY).build();

        assertAll(
                () -> assertThat(first).isNotSameAs(second),
                () -> assertThat(first.codes()).containsExactly(ZzCodes.PLAIN),
                () -> assertThat(second.codes()).containsExactly(ZzCodes.PLAIN, ZzCodes.BODY));
    }

    @Test
    @DisplayName("registry views are independent of collection iteration order")
    void buildsDeterministicallyAcrossInputOrders() {
        final List<DiagnosticCode> forward = List.of(
                ZzCodes.PLAIN, ZzCodes.BODY, ZzCodes.LINT_A, ZzCodes.LINT_B, ZzCodes.RETIRED,
                IdentifierCodes.BAD_PORT);
        final LinkedHashSet<DiagnosticCode> reverse = new LinkedHashSet<>(List.of(
                IdentifierCodes.BAD_PORT, ZzCodes.RETIRED, ZzCodes.LINT_B, ZzCodes.LINT_A,
                ZzCodes.BODY, ZzCodes.PLAIN));
        final CodeRegistry first = CodeRegistry.builder().addAll(forward).build();
        final CodeRegistry second = CodeRegistry.builder().addAll(reverse).build();

        assertAll(
                () -> assertThat(first.codes()).containsExactlyElementsOf(second.codes()),
                () -> assertThat(first.spaces()).containsExactlyElementsOf(second.spaces()),
                () -> assertThat(first.lints("cleanup"))
                        .containsExactlyElementsOf(second.lints("cleanup")));
    }

    /**
     * Builds the complete successful fixture registry.
     *
     * @return a registry containing both fixture spaces
     */
    @NotNull
    private static CodeRegistry registry() {
        return CodeRegistry.builder()
                .addEnum(ZzCodes.class)
                .addEnum(IdentifierCodes.class)
                .build();
    }

    /**
     * Supplies numeric registry fixtures including lints and a retired code.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ZzCodes implements DiagnosticCode {

        /**
         * Ordinary numeric code.
         */
        PLAIN("ZZ0001", Severity.ERROR, null),

        /**
         * Numeric code with a constant-specific class body.
         */
        BODY("ZZ0002", Severity.ERROR, null) {
            /**
             * Keeps the anonymous subclass observable without changing retirement policy.
             *
             * @return {@code false}
             */
            @Override
            public boolean retired() {
                return false;
            }
        },

        /**
         * First lint in the cleanup group.
         */
        LINT_A("ZZ0003", Severity.WARNING, new LintInfo("unused-key", LintLevel.WARN, "cleanup")),

        /**
         * Second lint in the cleanup group.
         */
        LINT_B("ZZ0004", Severity.WARNING, new LintInfo("shadowed-key", LintLevel.WARN, "cleanup")),

        /**
         * Retired id that remains discoverable.
         */
        RETIRED("ZZ0005", Severity.ERROR, null) {
            /**
             * Marks the id as retained only for historical lookup.
             *
             * @return {@code true}
             */
            @Override
            public boolean retired() {
                return true;
            }
        };

        /**
         * Shared space initialized after every constant.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("ZZ").build();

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
         * Optional lint metadata.
         */
        @Nullable
        private final LintInfo lint;

        /**
         * Stores fixture metadata without dereferencing {@link #SPACE}.
         *
         * @param id the stable id
         * @param severity the default severity
         * @param lint the optional lint metadata
         */
        ZzCodes(@NotNull final String id, @NotNull final Severity severity, @Nullable final LintInfo lint) {
            this.id = id;
            this.severity = severity;
            this.lint = lint;
        }

        /**
         * Returns the fixture id.
         *
         * @return the stable id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the shared numeric fixture space.
         *
         * @return the fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the configured fixture severity.
         *
         * @return the default severity
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return this.severity;
        }

        /**
         * Returns a stable fixture summary.
         *
         * @return {@code registry fixture}
         */
        @NotNull
        @Override
        public String summary() {
            return "registry fixture";
        }

        /**
         * Returns optional fixture lint metadata.
         *
         * @return lint metadata, or {@code null}
         */
        @Nullable
        @Override
        public LintInfo lint() {
            return this.lint;
        }

        /**
         * Returns the wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }

    /**
     * Supplies one identifier-form registry fixture.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum IdentifierCodes implements DiagnosticCode {

        /**
         * Identifier code used for case-sensitive lookup.
         */
        BAD_PORT;

        /**
         * Shared space initialized after the constant.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.identifier("zz-kit").build();

        /**
         * Returns the identifier id.
         *
         * @return {@code zz-kit:BAD_PORT}
         */
        @NotNull
        @Override
        public String id() {
            return "zz-kit:BAD_PORT";
        }

        /**
         * Returns the identifier fixture space.
         *
         * @return the fixture space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the fixture severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the fixture summary.
         *
         * @return {@code bad port}
         */
        @NotNull
        @Override
        public String summary() {
            return "bad port";
        }

        /**
         * Returns the wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }

    /**
     * Supplies a second enum that deliberately shares the first enum's space object.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum OtherZzCodes implements DiagnosticCode {

        /**
         * Code owned by the exact same space object as {@link ZzCodes}.
         */
        OTHER;

        /**
         * Returns the second enum's id.
         *
         * @return {@code ZZ0006}
         */
        @NotNull
        @Override
        public String id() {
            return "ZZ0006";
        }

        /**
         * Returns the first enum's exact space object.
         *
         * @return the shared numeric space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return ZzCodes.SPACE;
        }

        /**
         * Returns the fixture severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the fixture summary.
         *
         * @return {@code other fixture}
         */
        @NotNull
        @Override
        public String summary() {
            return "other fixture";
        }

        /**
         * Returns the wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id();
        }
    }

    /**
     * Proves that registering an enum with no constants is a no-op.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum EmptyCodes implements DiagnosticCode {

        ;

        /**
         * Shared unreachable space required by the SPI implementation.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("ZE").build();

        /**
         * Returns an unreachable valid id.
         *
         * @return {@code ZE0001}
         */
        @NotNull
        @Override
        public String id() {
            return "ZE0001";
        }

        /**
         * Returns the unreachable fixture space.
         *
         * @return the empty enum's space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the unreachable severity.
         *
         * @return {@link Severity#ERROR}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.ERROR;
        }

        /**
         * Returns the unreachable summary.
         *
         * @return {@code empty}
         */
        @NotNull
        @Override
        public String summary() {
            return "empty";
        }
    }

    /**
     * Supplies lint-name and group conflicts over one shared code space.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("ImmutableEnumChecker")
    private enum ConflictCodes implements DiagnosticCode {

        /**
         * First claimant of a duplicated lint name.
         */
        DUPLICATE_A("ZX0001", new LintInfo("duplicate-key", LintLevel.WARN, null)),

        /**
         * Second claimant of a duplicated lint name.
         */
        DUPLICATE_B("ZX0002", new LintInfo("duplicate-key", LintLevel.WARN, null)),

        /**
         * Owner of the lint name used as a conflicting group.
         */
        GROUP_NAME("ZX0003", new LintInfo("owner", LintLevel.WARN, null)),

        /**
         * Lint whose group conflicts with another lint's name.
         */
        GROUP_MEMBER("ZX0004", new LintInfo("member", LintLevel.WARN, "owner"));

        /**
         * Shared conflict-fixture space initialized after every constant.
         */
        @NotNull
        private static final CodeSpace SPACE = CodeSpace.numeric("ZX").build();

        /**
         * Stable wire id.
         */
        @NotNull
        private final String id;

        /**
         * Conflicting lint metadata.
         */
        @NotNull
        private final LintInfo lint;

        /**
         * Stores fixture metadata without dereferencing {@link #SPACE}.
         *
         * @param id the stable id
         * @param lint the lint metadata
         */
        ConflictCodes(@NotNull final String id, @NotNull final LintInfo lint) {
            this.id = id;
            this.lint = lint;
        }

        /**
         * Returns the fixture id.
         *
         * @return the stable id
         */
        @NotNull
        @Override
        public String id() {
            return this.id;
        }

        /**
         * Returns the shared conflict space.
         *
         * @return the conflict space
         */
        @NotNull
        @Override
        public CodeSpace space() {
            return SPACE;
        }

        /**
         * Returns the warning severity required by lint fixtures.
         *
         * @return {@link Severity#WARNING}
         */
        @NotNull
        @Override
        public Severity defaultSeverity() {
            return Severity.WARNING;
        }

        /**
         * Returns a stable fixture summary.
         *
         * @return {@code lint fixture}
         */
        @NotNull
        @Override
        public String summary() {
            return "lint fixture";
        }

        /**
         * Returns the deliberately conflicting lint metadata.
         *
         * @return the fixture lint metadata
         */
        @NotNull
        @Override
        public LintInfo lint() {
            return this.lint;
        }

        /**
         * Returns the wire id.
         *
         * @return the same value as {@link #id()}
         */
        @NotNull
        @Override
        public String toString() {
            return this.id;
        }
    }
}

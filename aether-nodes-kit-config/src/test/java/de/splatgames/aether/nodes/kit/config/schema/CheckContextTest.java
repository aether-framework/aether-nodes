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

package de.splatgames.aether.nodes.kit.config.schema;

import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.diagnostic.report.ErrorReported;
import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedEntry;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import de.splatgames.aether.nodes.kit.config.value.TableValue;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies callback context lifetime, generic mismatch fallback, nested checking, and framework ownership.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckContextTest {

    /**
     * User layer for resolved callback values.
     */
    @NotNull
    private static final Layer USER = Layer.of("user", 10);

    @Test
    @DisplayName("callback context exposes the current entry only during the callback")
    void exposesAndClosesContext() {
        final AtomicReference<CheckContext> captured = new AtomicReference<>();
        final ValueType type = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "capturing value";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
                captured.set(context);
                assertAll(
                        () -> assertThat(context.path()).isEqualTo(ConfigPath.of("x")),
                        () -> assertThat(context.pathText()).isEqualTo("x"),
                        () -> assertThat(context.entry().value()).isSameAs(value),
                        () -> assertThat(context.diagnostics()).isNotNull(),
                        () -> assertThat(context.valueSpan()).isNull());
                return true;
            }
        };
        final ValidationResult result = schema(type).validate(config(StringValue.of("value")));

        assertAll(
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThatIllegalStateException().isThrownBy(() -> captured.get().path())
                        .withMessage("CheckContext is no longer active"),
                () -> assertThatIllegalStateException().isThrownBy(() -> captured.get().diagnostics())
                        .withMessage("CheckContext is no longer active"));
    }

    @Test
    @DisplayName("false without an error receives a generic type mismatch")
    void suppliesGenericMismatchForSilentFalse() {
        final ValueType type = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "special integer";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
                return false;
            }
        };
        final ValidationResult result = schema(type).validate(config(IntegerValue.of(1)));

        assertAll(
                () -> assertThat(result.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(result.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x` expects special integer, found integer"));
    }

    @Test
    @DisplayName("true retains callback errors and nested checks use their supplied path text")
    void retainsErrorsAndRunsNestedChecks() {
        final ValueType reports = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "reporting value";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
                final ErrorReported ignored = context.diagnostics().error("callback error");
                return ignored != null;
            }
        };
        final ValueType nested = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "nested value";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
                return context.checkNested(ValueTypes.integer(), StringValue.of("wrong"), "x.inner", null);
            }
        };
        final ValidationResult reported = schema(reports).validate(config(IntegerValue.of(1)));
        final ValidationResult nestedResult = schema(nested).validate(config(IntegerValue.of(1)));

        assertAll(
                () -> assertThat(reported.diagnostics()).hasSize(1),
                () -> assertThat(reported.hasErrors()).isTrue(),
                () -> assertThat(nestedResult.diagnostics().codeIds()).containsExactly("AN1042"),
                () -> assertThat(nestedResult.diagnostics().get(0).message().toPlainString())
                        .isEqualTo("`x.inner` expects integer, found string"));
    }

    @Test
    @DisplayName("callback exceptions propagate after discarding speculation and joining the fork")
    void propagatesCallbackExceptionsAfterJoin() {
        final IllegalStateException failure = new IllegalStateException("user failure");
        final ValueType type = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "throwing value";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value, @NotNull final CheckContext context) {
                final ErrorReported ignored = context.diagnostics().error("discarded error");
                throw failure;
            }
        };
        final Diagnostics diagnostics = Diagnostics.create();

        assertThatThrownBy(() -> schema(type).validate(
                config(IntegerValue.of(1)), ValidationOptions.exhaustive(), diagnostics))
                .isSameAs(failure);
        final DiagnosticList finished = diagnostics.finish();
        assertThat(finished).isEmpty();
    }

    @Test
    @DisplayName("table built-ins reject contexts not created by a schema")
    void rejectsForeignContexts() {
        final ValueType type = ValueTypes.table(TableSchema.builder().build());
        final CheckContext foreign = new ForeignContext();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> type.check(TableValue.builder().build(), foreign))
                .withMessage("CheckContext was not created by ConfigSchema");
    }

    /**
     * Builds a one-key schema.
     *
     * @param type callback type
     * @return schema
     */
    @NotNull
    private static ConfigSchema schema(@NotNull final ValueType type) {
        return ConfigSchema.builder().key("x", type).build();
    }

    /**
     * Resolves one callback value at {@code x}.
     *
     * @param value value
     * @return resolved configuration
     */
    @NotNull
    private static ResolvedConfig config(@NotNull final ConfigValue value) {
        return LayeredConfig.builder()
                .set(USER, ConfigPath.of("x"), value, null)
                .build()
                .resolve()
                .configOrThrow();
    }

    /**
     * Minimal foreign implementation used to verify the non-extendable runtime guard.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @SuppressWarnings("RequireJavadocComplete")
    private static final class ForeignContext implements CheckContext {

        /**
         * Creates a foreign context.
         */
        private ForeignContext() {
        }

        /**
         * {@inheritDoc}
         */
        @Override
        @NotNull
        public ConfigPath path() {
            return ConfigPath.of("x");
        }

        /**
         * {@inheritDoc}
         */
        @Override
        @NotNull
        public String pathText() {
            return "x";
        }

        /**
         * {@inheritDoc}
         */
        @Override
        @NotNull
        public ResolvedEntry entry() {
            return config(IntegerValue.of(1)).entries().getFirst();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        @NotNull
        public Diagnostics diagnostics() {
            return Diagnostics.create();
        }

        /**
         * {@inheritDoc}
         */
        @Override
        @Nullable
        public Span valueSpan() {
            return null;
        }

        /**
         * {@inheritDoc}
         */
        @Override
        @NotNull
        public ErrorReported typeMismatch(@NotNull final String expected,
                @NotNull final ConfigValue found
        ) {
            return Diagnostics.create().error(expected + found.typeName());
        }

        /**
         * {@inheritDoc}
         */
        @Override
        public boolean checkNested(@NotNull final ValueType type,
                @NotNull final ConfigValue value,
                @NotNull final String pathText,
                @Nullable final Span valueSpan
        ) {
            return type.check(value, this);
        }
    }
}

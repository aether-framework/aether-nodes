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

package de.splatgames.aether.nodes.examples.snippets.kit.config;

import de.splatgames.aether.nodes.kit.config.ConfigPath;
import de.splatgames.aether.nodes.kit.config.Layer;
import de.splatgames.aether.nodes.kit.config.LayeredConfig;
import de.splatgames.aether.nodes.kit.config.ResolvedConfig;
import de.splatgames.aether.nodes.kit.config.schema.CheckContext;
import de.splatgames.aether.nodes.kit.config.schema.ConfigSchema;
import de.splatgames.aether.nodes.kit.config.schema.KeyOption;
import de.splatgames.aether.nodes.kit.config.schema.TableSchema;
import de.splatgames.aether.nodes.kit.config.schema.ValidationOptions;
import de.splatgames.aether.nodes.kit.config.schema.ValidationResult;
import de.splatgames.aether.nodes.kit.config.schema.ValueType;
import de.splatgames.aether.nodes.kit.config.schema.ValueTypes;
import de.splatgames.aether.nodes.kit.config.value.ConfigValue;
import de.splatgames.aether.nodes.kit.config.value.IntegerValue;
import de.splatgames.aether.nodes.kit.config.value.ListValue;
import de.splatgames.aether.nodes.kit.config.value.StringValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Provides compiled examples for schema construction, partial handoff, and custom value types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConfigSchemaSnippets {

    /**
     * Prevents instantiation of the snippet container.
     */
    private ConfigSchemaSnippets() {
    }

    /**
     * Applies schema defaults before resolution and validates the result.
     *
     * @return the resolved configuration and validation result shown in the comments
     */
    @NotNull
    public static SchemaExample configSchema() {
        // @formatter:off
        // @start region="configSchema"
        final ConfigSchema schema = ConfigSchema.builder()
                .table("server", table -> table
                        .key("host", ValueTypes.string(), KeyOption.required())
                        .key("port", ValueTypes.integer(1, 65_535), KeyOption.defaultValue(IntegerValue.of(8080))))
                .build();
        final ResolvedConfig config = LayeredConfig.builder()
                .defineAll(schema.defaults())
                .set(Layer.DEFAULT, ConfigPath.of("server", "host"), StringValue.of("localhost"), null)
                .build()
                .resolve()
                .configOrThrow();
        final ValidationResult result = schema.validate(config);
        // result.hasErrors()                 -> false
        // config.integer("server", "port")   -> 8080
        // @end
        // @formatter:on
        return new SchemaExample(config, result);
    }

    /**
     * Hands paths not described by a plugin schema to a core schema.
     *
     * @return plugin and core results in that order
     */
    @NotNull
    public static @Unmodifiable List<ValidationResult> configSchemaPartial() {
        final ResolvedConfig config = LayeredConfig.builder()
                .set(Layer.DEFAULT, ConfigPath.of("plugin", "enabled"), StringValue.of("yes"), null)
                .set(Layer.DEFAULT, ConfigPath.of("server", "port"), IntegerValue.of(8080), null)
                .build()
                .resolve()
                .configOrThrow();
        final ConfigSchema coreSchema = ConfigSchema.builder()
                .table("server", table -> table.key("port", ValueTypes.integer()))
                .build();
        // @formatter:off
        // @start region="configSchemaPartial"
        final ConfigSchema pluginSchema = ConfigSchema.builder()
                .key("plugin", ValueTypes.table(TableSchema.builder()
                        .additionalKeys(ValueTypes.any())
                        .build()))
                .build();
        final ValidationResult pluginResult = pluginSchema.validate(config, ValidationOptions.partial());
        final ValidationResult coreResult = coreSchema.validate(pluginResult.remainder());
        // pluginResult.remainder().find(ConfigPath.of("server", "port")) -> present
        // coreResult.hasErrors()                                         -> false
        // @end
        // @formatter:on
        return List.of(pluginResult, coreResult);
    }

    /**
     * Implements a custom pair type by delegating element checks through the callback context.
     *
     * @return the immutable custom value type
     */
    @NotNull
    public static ValueType configValueType() {
        // @formatter:off
        // @start region="configValueType"
        final ValueType pairOfStrings = new ValueType() {
            @Override
            @NotNull
            public String describe() {
                return "pair of strings";
            }

            @Override
            public boolean check(@NotNull final ConfigValue value,
                    @NotNull final CheckContext context
            ) {
                if (!(value instanceof final ListValue list) || list.elements().size() != 2) {
                    context.typeMismatch(describe(), value);
                    return false;
                }
                boolean valid = true;
                for (int index = 0; index < list.elements().size(); index++) {
                    final ListValue.Element element = list.elements().get(index);
                    valid &= context.checkNested(
                            ValueTypes.string(), element.value(),
                            context.pathText() + "[" + index + "]", element.site());
                }
                return valid;
            }
        };
        // @end
        // @formatter:on
        return pairOfStrings;
    }

    /**
     * Carries both values produced by the complete schema example.
     *
     * @param config resolved configuration with defaults
     * @param result validation result
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record SchemaExample(@NotNull ResolvedConfig config,
            @NotNull ValidationResult result
    ) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public SchemaExample {
            Objects.requireNonNull(config, "config");
            Objects.requireNonNull(result, "result");
        }
    }
}

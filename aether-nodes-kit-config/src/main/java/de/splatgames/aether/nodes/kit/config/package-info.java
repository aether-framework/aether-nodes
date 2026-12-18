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

/**
 * Defines immutable paths, definitions, layered resolution, provenance, and resource limits for configuration.
 *
 * <p>A {@link de.splatgames.aether.nodes.kit.config.Definition} retains its spelled path, value, ordering attributes,
 * and optional source sites. A {@link de.splatgames.aether.nodes.kit.config.LayeredConfig} assigns its insertion
 * sequence and normalized path, then resolves ordered layers into immutable leaves with diagnostics and provenance.
 * Deferred leaf values are forced on demand with per-definition memoization, cycle detection, and a configurable depth
 * limit.
 *
 * <p>The following compiled example builds a prioritized user-layer definition.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=configDefinition :
 * final Layer user = Layer.of("user", 10);
 * final Definition definition = Definition.builder(ConfigPath.of("server", "port"), IntegerValue.of(8080))
 *         .layer(user)
 *         .priority(Priority.of(5))
 *         .description("command line flag --port")
 *         .build();
 * // definition.operation() -> SET
 * // definition.sequence()  -> -1
 * }
 * <!-- @formatter:on -->
 *
 * <p>Paths, definitions, layered configurations, resolution results, and provenance are immutable and thread-safe.
 * Builders and individual merge contexts are confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.kit.config.Definition
 * @see de.splatgames.aether.nodes.kit.config.value.ConfigValue
 */
package de.splatgames.aether.nodes.kit.config;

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
 * Declares immutable configuration schemas, built-in value types, and deterministic validation results.
 *
 * <p>{@link de.splatgames.aether.nodes.kit.config.schema.ConfigSchema} is the primary entry point. Schemas validate
 * resolved configuration without coercion. Exhaustive validation diagnoses unknown paths, while partial validation
 * preserves them as a lossless resolved remainder for another schema. User value types receive a callback-scoped
 * context for nested checks and diagnostics.
 *
 * <p>Built schemas, value options, and results are immutable and thread-safe. Builders and check contexts are confined
 * to their synchronous construction or callback operation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.kit.config.schema;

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
 * Resolves, loads and lists source resources through deny-by-default sandbox policies.
 *
 * <p>{@link de.splatgames.aether.nodes.source.resource.ResourceResolver} is the host boundary for external source
 * content and environment values. {@link de.splatgames.aether.nodes.source.resource.ResourcePolicy} constrains the
 * built-in file-system resolver, while {@link de.splatgames.aether.nodes.source.resource.ResourceSnapshot} preserves
 * one answer per operation for the lifetime of a compilation snapshot.
 *
 * <p>{@link de.splatgames.aether.nodes.source.resource.SourceCodes} declares the source area's stable diagnostic code
 * space, and {@link de.splatgames.aether.nodes.source.resource.SourceReports} converts source-layer outcomes one way
 * into a caller-owned diagnostic collector.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.source.resource.ResourceResolver
 * @see de.splatgames.aether.nodes.source.resource.ResourcePolicy
 * @see de.splatgames.aether.nodes.source.resource.ResourceResolvers
 * @see de.splatgames.aether.nodes.source.resource.ResourceSnapshot
 * @see de.splatgames.aether.nodes.source.resource.SourceCodes
 * @see de.splatgames.aether.nodes.source.resource.SourceReports
 */
package de.splatgames.aether.nodes.source.resource;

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
 * Formats concrete syntax trees through a post-order callback and calculates line-aligned source edits.
 *
 * <p>{@link de.splatgames.aether.nodes.format.cst.Formatter} drives one
 * {@link de.splatgames.aether.nodes.format.cst.NodeFormatter} call per selected node, preserves configured syntax-error
 * regions, places comments and optionally verifies token stability and idempotence. The per-call
 * {@link de.splatgames.aether.nodes.format.cst.FormatContext} exposes already formatted child documents.
 * {@link de.splatgames.aether.nodes.format.cst.TextDiff} converts complete output into edits over the attached source
 * unit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.format.cst;

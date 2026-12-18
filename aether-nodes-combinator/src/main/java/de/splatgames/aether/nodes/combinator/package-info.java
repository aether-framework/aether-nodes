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
 * Provides typed parser combinators that execute through the core parser's cursor, event and diagnostic operations.
 *
 * <p>A grammar is assembled from immutable {@link de.splatgames.aether.nodes.combinator.Syntax} and
 * {@link de.splatgames.aether.nodes.combinator.OptionalSyntax} values, validated once by
 * {@link de.splatgames.aether.nodes.combinator.Grammar#of}, and may then be reused safely across parse threads.
 * Recursive rules use {@link de.splatgames.aether.nodes.combinator.SyntaxRef}; Pratt expressions, delimited groups and
 * FOLLOW-aware list recovery remain ordinary Java graph construction. No grammar files, reflection, generated code or
 * recording pass is involved.
 */
@ApiStatus.Experimental
package de.splatgames.aether.nodes.combinator;

import org.jetbrains.annotations.ApiStatus;

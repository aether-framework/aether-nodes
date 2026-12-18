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
 * Provides token-level macro definitions, preprocessing configuration, and expanded token inputs.
 *
 * <p>A language lexes source with its own vocabulary, passes the resulting request to {@code TokenPreprocessor}, and
 * consumes {@code ExpandedTokens} directly from a parser or materializes them as a token buffer. A configured {@link
 * de.splatgames.aether.nodes.preprocess.token.TokenDirectiveSyntax} adds logical-line directives, conditionals, textual
 * or structural includes, and line remapping without reinterpreting macro-produced tokens. {@link
 * de.splatgames.aether.nodes.preprocess.token.TokenDirectives} supplies a common handler kit, while {@link
 * de.splatgames.aether.nodes.preprocess.token.IntegerConditionEvaluator} supplies bounded C-style integer conditions.
 * {@link de.splatgames.aether.nodes.preprocess.token.TokenSlice} remains the immutable bridge between handlers and
 * isolated token expansion.
 */
package de.splatgames.aether.nodes.preprocess.token;

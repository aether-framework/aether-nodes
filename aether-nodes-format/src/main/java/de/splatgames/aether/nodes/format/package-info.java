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
 * Defines an immutable document layout language and a width-aware pretty printer.
 *
 * <p>{@link de.splatgames.aether.nodes.format.Docs} builds documents, and
 * {@link de.splatgames.aether.nodes.format.DocPrinter#defaults()} prints them with standard layout options.
 * {@link de.splatgames.aether.nodes.format.comment.CommentMap} places syntax comments and verifies their emission;
 * {@link de.splatgames.aether.nodes.format.cst.Formatter} drives concrete-syntax formatting, and
 * {@link de.splatgames.aether.nodes.format.FormatCodes} declares formatter diagnostics.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.format;

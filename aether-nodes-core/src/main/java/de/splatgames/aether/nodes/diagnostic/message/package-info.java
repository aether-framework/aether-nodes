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
 * Provides the structured message a diagnostic carries.
 *
 * <p>A message is never a formatted string. It is a template and its typed arguments, kept apart until the moment of
 * rendering, so the same message can be styled for a terminal, serialized for an editor or translated without being
 * parsed back. A styler decides how an argument is emphasized; a localizer supplies the template for a locale.
 *
 * <p>Every type in the package is immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.aether.nodes.diagnostic.message.Message
 * @see de.splatgames.aether.nodes.diagnostic.message.MessageTemplate
 * @see de.splatgames.aether.nodes.diagnostic.message.Arg
 */
package de.splatgames.aether.nodes.diagnostic.message;

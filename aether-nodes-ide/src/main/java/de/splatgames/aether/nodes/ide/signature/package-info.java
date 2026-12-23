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
 * Defines protocol-independent signature help: the call around the caret and the parameter that is being written.
 *
 * <p>A {@link de.splatgames.aether.nodes.ide.signature.SignatureHelpProvider} returns the signatures for one caret
 * position. A {@link de.splatgames.aether.nodes.ide.signature.Signature} is built from pieces of text and parameters,
 * so that nobody has to count where a parameter stands in it. Values remain valid after later workspace revisions.
 */
package de.splatgames.aether.nodes.ide.signature;

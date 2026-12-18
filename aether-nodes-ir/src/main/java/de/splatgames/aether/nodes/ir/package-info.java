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
 * Supplies compiler intermediate-representation building blocks and diagnostics.
 *
 * <p>The area combines dense integer {@link de.splatgames.aether.nodes.ir.graph graph algorithms} with a mutable
 * {@link de.splatgames.aether.nodes.ir.cfg control-flow graph} whose branches pass values as block arguments.
 * Diagnostic codes declared here describe invalid intermediate representations found at verification boundaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.ir;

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
 * Models mutable control-flow graphs with block parameters and single-definition values.
 *
 * <p>Every live block has ordered parameters and at most one terminating instruction. Branches carry arguments in
 * ordered block calls instead of using phi instructions. Structural inconsistencies are represented as verifier
 * problems so builders may pass through incomplete intermediate states without throwing.
 *
 * <p>A {@link de.splatgames.aether.nodes.ir.cfg.Cfg} is confined to one thread. Collections returned by its public API
 * are immutable snapshots and remain safe to iterate after later mutations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.ir.cfg;

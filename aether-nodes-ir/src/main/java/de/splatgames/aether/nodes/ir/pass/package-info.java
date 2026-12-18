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
 * Supplies dependency-tracked analyses and deterministic pass pipelines for intermediate representations.
 *
 * <p>An analysis cache belongs to one batch compilation and keeps results by stable unit id and analysis identity.
 * Passes state which results remain valid after mutation; invalidation follows recorded dependencies transitively.
 * Separate threads may use distinct units, while every individual unit remains confined to one thread at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
package de.splatgames.aether.nodes.ir.pass;

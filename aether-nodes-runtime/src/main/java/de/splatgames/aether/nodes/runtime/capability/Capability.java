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

package de.splatgames.aether.nodes.runtime.capability;

import org.jetbrains.annotations.ApiStatus;

/**
 * Marks a host authority that an embedder can grant explicitly to one guest evaluation.
 *
 * <p>Embedders declare a sub-interface per authority, such as a clock, random source, output channel or file service,
 * and grant one implementation through {@link CapabilitySet.Builder#grant(Class, Capability)}. Guest-visible behaviour
 * reaches host code only through granted interfaces; the runtime never reflects over an implementation to invoke it.
 *
 * <p>Applications implement sub-interfaces rather than this marker directly. Methods added to framework-provided
 * capability interfaces are default methods. Implementations define and document their own thread-safety contract.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CapabilitySet
 */
@ApiStatus.OverrideOnly
public interface Capability {
}

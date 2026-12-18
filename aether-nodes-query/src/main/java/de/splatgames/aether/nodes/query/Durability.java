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

package de.splatgames.aether.nodes.query;

import org.jetbrains.annotations.ApiStatus;

/**
 * Classifies how likely an input is to change between revisions.
 *
 * <p>Declaration order is significant and fixed: {@link #LOW} is less durable than {@link #MEDIUM}, which is less
 * durable than {@link #HIGH}. {@link InputWriter#set} without an explicit level uses {@code LOW}. A derived memo uses
 * the least durable input or memo read by its provider, {@code HIGH} when it reads no dependencies, and {@code LOW}
 * when it reads an absent input or reports an untracked read.
 *
 * <p>A memo at level {@code d} is revalidated with one comparison while no input whose recorded durability is at least
 * {@code d} has changed. The constants form a frozen set, so callers may use exhaustive switches.
 *
 * <h2>Typical levels</h2>
 * {@code LOW} suits open editor buffers and other frequently changing data. {@code MEDIUM} suits project configuration.
 * {@code HIGH} suits bundled libraries and standard includes.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=incrementalDurability :
 * final String text = "library";
 * try (IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build()) {
 *     engine.update(writer -> {
 *         writer.set(TEXT, "lib.cfg", text, Durability.HIGH);
 *         writer.set(TEXT, "open.cfg", "draft", Durability.LOW);
 *     });
 *     return engine.revision();
 * }
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see InputWriter#set(de.splatgames.aether.nodes.pipeline.query.InputDef, Object, Object, Durability)
 */
@ApiStatus.Experimental
public enum Durability {

    /**
     * Frequently changing input and the default for input writes.
     */
    LOW,

    /**
     * Project-level input that changes less often than editor state.
     */
    MEDIUM,

    /**
     * Stable bundled or installation-level input.
     */
    HIGH
}

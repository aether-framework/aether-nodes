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

package de.splatgames.aether.nodes.driver.output;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Buffers one compile job's output bytes before a target transaction commits them.
 *
 * <p>Every write copies its bytes. String writes encode strict UTF-8 without a byte-order mark and reject unpaired
 * surrogates rather than replacing them. A sink is confined to one thread at a time; hand-off between threads requires
 * a caller-provided happens-before edge.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OutputTarget.Transaction
 */
@ApiStatus.NonExtendable
public interface OutputSink {

    /**
     * Buffers bytes under a portable output path.
     *
     * @param path output path unique within the transaction
     * @param bytes bytes copied before the method returns
     * @throws NullPointerException if {@code path} or {@code bytes} is {@code null}
     * @throws IllegalArgumentException if the exact path was already written by the transaction
     * @throws IllegalStateException if the transaction is committed or closed
     */
    void write(@NotNull final OutputPath path, @NotNull final byte @NotNull [] bytes);

    /**
     * Encodes and buffers strict UTF-8 text without a byte-order mark.
     *
     * @param path output path unique within the transaction
     * @param text text encoded with malformed-input reporting
     * @throws NullPointerException if {@code path} or {@code text} is {@code null}
     * @throws IllegalArgumentException if the exact path was already written or the text contains an unpaired surrogate
     * @throws IllegalStateException if the transaction is committed or closed
     */
    void writeString(@NotNull final OutputPath path, @NotNull final CharSequence text);
}

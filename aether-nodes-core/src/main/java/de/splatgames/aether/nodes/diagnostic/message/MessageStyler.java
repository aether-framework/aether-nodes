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

package de.splatgames.aether.nodes.diagnostic.message;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Receives literal and argument pieces of a structured message in source order.
 *
 * <p>A formatted message starts and ends with a literal callback, even when that segment is empty, and alternates
 * literal and argument callbacks between them. A text message invokes {@link #literal(CharSequence)} once. Callbacks
 * run on the caller's thread; any exception thrown by an implementation propagates.
 *
 * <h2>Thread safety</h2>
 * Implementations define their own thread-safety policy. A message does not call one styler concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Message#appendTo(MessageStyler)
 */
@ApiStatus.OverrideOnly
public interface MessageStyler {

    /**
     * Receives one literal segment exactly as it appears after brace unescaping.
     *
     * @param text the literal text, possibly empty
     * @throws NullPointerException if {@code text} is {@code null}
     */
    void literal(@NotNull final CharSequence text);

    /**
     * Receives one typed bound argument.
     *
     * @param argument the immutable argument
     * @throws NullPointerException if {@code argument} is {@code null}
     */
    void argument(@NotNull final Arg argument);
}

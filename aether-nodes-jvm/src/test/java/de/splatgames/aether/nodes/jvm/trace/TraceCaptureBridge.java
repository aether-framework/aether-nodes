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

package de.splatgames.aether.nodes.jvm.trace;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Objects;

/**
 * Lets generated test code capture through the translator selected by its invoking test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TraceCaptureBridge {

    /**
     * Translator selected for the current generated call.
     */
    @Nullable
    private static volatile GuestTraceTranslator active;

    /**
     * Prevents construction of the generated-code bridge.
     */
    private TraceCaptureBridge() {
    }

    /**
     * Selects the translator used by the next generated capture.
     *
     * @param translator the translator to expose
     * @throws NullPointerException if {@code translator} is {@code null}
     */
    public static void set(@NotNull final GuestTraceTranslator translator) {
        active = java.util.Objects.requireNonNull(translator, "translator");
    }

    /**
     * Clears the selected translator after a generated call.
     */
    public static void clear() {
        active = null;
    }

    /**
     * Creates an ordinary throwable while generated code is active on the stack.
     *
     * @return a throwable whose normal trace omits hidden generated frames
     */
    @NotNull
    public static Throwable ordinaryThrowable() {
        return new Throwable("ordinary");
    }

    /**
     * Fails a generated dynamic-constant bootstrap with a stable nested cause.
     *
     * @param lookup the VM lookup for the generated class
     * @param name the dynamic constant name
     * @param type the requested dynamic constant type
     * @return never returns normally
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalStateException always, after validating the bootstrap arguments
     */
    @NotNull
    public static Object failingBootstrap(@NotNull final MethodHandles.Lookup lookup,
                                          @NotNull final String name,
                                          @NotNull final Class<?> type) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        throw new IllegalStateException("bootstrap boom");
    }

    /**
     * Captures the current generated stack through the selected translator.
     *
     * @return mapped frames from the active translator
     * @throws IllegalStateException if no translator has been selected
     */
    @NotNull
    public static List<MappedFrame> capture() {
        final GuestTraceTranslator translator = active;
        if (translator == null) {
            throw new IllegalStateException("no trace translator selected");
        }
        return translator.captureCurrent();
    }
}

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

package de.splatgames.aether.nodes.emit.literal;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Names a textual target whose representation can be reported by literal diagnostics.
 *
 * <p>The display name is stable English diagnostic text. Constants may be added in later releases; a switch over the
 * enum needs a {@code default} branch when it must remain source-compatible. Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiteralDiagnostics
 */
public enum LiteralTarget {

    /**
     * Java source text.
     */
    JAVA("Java"),

    /**
     * C source text.
     */
    C("C"),

    /**
     * JavaScript source text.
     */
    JS("JavaScript"),

    /**
     * LLVM intermediate-representation text.
     */
    LLVM_IR("LLVM IR"),

    /**
     * WebAssembly text format.
     */
    WAT("WebAssembly text");

    /**
     * English target name bound into {@code AN0700}.
     */
    @NotNull
    private final String displayName;

    /**
     * Creates a target constant with its diagnostic display name.
     *
     * @param displayName the stable English target name
     * @throws NullPointerException if {@code displayName} is {@code null}
     */
    LiteralTarget(@NotNull final String displayName) {
        this.displayName = Objects.requireNonNull(displayName, "displayName");
    }

    /**
     * Returns the English target name used in diagnostic messages.
     *
     * @return the stable non-null display name
     */
    @NotNull
    public String displayName() {
        return this.displayName;
    }
}

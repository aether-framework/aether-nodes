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

package de.splatgames.aether.nodes.kit.jvmsig;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies optional Java declaration features retained by the JVM-signature syntax front end.
 *
 * <p>The display name is the stable lower-case noun phrase used when a configured compiler rejects the feature. The
 * enum is immutable and thread-safe. Additional features may be added in later releases, so source-compatible switches
 * require a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum SignatureFeature {

    /**
     * Source annotations.
     */
    ANNOTATIONS("annotations"),

    /**
     * Declaration and parameter modifiers.
     */
    MODIFIERS("modifiers"),

    /**
     * Formal parameter names.
     */
    PARAMETER_NAMES("parameter names"),

    /**
     * A method declarator name.
     */
    METHOD_NAME("a method name"),

    /**
     * A declared throws clause.
     */
    THROWS("a throws clause"),

    /**
     * A method receiver parameter.
     */
    RECEIVER_PARAMETER("a receiver parameter"),

    /**
     * Array brackets written after a declarator name.
     */
    C_STYLE_ARRAYS("C-style array brackets");

    /**
     * The lower-case noun phrase used in diagnostics.
     */
    @NotNull
    private final String displayName;

    /**
     * Creates one feature declaration.
     *
     * @param displayName the stable lower-case diagnostic noun phrase
     * @throws NullPointerException if {@code displayName} is {@code null}
     */
    SignatureFeature(@NotNull final String displayName) {
        this.displayName = Objects.requireNonNull(displayName, "displayName");
    }

    /**
     * Returns the stable lower-case noun phrase used in diagnostic messages.
     *
     * @return a non-empty phrase without a trailing period
     */
    @NotNull
    @Contract(pure = true)
    public String displayName() {
        return this.displayName;
    }
}

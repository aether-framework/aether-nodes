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

package de.splatgames.aether.nodes.examples.snippets.runtime;

import de.splatgames.aether.nodes.runtime.Environment;
import org.jetbrains.annotations.NotNull;

/**
 * Supplies a complete name-keyed environment example included from public API JavaDoc.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class EnvironmentSnippets {

    /**
     * Prevents construction of the snippet container.
     */
    private EnvironmentSnippets() {
    }

    /**
     * Defines child bindings and assigns the nearest parent binding.
     *
     * @return the literal lookup, visibility and local-order summary
     */
    @NotNull
    public static String environmentScopes() {
        // @formatter:off
        // @start region="environmentScopes"
        final Environment root = Environment.root();
        root.define("x", 1L);
        final Environment child = root.child();
        child.define("y", 2L);
        child.assign("x", 3L);
        return root.lookup("x") + " " + child.lookup("y") + " "
                + root.isBound("y") + " " + child.localNames();
        // @end
        // @formatter:on
    }
}

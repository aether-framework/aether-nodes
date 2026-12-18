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

package de.splatgames.aether.nodes.jvm.define.internal.anchor;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;

/**
 * Supplies the full-privilege lookup for the framework's otherwise empty hidden-class package.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class FrameworkAnchor {

    /**
     * Full-privilege lookup whose lookup class is the framework anchor.
     */
    @NotNull
    public static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /**
     * Prevents construction of the anchor.
     *
     * @throws AssertionError always
     */
    private FrameworkAnchor() {
        throw new AssertionError("no instances");
    }
}

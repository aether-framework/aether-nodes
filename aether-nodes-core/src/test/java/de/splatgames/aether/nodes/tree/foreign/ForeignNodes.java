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

package de.splatgames.aether.nodes.tree.foreign;

import org.jetbrains.annotations.NotNull;

import java.lang.invoke.MethodHandles;

/**
 * Exposes a package-private record and its package lookup to access-control tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ForeignNodes {

    /**
     * Prevents construction of the fixture container.
     */
    private ForeignNodes() {
    }

    /**
     * Creates an instance whose runtime record class is package-private.
     *
     * @return a hidden record through its public marker interface
     */
    @NotNull
    public static Marker hidden() {
        return new Hidden(7);
    }

    /**
     * Returns a lookup with package access to the hidden record.
     *
     * @return the foreign fixture package lookup
     */
    @NotNull
    public static MethodHandles.Lookup lookup() {
        return MethodHandles.lookup();
    }

    /**
     * Public node type implemented by the hidden runtime record.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Marker {
    }

    /**
     * Package-private record used to prove that foreign lookups cannot access it.
     *
     * @param value the shallow fixture value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Hidden(int value) implements Marker {
    }
}

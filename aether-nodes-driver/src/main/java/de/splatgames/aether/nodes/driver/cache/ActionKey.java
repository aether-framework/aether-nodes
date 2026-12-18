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

package de.splatgames.aether.nodes.driver.cache;

import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies a cacheable compiler action by its deterministic content digest.
 *
 * <p>Values are immutable and thread-safe. The domain and every tracked input must be encoded by {@link KeyWriter}
 * before constructing the key.
 *
 * @param digest deterministic SHA-256 action digest
 * @author Erik Pförtner
 * @since 0.1.0
 * @see KeyWriter
 */
public record ActionKey(@NotNull Digest digest) {

    /**
     * Rejects a missing action digest.
     *
     * @throws NullPointerException if {@code digest} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ActionKey {
        Objects.requireNonNull(digest, "digest");
    }

    /**
     * Returns a bounded canonical representation.
     *
     * @return {@code ActionKey[} followed by the digest hex and {@code ]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ActionKey[" + this.digest.toHex() + ']';
    }
}

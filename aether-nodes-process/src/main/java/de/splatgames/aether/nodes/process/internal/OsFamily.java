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

package de.splatgames.aether.nodes.process.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;

/**
 * Classifies operating systems for execution branches that differ in observable semantics.
 *
 * <p>Values are immutable and thread-safe. Detection reads {@code os.name} each time so tests can validate mapping
 * without retaining mutable global state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public enum OsFamily {

    /**
     * Linux with procfs process metadata.
     */
    LINUX,

    /**
     * macOS without Linux procfs helpers.
     */
    MAC,

    /**
     * Microsoft Windows process semantics.
     */
    WINDOWS,

    /**
     * Another POSIX-like or otherwise unknown operating system.
     */
    OTHER_POSIX;

    /**
     * Detects the family from the current {@code os.name} property.
     *
     * @return the classified running platform
     */
    @NotNull
    public static OsFamily current() {
        return of(System.getProperty("os.name", ""));
    }

    /**
     * Classifies one operating-system name using locale-independent case conversion.
     *
     * @param name the non-null property value
     * @return the corresponding family
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    static OsFamily of(@NotNull final String name) {
        final String normalized = Objects.requireNonNull(name, "name").toLowerCase(Locale.ROOT);
        if (normalized.startsWith("windows")) {
            return WINDOWS;
        }
        if (normalized.startsWith("linux")) {
            return LINUX;
        }
        if (normalized.startsWith("mac")) {
            return MAC;
        }
        return OTHER_POSIX;
    }

    /**
     * Reports whether Windows-specific process behaviour applies.
     *
     * @return {@code true} only for {@link #WINDOWS}
     */
    @Contract(pure = true)
    public boolean isWindows() {
        return this == WINDOWS;
    }
}

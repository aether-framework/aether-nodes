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

package de.splatgames.aether.nodes.process.isolation;

import org.jetbrains.annotations.NotNull;

/**
 * Prints each child-process argument as lowercase UTF-16 hexadecimal code units.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ArgEchoMain {

    /**
     * Prevents fixture construction.
     */
    private ArgEchoMain() {
    }

    /**
     * Prints one ASCII line per argument so tests can recover exact UTF-16 content.
     *
     * @param arguments values to encode
     */
    public static void main(@NotNull final String @NotNull [] arguments) {
        for (final String argument : arguments) {
            final StringBuilder line = new StringBuilder(argument.length() * 4);
            for (int index = 0; index < argument.length(); index++) {
                final int value = argument.charAt(index);
                line.append(Character.forDigit((value >>> 12) & 0xF, 16));
                line.append(Character.forDigit((value >>> 8) & 0xF, 16));
                line.append(Character.forDigit((value >>> 4) & 0xF, 16));
                line.append(Character.forDigit(value & 0xF, 16));
            }
            System.out.println(line);
        }
    }
}

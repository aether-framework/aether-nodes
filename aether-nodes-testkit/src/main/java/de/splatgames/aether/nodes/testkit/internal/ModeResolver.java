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

package de.splatgames.aether.nodes.testkit.internal;

import de.splatgames.aether.nodes.testkit.Expect;
import de.splatgames.aether.nodes.testkit.ExpectMode;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Resolves the snapshot update mode from raw configuration values.
 *
 * <p>Resolution validates both sources before applying precedence so an invalid lower-precedence value cannot remain
 * hidden. Keeping the resolver separate also permits deterministic tests without mutating process-wide configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ModeResolver {

    /**
     * Accepted values appended once after all invalid-source descriptions.
     */
    private static final String ACCEPTED = "accepted values are verify, update and strict";

    /**
     * Prevents utility-class instantiation.
     */
    private ModeResolver() {
    }

    /**
     * Resolves the current process configuration.
     *
     * @return the selected expectation mode
     * @throws IllegalStateException if either configured value is invalid
     * @see #resolve(String, String)
     */
    @NotNull
    public static ExpectMode fromSystem() {
        return resolve(System.getProperty(Expect.MODE_PROPERTY), System.getenv(Expect.MODE_ENVIRONMENT));
    }

    /**
     * Resolves two raw configuration values with strict mode taking global precedence.
     *
     * <p>Null, empty and whitespace-only values are unset. Values are stripped and compared case-insensitively using
     * the root locale. After validation, strict from either source wins, then the property, then the environment; an
     * unset pair resolves to {@link ExpectMode#VERIFY}.
     *
     * @param propertyValue the raw system-property value, or {@code null} when unset
     * @param environmentValue the raw environment-variable value, or {@code null} when unset
     * @return the selected expectation mode
     * @throws IllegalStateException if either non-blank value is not accepted
     */
    @NotNull
    public static ExpectMode resolve(@Nullable final String propertyValue, @Nullable final String environmentValue) {
        final String property = normalize(propertyValue);
        final String environment = normalize(environmentValue);
        final ExpectMode propertyMode = parse(property);
        final ExpectMode environmentMode = parse(environment);
        final List<String> errors = new ArrayList<>(2);
        if (property != null && propertyMode == null) {
            errors.add("invalid expectation mode \"" + propertyValue + "\" in system property "
                    + Expect.MODE_PROPERTY);
        }
        if (environment != null && environmentMode == null) {
            errors.add("invalid expectation mode \"" + environmentValue + "\" in environment variable "
                    + Expect.MODE_ENVIRONMENT);
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException(String.join("; ", errors) + "; " + ACCEPTED);
        }
        if (propertyMode == ExpectMode.STRICT || environmentMode == ExpectMode.STRICT) {
            return ExpectMode.STRICT;
        }
        if (propertyMode != null) {
            return propertyMode;
        }
        if (environmentMode != null) {
            return environmentMode;
        }
        return ExpectMode.VERIFY;
    }

    /**
     * Strips a raw value and converts a blank result to the unset sentinel.
     *
     * @param value the raw value, or {@code null}
     * @return the stripped value, or {@code null} when unset
     */
    @Nullable
    private static String normalize(@Nullable final String value) {
        if (value == null) {
            return null;
        }
        final String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    /**
     * Converts a normalized spelling to a mode without reporting failure.
     *
     * @param value the normalized value, or {@code null}
     * @return the matching mode, or {@code null} for unset or invalid input
     */
    @Nullable
    private static ExpectMode parse(@Nullable final String value) {
        if (value == null) {
            return null;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "verify" -> ExpectMode.VERIFY;
            case "update" -> ExpectMode.UPDATE;
            case "strict" -> ExpectMode.STRICT;
            default -> null;
        };
    }
}

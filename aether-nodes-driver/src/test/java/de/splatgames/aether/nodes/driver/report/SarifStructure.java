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

package de.splatgames.aether.nodes.driver.report;

import de.splatgames.aether.nodes.json.Json;
import de.splatgames.aether.nodes.json.JsonArray;
import de.splatgames.aether.nodes.json.JsonBoolean;
import de.splatgames.aether.nodes.json.JsonNumber;
import de.splatgames.aether.nodes.json.JsonObject;
import de.splatgames.aether.nodes.json.JsonParseResult;
import de.splatgames.aether.nodes.json.JsonString;
import de.splatgames.aether.nodes.json.JsonValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Performs deterministic hand-written checks for the SARIF subset emitted by the driver.
 *
 * <p>The checker deliberately has no SARIF-library dependency. It verifies required schema properties, fixed version
 * and column vocabulary, rule references, location ids and relationships, invocations, stacks and fixes. It is a test
 * oracle rather than a general SARIF validator.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SarifStructure {

    /**
     * Required schema URI.
     */
    @NotNull
    private static final String SCHEMA =
            "https://docs.oasis-open.org/sarif/sarif/v2.1.0/errata01/os/schemas/sarif-schema-2.1.0.json";

    /**
     * Allowed SARIF result levels.
     */
    @NotNull
    private static final Set<String> LEVELS = Set.of("none", "note", "warning", "error");

    /**
     * Allowed SARIF column units.
     */
    @NotNull
    private static final Set<String> COLUMN_KINDS = Set.of("utf16CodeUnits", "unicodeCodePoints");

    /**
     * Prevents construction of the checker namespace.
     */
    private SarifStructure() {
    }

    /**
     * Returns all structural violations in traversal order.
     *
     * @param text candidate SARIF JSON
     * @return immutable violation descriptions
     */
    @NotNull
    static List<String> errors(@NotNull final String text) {
        final List<String> errors = new ArrayList<>();
        final JsonParseResult parsed = Json.read(text);
        if (!parsed.isSuccess()) {
            errors.add("$: invalid JSON");
            return List.copyOf(errors);
        }
        final JsonObject root = object(parsed.value(), "$", errors);
        if (root == null) {
            return List.copyOf(errors);
        }
        requireStringValue(root, "$schema", SCHEMA, "$", errors);
        requireStringValue(root, "version", "2.1.0", "$", errors);
        final JsonArray runs = array(root.find("runs"), "$.runs", errors);
        if (runs != null) {
            for (int index = 0; index < runs.size(); index++) {
                final String path = "$.runs[" + index + ']';
                final JsonObject run = object(runs.get(index), path, errors);
                if (run != null) {
                    checkRun(run, path, errors);
                }
            }
        }
        return List.copyOf(errors);
    }

    /**
     * Throws an assertion failure when a candidate has structural violations.
     *
     * @param text candidate SARIF JSON
     * @throws AssertionError if any violation is found
     */
    static void assertValid(@NotNull final String text) {
        final List<String> errors = errors(text);
        if (!errors.isEmpty()) {
            throw new AssertionError(String.join("\n", errors));
        }
    }

    /**
     * Checks one run and all nested model collections.
     *
     * @param run run object
     * @param path JSON path
     * @param errors violation destination
     */
    private static void checkRun(@NotNull final JsonObject run,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        final JsonObject tool = object(run.find("tool"), path + ".tool", errors);
        int driverRules = 0;
        int extensionRules = 0;
        boolean extensionsPresent = false;
        if (tool != null) {
            final JsonObject driver = object(tool.find("driver"), path + ".tool.driver", errors);
            if (driver != null) {
                driverRules = checkToolComponent(driver, path + ".tool.driver", errors);
            }
            final JsonValue extensionsValue = tool.find("extensions");
            if (extensionsValue != null) {
                extensionsPresent = true;
                final JsonArray extensions = array(extensionsValue, path + ".tool.extensions", errors);
                if (extensions != null) {
                    for (int index = 0; index < extensions.size(); index++) {
                        final String extensionPath = path + ".tool.extensions[" + index + ']';
                        final JsonObject extension = object(extensions.get(index), extensionPath, errors);
                        if (extension != null) {
                            final int count = checkToolComponent(extension, extensionPath, errors);
                            if (index == 0) {
                                extensionRules = count;
                            }
                        }
                    }
                }
            }
        }
        final String columnKind = string(run.find("columnKind"), path + ".columnKind", errors);
        if (columnKind != null && !COLUMN_KINDS.contains(columnKind)) {
            errors.add(path + ".columnKind: unknown column kind");
        }
        final JsonArray invocations = array(run.find("invocations"), path + ".invocations", errors);
        if (invocations != null) {
            checkInvocations(invocations, path + ".invocations", errors);
        }
        final JsonArray results = array(run.find("results"), path + ".results", errors);
        if (results != null) {
            for (int index = 0; index < results.size(); index++) {
                final String resultPath = path + ".results[" + index + ']';
                final JsonObject result = object(results.get(index), resultPath, errors);
                if (result != null) {
                    checkResult(
                            result, resultPath, driverRules, extensionRules, extensionsPresent, errors);
                }
            }
        }
    }

    /**
     * Checks one tool component and returns its rule count.
     *
     * @param component component object
     * @param path JSON path
     * @param errors violation destination
     * @return number of structurally present rules
     */
    private static int checkToolComponent(@NotNull final JsonObject component,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        string(component.find("name"), path + ".name", errors);
        final JsonValue rulesValue = component.find("rules");
        if (rulesValue == null) {
            return 0;
        }
        final JsonArray rules = array(rulesValue, path + ".rules", errors);
        if (rules == null) {
            return 0;
        }
        for (int index = 0; index < rules.size(); index++) {
            final String rulePath = path + ".rules[" + index + ']';
            final JsonObject rule = object(rules.get(index), rulePath, errors);
            if (rule != null) {
                string(rule.find("id"), rulePath + ".id", errors);
                final JsonValue shortDescription = rule.find("shortDescription");
                if (shortDescription != null) {
                    checkMessage(shortDescription, rulePath + ".shortDescription", errors);
                }
                final JsonValue fullDescription = rule.find("fullDescription");
                if (fullDescription != null) {
                    checkMessage(fullDescription, rulePath + ".fullDescription", errors);
                }
            }
        }
        return rules.size();
    }

    /**
     * Checks invocations and execution notifications.
     *
     * @param invocations invocation array
     * @param path JSON path
     * @param errors violation destination
     */
    private static void checkInvocations(@NotNull final JsonArray invocations,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        for (int index = 0; index < invocations.size(); index++) {
            final String invocationPath = path + '[' + index + ']';
            final JsonObject invocation = object(invocations.get(index), invocationPath, errors);
            if (invocation == null) {
                continue;
            }
            if (!(invocation.find("executionSuccessful") instanceof JsonBoolean)) {
                errors.add(invocationPath + ".executionSuccessful: boolean required");
            }
            final JsonValue notificationsValue = invocation.find("toolExecutionNotifications");
            if (notificationsValue != null) {
                final JsonArray notifications = array(
                        notificationsValue, invocationPath + ".toolExecutionNotifications", errors);
                if (notifications != null) {
                    for (int notificationIndex = 0;
                         notificationIndex < notifications.size(); notificationIndex++) {
                        final String notificationPath = invocationPath + ".toolExecutionNotifications["
                                + notificationIndex + ']';
                        final JsonObject notification = object(
                                notifications.get(notificationIndex), notificationPath, errors);
                        if (notification != null) {
                            checkMessage(notification.find("message"), notificationPath + ".message", errors);
                        }
                    }
                }
            }
        }
    }

    /**
     * Checks one result, its references and nested locations.
     *
     * @param result result object
     * @param path JSON path
     * @param driverRules driver rule count
     * @param extensionRules first extension rule count
     * @param extensionsPresent whether any extension component exists
     * @param errors violation destination
     */
    private static void checkResult(@NotNull final JsonObject result,
            @NotNull final String path,
            final int driverRules,
            final int extensionRules,
            final boolean extensionsPresent,
            @NotNull final List<String> errors) {
        checkMessage(result.find("message"), path + ".message", errors);
        final String level = string(result.find("level"), path + ".level", errors);
        if (level != null && !LEVELS.contains(level)) {
            errors.add(path + ".level: unknown level");
        }
        final JsonValue ruleIndexValue = result.find("ruleIndex");
        if (ruleIndexValue != null) {
            final Integer ruleIndex = integer(ruleIndexValue, path + ".ruleIndex", errors);
            if (ruleIndex != null && (ruleIndex < 0 || ruleIndex >= driverRules)) {
                errors.add(path + ".ruleIndex: out of driver rule range");
            }
        }
        final JsonValue ruleValue = result.find("rule");
        if (ruleValue != null) {
            final JsonObject rule = object(ruleValue, path + ".rule", errors);
            if (rule != null) {
                final Integer index = integer(rule.find("index"), path + ".rule.index", errors);
                if (index != null && (index < 0 || index >= extensionRules)) {
                    errors.add(path + ".rule.index: out of extension rule range");
                }
                final JsonObject component = object(
                        rule.find("toolComponent"), path + ".rule.toolComponent", errors);
                if (component != null) {
                    final Integer componentIndex = integer(
                            component.find("index"), path + ".rule.toolComponent.index", errors);
                    if (!extensionsPresent || componentIndex == null || componentIndex != 0) {
                        errors.add(path + ".rule.toolComponent.index: extension zero required");
                    }
                }
            }
        }
        checkLocations(result, path, errors);
        checkStacks(result.find("stacks"), path + ".stacks", errors);
        checkFixes(result.find("fixes"), path + ".fixes", errors);
    }

    /**
     * Checks location ids and validates every relationship target after collecting all ids.
     *
     * @param result containing result
     * @param path JSON path
     * @param errors violation destination
     */
    private static void checkLocations(@NotNull final JsonObject result,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        final Set<Integer> ids = new HashSet<>();
        final List<LocationWithPath> locations = new ArrayList<>();
        final JsonValue anchorsValue = result.find("locations");
        if (anchorsValue != null) {
            final JsonArray anchors = array(anchorsValue, path + ".locations", errors);
            if (anchors != null) {
                for (int index = 0; index < anchors.size(); index++) {
                    final String locationPath = path + ".locations[" + index + ']';
                    final JsonObject location = object(anchors.get(index), locationPath, errors);
                    if (location != null) {
                        final Integer id = integer(location.find("id"), locationPath + ".id", errors);
                        if (id != null) {
                            if (!ids.add(id)) {
                                errors.add(locationPath + ".id: duplicate location id");
                            }
                        }
                        locations.add(new LocationWithPath(location, locationPath));
                    }
                }
            }
        }
        final JsonValue relatedValue = result.find("relatedLocations");
        if (relatedValue != null) {
            final JsonArray related = array(relatedValue, path + ".relatedLocations", errors);
            if (related != null) {
                for (int index = 0; index < related.size(); index++) {
                    final String locationPath = path + ".relatedLocations[" + index + ']';
                    final JsonObject location = object(related.get(index), locationPath, errors);
                    if (location != null) {
                        final Integer id = integer(location.find("id"), locationPath + ".id", errors);
                        if (id != null) {
                            if (id < 1) {
                                errors.add(locationPath + ".id: related id must be at least one");
                            }
                            if (!ids.add(id)) {
                                errors.add(locationPath + ".id: duplicate location id");
                            }
                        }
                        locations.add(new LocationWithPath(location, locationPath));
                    }
                }
            }
        }
        for (final LocationWithPath location : locations) {
            final JsonValue relationshipsValue = location.location().find("relationships");
            if (relationshipsValue == null) {
                continue;
            }
            final JsonArray relationships = array(
                    relationshipsValue, location.path() + ".relationships", errors);
            if (relationships != null) {
                for (int index = 0; index < relationships.size(); index++) {
                    final String relationshipPath = location.path() + ".relationships[" + index + ']';
                    final JsonObject relationship = object(
                            relationships.get(index), relationshipPath, errors);
                    if (relationship != null) {
                        final Integer target = integer(
                                relationship.find("target"), relationshipPath + ".target", errors);
                        if (target != null && !ids.contains(target)) {
                            errors.add(relationshipPath + ".target: unknown location id");
                        }
                    }
                }
            }
        }
    }

    /**
     * Checks stacks and required frame arrays.
     *
     * @param value optional stacks value
     * @param path JSON path
     * @param errors violation destination
     */
    private static void checkStacks(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        if (value == null) {
            return;
        }
        final JsonArray stacks = array(value, path, errors);
        if (stacks == null) {
            return;
        }
        for (int index = 0; index < stacks.size(); index++) {
            final String stackPath = path + '[' + index + ']';
            final JsonObject stack = object(stacks.get(index), stackPath, errors);
            if (stack != null) {
                array(stack.find("frames"), stackPath + ".frames", errors);
            }
        }
    }

    /**
     * Checks required fix, artifact-change and replacement properties.
     *
     * @param value optional fixes value
     * @param path JSON path
     * @param errors violation destination
     */
    private static void checkFixes(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        if (value == null) {
            return;
        }
        final JsonArray fixes = array(value, path, errors);
        if (fixes == null) {
            return;
        }
        for (int fixIndex = 0; fixIndex < fixes.size(); fixIndex++) {
            final String fixPath = path + '[' + fixIndex + ']';
            final JsonObject fix = object(fixes.get(fixIndex), fixPath, errors);
            if (fix == null) {
                continue;
            }
            final JsonArray changes = array(fix.find("artifactChanges"), fixPath + ".artifactChanges", errors);
            if (changes == null) {
                continue;
            }
            for (int changeIndex = 0; changeIndex < changes.size(); changeIndex++) {
                final String changePath = fixPath + ".artifactChanges[" + changeIndex + ']';
                final JsonObject change = object(changes.get(changeIndex), changePath, errors);
                if (change == null) {
                    continue;
                }
                object(change.find("artifactLocation"), changePath + ".artifactLocation", errors);
                final JsonArray replacements = array(
                        change.find("replacements"), changePath + ".replacements", errors);
                if (replacements != null) {
                    for (int replacementIndex = 0;
                         replacementIndex < replacements.size(); replacementIndex++) {
                        final String replacementPath = changePath + ".replacements["
                                + replacementIndex + ']';
                        final JsonObject replacement = object(
                                replacements.get(replacementIndex), replacementPath, errors);
                        if (replacement != null) {
                            object(replacement.find("deletedRegion"),
                                    replacementPath + ".deletedRegion", errors);
                        }
                    }
                }
            }
        }
    }

    /**
     * Checks a required multiformat message string.
     *
     * @param value message candidate
     * @param path JSON path
     * @param errors violation destination
     */
    private static void checkMessage(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        final JsonObject message = object(value, path, errors);
        if (message != null) {
            string(message.find("text"), path + ".text", errors);
        }
    }

    /**
     * Requires one exact string member value.
     *
     * @param object containing object
     * @param name member name
     * @param expected expected text
     * @param path containing path
     * @param errors violation destination
     */
    private static void requireStringValue(@NotNull final JsonObject object,
            @NotNull final String name,
            @NotNull final String expected,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        final String value = string(object.find(name), path + '.' + name, errors);
        if (value != null && !expected.equals(value)) {
            errors.add(path + '.' + name + ": expected " + expected);
        }
    }

    /**
     * Decodes an object or records one type violation.
     *
     * @param value candidate value
     * @param path JSON path
     * @param errors violation destination
     * @return object, or {@code null}
     */
    @Nullable
    private static JsonObject object(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        if (value instanceof final JsonObject object) {
            return object;
        }
        errors.add(path + ": object required");
        return null;
    }

    /**
     * Decodes an array or records one type violation.
     *
     * @param value candidate value
     * @param path JSON path
     * @param errors violation destination
     * @return array, or {@code null}
     */
    @Nullable
    private static JsonArray array(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        if (value instanceof final JsonArray array) {
            return array;
        }
        errors.add(path + ": array required");
        return null;
    }

    /**
     * Decodes a string or records one type violation.
     *
     * @param value candidate value
     * @param path JSON path
     * @param errors violation destination
     * @return string, or {@code null}
     */
    @Nullable
    private static String string(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        if (value instanceof final JsonString string) {
            return string.value();
        }
        errors.add(path + ": string required");
        return null;
    }

    /**
     * Decodes an exact integer or records one type violation.
     *
     * @param value candidate value
     * @param path JSON path
     * @param errors violation destination
     * @return integer, or {@code null}
     */
    @Nullable
    private static Integer integer(@Nullable final JsonValue value,
            @NotNull final String path,
            @NotNull final List<String> errors) {
        if (value instanceof final JsonNumber number) {
            try {
                return number.intValueExact();
            } catch (final ArithmeticException failure) {
                errors.add(path + ": integer required");
                return null;
            }
        }
        errors.add(path + ": integer required");
        return null;
    }

    /**
     * Pairs a location object with its path for deferred target validation.
     *
     * @param location location object
     * @param path JSON path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record LocationWithPath(@NotNull JsonObject location, @NotNull String path) {
    }
}

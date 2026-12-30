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

package de.splatgames.aether.nodes.architecture;

import de.splatgames.aether.nodes.architecture.support.JavaSources;
import de.splatgames.aether.nodes.architecture.support.Repository;
import de.splatgames.aether.nodes.architecture.support.SourceFile;
import de.splatgames.aether.nodes.architecture.support.SourceSet;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Rejects diagnostic arguments that carry the message of a thrown exception.
 *
 * <p>The message of an unexpected exception may carry data of the program being processed, and diagnostics reach
 * terminals, logs and report files. The sweep reads every production source and follows a message from
 * {@code getMessage()} into an {@code Arg} binding: directly, through a local {@code String} assigned from it, or
 * through a helper method that returns it. A binding whose text the framework or the failing component words on
 * purpose for the user is listed in {@link #EXPECTED} with the reason.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class ExceptionMessageDiagnosticsTest {

    /**
     * Reason shared by the editor features: they answer the user who has the file open and hide nothing from them.
     */
    private static final String EDITOR =
            "editor features answer the user who has the file open in the editor and hide nothing from them";

    /**
     * Bindings allowed to show an exception message, keyed by module, path below the root package and argument name.
     */
    private static final Map<String, String> EXPECTED = Map.of(
            "aether-nodes-core/lex/LexRun.java#detail",
            "a LexerContractException carries a contract violation that the framework words itself",
            "aether-nodes-ide/ide/Analysis.java#exception",
            EDITOR,
            "aether-nodes-ide/ide/internal/CheckFileQuery.java#exception",
            EDITOR,
            "aether-nodes-lsp/lsp/internal/ServerSession.java#exception",
            EDITOR,
            "aether-nodes-lsp/lsp/internal/TypedRoute.java#exception",
            EDITOR,
            "aether-nodes-json/json/rpc/endpoint/Dispatch.java#exception",
            "a handler failure is answered to the peer that sent the request, the editor in a language server",
            "aether-nodes-jvm/jvm/define/ClassDefinitionException.java#message",
            "the JVM words the rejection of a generated class by its structure when it defines the class");

    /**
     * Sources allowed to print a stack trace with its messages, with the reason.
     */
    private static final Map<String, String> PRINTED_TRACES = Map.of(
            "aether-nodes-process/process/isolation/worker/WorkerServer.java",
            "a worker prints the failure of the task it runs to its own error stream, which the host started");

    /**
     * Source directory and root package that the keys of {@link #EXPECTED} leave out.
     */
    private static final String PACKAGE_ROOT = "/src/main/java/de/splatgames/aether/nodes/";

    /**
     * Finds the start of a diagnostic argument binding and captures the argument name.
     */
    private static final Pattern ARGUMENT = Pattern.compile("\\bArg\\.\\w+\\(\\s*\"(\\w+)\"\\s*,");

    /**
     * Finds a local string assignment.
     */
    private static final Pattern STRING_ASSIGNMENT = Pattern.compile("\\bString\\s+(\\w+)\\s*=\\s*([^;]*);");

    /**
     * Finds the closing brace of a member or nested member.
     */
    private static final Pattern MEMBER_END = Pattern.compile("\\n {4,8}}\\n");

    /**
     * Finds the header of a method that returns a string.
     */
    private static final Pattern STRING_METHOD = Pattern.compile("\\bString\\s+(\\w+)\\s*\\([^)]*\\)\\s*\\{");

    /**
     * Finds the declared top-level type name.
     */
    private static final Pattern TYPE_NAME = Pattern.compile(
            "\\b(?:class|enum|record|interface)\\s+(\\w+)");

    @Test
    @DisplayName("no diagnostic argument is bound from the message of a thrown exception")
    void bindsNoExceptionMessage() {
        final List<Source> sources = new ArrayList<>();
        for (final SourceFile file : JavaSources.list(Repository.current())) {
            if (file.set() == SourceSet.MAIN) {
                sources.add(new Source(file.relativePath(), withoutComments(read(file))));
            }
        }
        final Set<String> helpers = helpers(sources);
        final Set<String> findings = new TreeSet<>();
        final Set<String> used = new HashSet<>();
        for (final Source source : sources) {
            for (final String argument : messageArguments(source, helpers)) {
                final String key = source.path().replace(PACKAGE_ROOT, "/") + "#" + argument;
                if (EXPECTED.containsKey(key)) {
                    used.add(key);
                } else {
                    findings.add(key);
                }
            }
        }

        assertThat(findings).as("arguments bound from an exception message").isEmpty();
        assertThat(used).as("allowlisted bindings that still exist").containsExactlyInAnyOrderElementsOf(
                EXPECTED.keySet());
    }

    @Test
    @DisplayName("no production code prints the stack trace of an exception with its messages")
    void printsNoStackTraceWithMessages() {
        final Set<String> findings = new TreeSet<>();
        for (final SourceFile file : JavaSources.list(Repository.current())) {
            if (file.set() == SourceSet.MAIN && withoutComments(read(file)).contains(".printStackTrace(")) {
                findings.add(file.relativePath().replace(PACKAGE_ROOT, "/"));
            }
        }

        assertThat(findings).as("stack traces printed with their messages")
                .containsExactlyInAnyOrderElementsOf(PRINTED_TRACES.keySet());
    }

    @Test
    @DisplayName("the sweep follows a message through locals and helper methods but not into another member")
    void followsMessageFlow() {
        final Source direct = new Source("a/A.java", "class A { void f(Throwable t) { "
                + "Arg.text(\"message\", t.getMessage()); } }");
        final Source local = new Source("b/B.java", "class B { void f(Throwable t) { "
                + "final String text = t.getMessage() == null ? \"none\" : t.getMessage(); "
                + "Arg.text(\"detail\", text); } }");
        final Source helper = new Source("c/C.java", "class C { static String messageOf(Throwable t) { "
                + "return t.getMessage(); } void f(Throwable t) { Arg.text(\"reason\", messageOf(t)); } }");
        final Source qualified = new Source("d/D.java", "class D { void f(Throwable t) { "
                + "Arg.text(\"message\", C.messageOf(t)); Arg.code(\"type\", t.getClass().getName()); } }");
        final Source chained = new Source("e/E.java", "class E { void f(Throwable t) { "
                + "final String first = t.getMessage(); final String line = first.strip(); "
                + "Arg.text(\"message\", line); } }");
        final Source otherMember = new Source("f/F.java", "class F {\n    boolean g(Throwable t) {\n"
                + "        final String message = t.getMessage();\n        return message == null;\n    }\n"
                + "    void f(String message) {\n        Arg.text(\"message\", message);\n    }\n}\n");
        final List<Source> sources = List.of(direct, local, helper, qualified, chained, otherMember);
        final Set<String> helpers = helpers(sources);

        assertThat(messageArguments(direct, helpers)).containsExactly("message");
        assertThat(messageArguments(local, helpers)).containsExactly("detail");
        assertThat(messageArguments(helper, helpers)).containsExactly("reason");
        assertThat(messageArguments(qualified, helpers)).containsExactly("message");
        assertThat(messageArguments(chained, helpers)).containsExactly("message");
        assertThat(messageArguments(otherMember, helpers)).isEmpty();
    }

    /**
     * Collects the string methods whose body reads an exception message, qualified and unqualified.
     *
     * @param sources comment-free production sources
     * @return call spellings of message-returning helpers, such as {@code "Type.name("} and {@code "name("}
     */
    @NotNull
    private static Set<String> helpers(@NotNull final List<Source> sources) {
        final Set<String> helpers = new HashSet<>();
        for (final Source source : sources) {
            final Matcher type = TYPE_NAME.matcher(source.text());
            final String owner = type.find() ? type.group(1) : "";
            final Matcher method = STRING_METHOD.matcher(source.text());
            while (method.find()) {
                final String body = block(source.text(), method.end() - 1);
                if (readsMessage(body, Set.of())) {
                    helpers.add(owner + "." + method.group(1) + "(");
                    helpers.add("#" + owner + "#" + method.group(1) + "(");
                }
            }
        }
        return helpers;
    }

    /**
     * Returns the names of the arguments in one source that are bound from an exception message.
     *
     * @param source comment-free source
     * @param helpers message-returning helper spellings
     * @return argument names in source order
     */
    @NotNull
    private static List<String> messageArguments(@NotNull final Source source, @NotNull final Set<String> helpers) {
        final Matcher type = TYPE_NAME.matcher(source.text());
        final String owner = type.find() ? type.group(1) : "";
        final Set<String> local = new HashSet<>(helpers);
        for (final String helper : helpers) {
            if (helper.startsWith("#" + owner + "#")) {
                local.add(helper.substring(owner.length() + 2));
            }
        }
        final List<String> names = new ArrayList<>();
        final Matcher argument = ARGUMENT.matcher(source.text());
        while (argument.find()) {
            final String expression = expression(source.text(), argument.end());
            boolean flagged = readsMessage(expression, local);
            for (final String name : tainted(source.text(), argument.start(), local)) {
                flagged |= Pattern.compile("(?<![\\w.])" + name + "\\b").matcher(expression).find();
            }
            if (flagged) {
                names.add(argument.group(1));
            }
        }
        return names;
    }

    /**
     * Returns the string locals of the enclosing member, before a position, that hold an exception message.
     *
     * <p>The member starts after the last closing brace at member indentation; a local holds a message when its value
     * reads one, calls a helper that returns one, or uses a local that already holds one.
     *
     * @param text comment-free source text
     * @param position index of the argument binding
     * @param helpers message-returning helper spellings
     * @return names of the tainted locals
     */
    @NotNull
    private static Set<String> tainted(@NotNull final String text, final int position,
                                       @NotNull final Set<String> helpers) {
        final Matcher member = MEMBER_END.matcher(text);
        int start = 0;
        while (member.find() && member.end() <= position) {
            start = member.end();
        }
        final Set<String> tainted = new HashSet<>();
        final Matcher assignment = STRING_ASSIGNMENT.matcher(text).region(start, position);
        while (assignment.find()) {
            boolean reads = readsMessage(assignment.group(2), helpers);
            for (final String name : tainted) {
                reads |= Pattern.compile("(?<![\\w.])" + name + "\\b").matcher(assignment.group(2)).find();
            }
            if (reads) {
                tainted.add(assignment.group(1));
            }
        }
        return tainted;
    }

    /**
     * Tells whether a piece of code reads an exception message or calls a helper that returns one.
     *
     * @param code code fragment
     * @param helpers helper call spellings; unqualified ones must not follow a dot
     * @return whether the fragment reads a message
     */
    private static boolean readsMessage(@NotNull final String code, @NotNull final Set<String> helpers) {
        if (code.contains(".getMessage()") || code.contains(".getLocalizedMessage()")) {
            return true;
        }
        for (final String helper : helpers) {
            if (helper.startsWith("#")) {
                continue;
            }
            final Pattern call = helper.contains(".")
                    ? Pattern.compile("\\b" + Pattern.quote(helper))
                    : Pattern.compile("(?<![\\w.])" + Pattern.quote(helper));
            if (call.matcher(code).find()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the argument expression from its start to the parenthesis that closes the binding.
     *
     * @param text source text
     * @param start first character after the comma that follows the argument name
     * @return the expression text
     */
    @NotNull
    private static String expression(@NotNull final String text, final int start) {
        int depth = 0;
        int index = start;
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (current == '"') {
                index = skipString(text, index);
                continue;
            }
            if (current == '(') {
                depth++;
            } else if (current == ')') {
                if (depth == 0) {
                    break;
                }
                depth--;
            }
            index++;
        }
        return text.substring(start, index);
    }

    /**
     * Returns a brace-delimited block.
     *
     * @param text source text
     * @param open index of the opening brace
     * @return the block text including its braces
     */
    @NotNull
    private static String block(@NotNull final String text, final int open) {
        int depth = 0;
        int index = open;
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (current == '"') {
                index = skipString(text, index);
                continue;
            }
            if (current == '{') {
                depth++;
            } else if (current == '}') {
                depth--;
                if (depth == 0) {
                    return text.substring(open, index + 1);
                }
            }
            index++;
        }
        return text.substring(open);
    }

    /**
     * Skips a string or text-block literal.
     *
     * @param text source text
     * @param quote index of the opening quote
     * @return index after the closing quote
     */
    private static int skipString(@NotNull final String text, final int quote) {
        if (text.startsWith("\"\"\"", quote)) {
            final int end = text.indexOf("\"\"\"", quote + 3);
            return end < 0 ? text.length() : end + 3;
        }
        int index = quote + 1;
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (current == '\\') {
                index += 2;
                continue;
            }
            if (current == '"') {
                return index + 1;
            }
            index++;
        }
        return index;
    }

    /**
     * Replaces comments with spaces so that examples in documentation are not swept.
     *
     * @param text source text
     * @return text without comments
     */
    @NotNull
    private static String withoutComments(@NotNull final String text) {
        final StringBuilder result = new StringBuilder(text.length());
        int index = 0;
        while (index < text.length()) {
            final char current = text.charAt(index);
            if (current == '"') {
                final int end = skipString(text, index);
                result.append(text, index, end);
                index = end;
            } else if (current == '\'' && index + 2 < text.length()) {
                final int end = text.charAt(index + 1) == '\\' ? text.indexOf('\'', index + 3) + 1 : index + 3;
                result.append(text, index, Math.max(end, index + 1));
                index = Math.max(end, index + 1);
            } else if (text.startsWith("//", index)) {
                final int end = text.indexOf('\n', index);
                index = end < 0 ? text.length() : end;
            } else if (text.startsWith("/*", index)) {
                final int end = text.indexOf("*/", index + 2);
                index = end < 0 ? text.length() : end + 2;
                result.append(' ');
            } else {
                result.append(current);
                index++;
            }
        }
        return result.toString();
    }

    /**
     * Reads one source as UTF-8.
     *
     * @param file source file
     * @return its text
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    private static String read(@NotNull final SourceFile file) {
        try {
            return Files.readString(file.path(), StandardCharsets.UTF_8);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * One comment-free production source.
     *
     * @param path repository-relative path
     * @param text source text without comments
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Source(@NotNull String path, @NotNull String text) {
    }
}

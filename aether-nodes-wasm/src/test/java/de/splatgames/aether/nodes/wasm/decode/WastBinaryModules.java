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

package de.splatgames.aether.nodes.wasm.decode;

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Extracts binary modules and their expected malformedness from committed specification scripts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WastBinaryModules {

    /**
     * Prevents construction of the fixture reader.
     */
    private WastBinaryModules() {
        throw new AssertionError("no instances");
    }

    /**
     * Wraps standard sections with the fixed WebAssembly 1 binary header.
     *
     * @param sections complete encoded sections
     * @return a fresh complete module
     */
    public static byte @NotNull [] module(@NotNull final byte @NotNull [] @NotNull ... sections) {
        return concat(bytes(0x00, 0x61, 0x73, 0x6D, 0x01, 0x00, 0x00, 0x00), concat(sections));
    }

    /**
     * Encodes one standard or custom section with a minimal size prefix.
     *
     * @param id the unsigned section id
     * @param payload exact section payload
     * @return a fresh encoded section
     */
    public static byte @NotNull [] section(final int id, @NotNull final byte @NotNull [] payload) {
        return concat(bytes(id), u32(payload.length), payload);
    }

    /**
     * Encodes one vector from already encoded entries.
     *
     * @param entries encoded vector entries
     * @return count followed by all entries
     */
    static byte @NotNull [] vector(@NotNull final byte @NotNull [] @NotNull ... entries) {
        return concat(u32(entries.length), concat(entries));
    }

    /**
     * Encodes a single empty-signature function with the supplied complete expression.
     *
     * @param expression instructions including the final {@code end}
     * @return a fresh complete module
     */
    public static byte @NotNull [] functionModule(@NotNull final byte @NotNull [] expression) {
        final byte[] type = section(1, bytes(0x01, 0x60, 0x00, 0x00));
        final byte[] function = section(3, bytes(0x01, 0x00));
        final byte[] body = concat(bytes(0x00), expression);
        final byte[] code = section(10, concat(bytes(0x01), u32(body.length), body));
        return module(type, function, code);
    }

    /**
     * Encodes one strict UTF-8 WebAssembly name.
     *
     * @param text the source text
     * @return a fresh length-prefixed UTF-8 name
     */
    public static byte @NotNull [] name(@NotNull final String text) {
        final byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        return concat(u32(bytes.length), bytes);
    }

    /**
     * Converts unsigned byte literals to an exact byte array.
     *
     * @param values values whose low eight bits are retained
     * @return a fresh byte array
     */
    public static byte @NotNull [] bytes(final int @NotNull ... values) {
        final byte[] result = new byte[values.length];
        for (int index = 0; index < values.length; index++) {
            result[index] = (byte) values[index];
        }
        return result;
    }

    /**
     * Concatenates exact byte fragments.
     *
     * @param fragments source fragments
     * @return a fresh concatenated array
     */
    public static byte @NotNull [] concat(@NotNull final byte @NotNull [] @NotNull ... fragments) {
        int size = 0;
        for (final byte[] fragment : fragments) {
            size = Math.addExact(size, fragment.length);
        }
        final byte[] result = new byte[size];
        int offset = 0;
        for (final byte[] fragment : fragments) {
            System.arraycopy(fragment, 0, result, offset, fragment.length);
            offset += fragment.length;
        }
        return result;
    }

    /**
     * Encodes one unsigned integer with minimal LEB128.
     *
     * @param value the raw unsigned bit pattern
     * @return a fresh minimal encoding
     */
    public static byte @NotNull [] u32(final long value) {
        final ByteArrayOutputStream output = new ByteArrayOutputStream(5);
        long remaining = value & 0xFFFF_FFFFL;
        do {
            int next = (int) (remaining & 0x7F);
            remaining >>>= 7;
            if (remaining != 0) {
                next |= 0x80;
            }
            output.write(next);
        } while (remaining != 0);
        return output.toByteArray();
    }

    /**
     * Encodes one unsigned 64-bit pattern with minimal LEB128.
     *
     * @param value the raw unsigned bit pattern
     * @return a fresh minimal encoding
     */
    static byte @NotNull [] u64(final long value) {
        final ByteArrayOutputStream output = new ByteArrayOutputStream(10);
        long remaining = value;
        do {
            int next = (int) (remaining & 0x7F);
            remaining >>>= 7;
            if (remaining != 0) {
                next |= 0x80;
            }
            output.write(next);
        } while (remaining != 0);
        return output.toByteArray();
    }

    /**
     * Encodes one signed value with minimal LEB128.
     *
     * @param value the signed value
     * @return a fresh minimal encoding
     */
    static byte @NotNull [] s64(final long value) {
        final ByteArrayOutputStream output = new ByteArrayOutputStream(10);
        long remaining = value;
        boolean more;
        do {
            int next = (int) (remaining & 0x7F);
            remaining >>= 7;
            final boolean sign = (next & 0x40) != 0;
            more = !(remaining == 0 && !sign || remaining == -1 && sign);
            if (more) {
                next |= 0x80;
            }
            output.write(next);
        } while (more);
        return output.toByteArray();
    }

    /**
     * Reads one fixture resource and extracts only binary module forms.
     *
     * @param resourceName the file name below the decoder {@code spec} resource directory
     * @return binary modules in source order
     * @throws IOException if the resource is absent or malformed as a test script
     */
    @NotNull
    static List<BinaryModule> read(@NotNull final String resourceName) throws IOException {
        final String resource = "/de/splatgames/aether/nodes/wasm/decode/spec/" + resourceName;
        try (final InputStream input = WastBinaryModules.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing specification fixture " + resource);
            }
            final String source = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            final List<Node> forms = new Parser(source).parse();
            final List<BinaryModule> modules = new ArrayList<>();
            for (final Node form : forms) {
                collect(form, modules);
            }
            return List.copyOf(modules);
        }
    }

    /**
     * Interprets one top-level command when it contains a binary module.
     *
     * @param form the parsed top-level form
     * @param modules the destination sequence
     * @throws IOException if a binary string has an unsupported shape
     */
    private static void collect(@NotNull final Node form, @NotNull final List<BinaryModule> modules)
            throws IOException {
        final List<Node> children = form.children();
        if (children == null || children.isEmpty()) {
            return;
        }
        final String command = children.getFirst().atom();
        if (command == null) {
            return;
        }
        if (command.equals("module")) {
            final byte[] bytes = binaryModule(form);
            if (bytes != null) {
                modules.add(new BinaryModule(bytes, false, form.line(), "module"));
            }
            return;
        }
        final boolean malformed;
        if (command.equals("assert_malformed")) {
            malformed = true;
        } else if (command.equals("assert_invalid")) {
            malformed = false;
        } else {
            return;
        }
        final Node module = findBinaryModule(form);
        if (module == null) {
            return;
        }
        final byte[] bytes = binaryModule(module);
        if (bytes == null) {
            throw new IOException("binary module disappeared at line " + module.line());
        }
        modules.add(new BinaryModule(bytes, malformed, module.line(), lastString(children)));
    }

    /**
     * Finds the first nested binary module without interpreting other script forms.
     *
     * @param node the subtree root
     * @return the binary module node, or {@code null}
     * @throws IOException if a claimed binary module has non-string fragments
     */
    @Nullable
    private static Node findBinaryModule(@NotNull final Node node) throws IOException {
        if (binaryModule(node) != null) {
            return node;
        }
        final List<Node> children = node.children();
        if (children == null) {
            return null;
        }
        for (final Node child : children) {
            final Node found = findBinaryModule(child);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Decodes concatenated strings after a supported {@code module ... binary} prefix.
     *
     * @param node the candidate list node
     * @return exact module bytes, or {@code null} when the node is not a binary module
     * @throws IOException if a binary module includes a non-string fragment
     */
    private static byte @Nullable [] binaryModule(@NotNull final Node node) throws IOException {
        final List<Node> children = node.children();
        if (children == null || children.size() < 3 || !"module".equals(children.getFirst().atom())) {
            return null;
        }
        int binary = 1;
        final String qualifier = children.get(binary).atom();
        if (qualifier != null && (qualifier.startsWith("$") || qualifier.equals("definition"))) {
            binary++;
        }
        if (binary >= children.size() || !"binary".equals(children.get(binary).atom())) {
            return null;
        }
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int index = binary + 1; index < children.size(); index++) {
            final byte[] fragment = children.get(index).stringBytes();
            if (fragment == null) {
                throw new IOException("non-string binary fragment at line " + children.get(index).line());
            }
            bytes.writeBytes(fragment);
        }
        return bytes.toByteArray();
    }

    /**
     * Returns the last string argument as fixture context.
     *
     * @param children the enclosing command children
     * @return decoded expected text, or an empty string
     */
    @NotNull
    private static String lastString(@NotNull final List<Node> children) {
        for (int index = children.size() - 1; index >= 0; index--) {
            final byte[] bytes = children.get(index).stringBytes();
            if (bytes != null) {
                return new String(bytes, StandardCharsets.UTF_8);
            }
        }
        return "";
    }

    /**
     * Holds one extracted binary and its specification verdict.
     *
     * @param bytes exact binary bytes
     * @param malformed whether binary decoding must fail
     * @param line one-based fixture line of the module form
     * @param expectedText specification assertion text for failure context
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record BinaryModule(byte @NotNull [] bytes, boolean malformed, int line, @NotNull String expectedText) {
    }

    /**
     * Represents one atom, string or list in the trusted committed script.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Node {

        /**
         * Atom text, when this node is an atom.
         */
        @Nullable
        private final String atom;

        /**
         * Decoded bytes, when this node is a string.
         */
        private final byte @Nullable [] stringBytes;

        /**
         * Child nodes, when this node is a list.
         */
        @Nullable
        private final List<Node> children;

        /**
         * One-based source line.
         */
        private final int line;

        /**
         * Creates one node of exactly one shape.
         *
         * @param atom atom text
         * @param stringBytes decoded string bytes
         * @param children list children
         * @param line one-based source line
         */
        private Node(@Nullable final String atom, @Nullable final byte @Nullable [] stringBytes,
                     @Nullable final List<Node> children, final int line) {
            this.atom = atom;
            this.stringBytes = stringBytes;
            this.children = children;
            this.line = line;
        }

        /**
         * Returns atom text, or {@code null}.
         *
         * @return atom text, or {@code null}
         */
        @Nullable
        String atom() {
            return this.atom;
        }

        /**
         * Returns decoded string bytes, or {@code null}.
         *
         * @return decoded string bytes, or {@code null}
         */
        byte @Nullable [] stringBytes() {
            return this.stringBytes;
        }

        /**
         * Returns list children, or {@code null}.
         *
         * @return list children, or {@code null}
         */
        @Nullable
        List<Node> children() {
            return this.children;
        }

        /**
         * Returns the one-based source line.
         *
         * @return the one-based source line
         */
        int line() {
            return this.line;
        }
    }

    /**
     * Parses the small S-expression surface needed by committed WAST fixtures.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Parser {

        /**
         * Complete fixture text.
         */
        @NotNull
        private final String source;

        /**
         * Current UTF-16 cursor.
         */
        private int offset;

        /**
         * Current one-based line.
         */
        private int line = 1;

        /**
         * Creates a parser over trusted UTF-8 fixture text.
         *
         * @param source the complete text
         */
        Parser(@NotNull final String source) {
            this.source = source;
        }

        /**
         * Parses every top-level form.
         *
         * @return forms in source order
         * @throws IOException if delimiters, comments or string escapes are malformed
         */
        @NotNull
        List<Node> parse() throws IOException {
            final List<Node> forms = new ArrayList<>();
            skipSpaceAndComments();
            while (this.offset < this.source.length()) {
                forms.add(value());
                skipSpaceAndComments();
            }
            return forms;
        }

        /**
         * Parses one atom, string or list.
         *
         * @return the parsed node
         * @throws IOException if the value is malformed
         */
        @NotNull
        private Node value() throws IOException {
            if (this.offset >= this.source.length()) {
                throw error("unexpected end of fixture");
            }
            final char lead = this.source.charAt(this.offset);
            if (lead == '(') {
                return list();
            }
            if (lead == '"') {
                return string();
            }
            if (lead == ')') {
                throw error("unexpected closing parenthesis");
            }
            return atom();
        }

        /**
         * Parses one parenthesized list.
         *
         * @return the list node
         * @throws IOException if the closing delimiter is absent
         */
        @NotNull
        private Node list() throws IOException {
            final int startLine = this.line;
            this.offset++;
            final List<Node> children = new ArrayList<>();
            skipSpaceAndComments();
            while (this.offset < this.source.length() && this.source.charAt(this.offset) != ')') {
                children.add(value());
                skipSpaceAndComments();
            }
            if (this.offset >= this.source.length()) {
                throw error("unterminated list opened on line " + startLine);
            }
            this.offset++;
            return new Node(null, null, List.copyOf(children), startLine);
        }

        /**
         * Parses one non-delimiter atom.
         *
         * @return the atom node
         */
        @NotNull
        private Node atom() {
            final int start = this.offset;
            final int startLine = this.line;
            while (this.offset < this.source.length()) {
                final char value = this.source.charAt(this.offset);
                if (Character.isWhitespace(value) || value == '(' || value == ')' || value == '"') {
                    break;
                }
                this.offset++;
            }
            return new Node(this.source.substring(start, this.offset), null, null, startLine);
        }

        /**
         * Parses one WAST string into its exact encoded byte sequence.
         *
         * @return the string node
         * @throws IOException if an escape or closing quote is malformed
         */
        @NotNull
        private Node string() throws IOException {
            final int startLine = this.line;
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            this.offset++;
            while (this.offset < this.source.length()) {
                final char value = this.source.charAt(this.offset++);
                if (value == '"') {
                    return new Node(null, bytes.toByteArray(), null, startLine);
                }
                if (value == '\n') {
                    this.line++;
                }
                if (value != '\\') {
                    appendCodePoint(bytes, value);
                    continue;
                }
                if (this.offset >= this.source.length()) {
                    throw error("unterminated string escape");
                }
                final char escape = this.source.charAt(this.offset++);
                if (isHex(escape) && this.offset < this.source.length() && isHex(this.source.charAt(this.offset))) {
                    final int decoded = Character.digit(escape, 16) * 16
                            + Character.digit(this.source.charAt(this.offset++), 16);
                    bytes.write(decoded);
                    continue;
                }
                switch (escape) {
                    case 'n' -> bytes.write('\n');
                    case 'r' -> bytes.write('\r');
                    case 't' -> bytes.write('\t');
                    case '\\' -> bytes.write('\\');
                    case '"' -> bytes.write('"');
                    case '\'' -> bytes.write('\'');
                    case 'u' -> unicodeEscape(bytes);
                    default -> throw error("unsupported string escape \\" + escape);
                }
            }
            throw error("unterminated string opened on line " + startLine);
        }

        /**
         * Parses a brace-delimited Unicode scalar escape and writes its UTF-8 bytes.
         *
         * @param bytes the destination buffer
         * @throws IOException if the escape is malformed
         */
        private void unicodeEscape(@NotNull final ByteArrayOutputStream bytes) throws IOException {
            if (this.offset >= this.source.length() || this.source.charAt(this.offset++) != '{') {
                throw error("Unicode escape lacks an opening brace");
            }
            final int start = this.offset;
            while (this.offset < this.source.length() && this.source.charAt(this.offset) != '}') {
                if (!isHex(this.source.charAt(this.offset))) {
                    throw error("Unicode escape contains a non-hexadecimal digit");
                }
                this.offset++;
            }
            if (start == this.offset || this.offset >= this.source.length()) {
                throw error("unterminated Unicode escape");
            }
            final int codePoint;
            try {
                codePoint = Integer.parseInt(this.source.substring(start, this.offset), 16);
            } catch (final NumberFormatException exception) {
                throw error("Unicode escape is outside the integer range", exception);
            }
            this.offset++;
            if (!Character.isValidCodePoint(codePoint) || Character.isSurrogate((char) codePoint)) {
                throw error("Unicode escape is not a scalar value");
            }
            appendCodePoint(bytes, codePoint);
        }

        /**
         * Skips whitespace, line comments and nested block comments.
         *
         * @throws IOException if a block comment is unterminated
         */
        private void skipSpaceAndComments() throws IOException {
            boolean advanced;
            do {
                advanced = false;
                while (this.offset < this.source.length()
                        && Character.isWhitespace(this.source.charAt(this.offset))) {
                    if (this.source.charAt(this.offset++) == '\n') {
                        this.line++;
                    }
                    advanced = true;
                }
                if (startsWith(";;")) {
                    advanced = true;
                    while (this.offset < this.source.length() && this.source.charAt(this.offset) != '\n') {
                        this.offset++;
                    }
                } else if (startsWith("(;")) {
                    advanced = true;
                    blockComment();
                }
            } while (advanced);
        }

        /**
         * Skips one possibly nested block comment.
         *
         * @throws IOException if the outer comment is unterminated
         */
        private void blockComment() throws IOException {
            int depth = 1;
            this.offset += 2;
            while (this.offset < this.source.length() && depth != 0) {
                if (startsWith("(;")) {
                    depth++;
                    this.offset += 2;
                } else if (startsWith(";)")) {
                    depth--;
                    this.offset += 2;
                } else if (this.source.charAt(this.offset++) == '\n') {
                    this.line++;
                }
            }
            if (depth != 0) {
                throw error("unterminated block comment");
            }
        }

        /**
         * Tests a token at the current cursor without advancing.
         *
         * @param text the token spelling
         * @return whether it starts at the cursor
         */
        private boolean startsWith(@NotNull final String text) {
            return this.source.startsWith(text, this.offset);
        }

        /**
         * Creates a line-qualified parse exception.
         *
         * @param detail the failure detail
         * @return the exception to throw
         */
        @NotNull
        private IOException error(@NotNull final String detail) {
            return new IOException("fixture line " + this.line + ": " + detail);
        }

        /**
         * Creates a line-qualified parse exception with a cause.
         *
         * @param detail the failure detail
         * @param cause the parsing cause
         * @return the exception to throw
         */
        @NotNull
        private IOException error(@NotNull final String detail, @NotNull final Throwable cause) {
            return new IOException("fixture line " + this.line + ": " + detail, cause);
        }

        /**
         * Appends one code point in explicit UTF-8.
         *
         * @param bytes the destination
         * @param codePoint the source code point
         */
        private static void appendCodePoint(@NotNull final ByteArrayOutputStream bytes, final int codePoint) {
            bytes.writeBytes(new String(Character.toChars(codePoint)).getBytes(StandardCharsets.UTF_8));
        }

        /**
         * Tests one hexadecimal digit.
         *
         * @param value the candidate character
         * @return whether it is an ASCII hexadecimal digit
         */
        private static boolean isHex(final char value) {
            return Character.digit(value, 16) >= 0;
        }
    }
}

final String source = "greeting = \"Hello,\\tworld\\q\\u0021\";";
final List<String> problems = new ArrayList<>();
final String decoded = Escapes.decode(source, 12, 33, EscapeSyntax.javaLike(),
        (start, end, problem) -> problems.add(problem + " at " + start + ".." + end));
if (!problems.equals(List.of("UNKNOWN_ESCAPE at 25..27"))) {
    throw new IllegalStateException("unexpected escape reports: " + problems);
}
// decoded is "Hello,<TAB>world\q!"; the malformed escape is preserved.
return decoded;

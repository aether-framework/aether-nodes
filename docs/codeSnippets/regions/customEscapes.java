final EscapeSyntax gitConfig = EscapeSyntax.none()
        .withSimple('"', '"')
        .withSimple('\\', '\\')
        .withSimple('n', '\n')
        .withSimple('t', '\t')
        .withSimple('b', '\b');
final String source = "path = \"C:\\\\tools\\x\"";
final List<String> problems = new ArrayList<>();
final String decoded = Escapes.decode(source, 8, 19, gitConfig,
        (start, end, problem) -> problems.add(problem + " at " + start + ".." + end));
if (!problems.equals(List.of("UNKNOWN_ESCAPE at 17..19"))) {
    throw new IllegalStateException("unexpected escape reports: " + problems);
}
// decoded is "C:\tools\x"; the unknown escape remains verbatim.
return decoded;

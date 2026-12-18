final SourceUnit unit = SourceUnit.standalone(
        SourceText.of("app.conf", "path = /usr/\\\n    local\nname = x\n"));
final Diagnostics diagnostics = Diagnostics.create();
final LogicalLineReader reader = LogicalLineReader.open(
        unit, Continuation.backslash(), LineLimits.defaults(), diagnostics);
final List<String> texts = new ArrayList<>();
while (true) {
    final LogicalLine line = reader.next();
    if (line == null) {
        break;
    }
    texts.add(line.text());
}
// texts -> ["path = /usr/    local", "name = x"]

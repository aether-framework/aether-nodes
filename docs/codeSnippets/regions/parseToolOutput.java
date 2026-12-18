final ParsedToolOutput output = DiagnosticParsers.gnuText().parse(stderr, null);
final List<String> lines = new ArrayList<>();
for (final ToolDiagnostic diagnostic : output.diagnostics()) {
    lines.add(diagnostic.severity() + " " + diagnostic.location() + " " + diagnostic.message());
}
return lines;

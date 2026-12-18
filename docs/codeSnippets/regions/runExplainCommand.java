final CodeRegistry registry = CodeRegistry.builder()
        .addAll(List.of(ParseCodes.values()))
        .build();
final Diagnostics diagnostics = Diagnostics.builder().build();
final StringBuilder out = new StringBuilder();
final int exit = ExplainCommand.run("an0203", registry, out, diagnostics);
final DiagnosticList reported = diagnostics.finish();
if (exit != 0 || !reported.isEmpty()) {
    return "explanation unavailable";
}
return out.toString();

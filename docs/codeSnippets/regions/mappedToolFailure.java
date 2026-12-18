final SourceMap sources = SourceMap.create();
final SourceUnit unit = sources.addRoot(SourceText.of(
        "guest.tiny", "let first = 1;\nlet answer = missing;\n"));
final PresumedNames.Builder names = PresumedNames.builder();
final String presumedName = names.register(unit);
final LocationMapper mapper = LocationMapper.of(names.build(), sources, null, null, null);
final Invocation invocation = Invocation.builder(tool)
        .arguments(presumedName)
        .generatedCode(true)
        .mapper(mapper)
        .build();
final ToolResult result = InvocationRunner.builder().build().run(invocation);
if (!(result instanceof ToolResult.Failed failed)) {
    throw new IllegalStateException("the fixture tool did not report a failure");
}
final StringBuilder rendered = new StringBuilder();
for (final Diagnostic diagnostic : failed.diagnostics()) {
    HumanRenderer.forTesting().render(diagnostic, sources, rendered);
}
return rendered.toString();

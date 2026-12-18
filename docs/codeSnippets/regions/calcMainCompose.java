@NotNull
static Outcome run(@NotNull final List<String> lines) {
    Objects.requireNonNull(lines, "lines");
    final SourceMap sources = SourceMap.create();
    final Diagnostics diagnostics = Calculator.CALC.newDiagnostics();
    final List<Long> values = new ArrayList<>();
    for (int index = 0; index < lines.size(); index++) {
        final String line = Objects.requireNonNull(lines.get(index), "lines[" + index + "]");
        final SourceUnit unit = sources.addRoot(
                SourceText.of("line-" + (index + 1) + ".calc", line));
        final ParseResult<Long> parsed = Calculator.CALC.parseValue(
                unit,
                diagnostics,
                Cancellation.NONE,
                Calculator.CalcParser::new,
                Calculator.CalcParser::expression);
        if (!parsed.hasErrors()) {
            final Long value = parsed.value();
            values.add(value == null ? 0L : value);
        }
    }
    final DiagnosticList list = diagnostics.finish();
    return new Outcome(values, Calculator.CALC.render(list, sources), list.hasErrors());
}

@NotNull
private static UnitResult<Void> compile(@NotNull final UnitContext<Void> context) {
    Objects.requireNonNull(context, "context");
    final String value = CalcInterpreter.evaluateToText(
            context.source(),
            context.diagnostics(),
            context.cancellation());
    if (value != null) {
        final OutputPath output = OutputPath.of(context.unitId()).withExtension(".txt");
        context.outputs().writeString(output, value + "\n");
        context.artifact(output, OutputKind.RESOURCE);
    }
    return UnitResult.none();
}

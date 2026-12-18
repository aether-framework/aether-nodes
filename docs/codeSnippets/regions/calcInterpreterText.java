@Nullable
public static String evaluateToText(@NotNull final SourceUnit unit,
                                    @NotNull final Diagnostics diagnostics,
                                    @NotNull final Cancellation cancellation) {
    Objects.requireNonNull(unit, "unit");
    Objects.requireNonNull(diagnostics, "diagnostics");
    Objects.requireNonNull(cancellation, "cancellation");
    final ParseResult<CalcTrees.Expr> parsed = Calculator.CALC.parseValue(
            unit,
            diagnostics,
            cancellation,
            CalcTrees.ExprParser::new,
            CalcTrees.ExprParser::expression);
    final CalcTrees.Expr value = parsed.value();
    if (parsed.hasErrors() || value == null) {
        return null;
    }
    final EvaluationResult<Long> result = evaluate(value, LIMITS);
    if (result instanceof final EvaluationResult.Completed<Long> completed) {
        return Long.toString(completed.value());
    }
    final Diagnostic diagnostic = Objects.requireNonNull(result.toDiagnostic());
    diagnostics.emit(diagnostic);
    return null;
}

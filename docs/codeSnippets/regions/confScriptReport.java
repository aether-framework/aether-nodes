public static boolean report(@NotNull final EvaluationResult<?> result,
                             @NotNull final Diagnostics diagnostics) {
    Objects.requireNonNull(result, "result");
    Objects.requireNonNull(diagnostics, "diagnostics");
    requireOpen(diagnostics);
    diagnostics.emitAll(result.notices().all());
    return switch (result) {
        case EvaluationResult.Completed<?> _ -> true;
        case EvaluationResult.Failed<?> failed when failed.failure() instanceof ScriptFailure scriptFailure -> {
            diagnostics.emit(scriptFailure.diagnostic);
            yield false;
        }
        case EvaluationResult.Aborted<?> _, EvaluationResult.Failed<?> _, EvaluationResult.Unresponsive<?> _ -> {
            final Diagnostic diagnostic = result.toDiagnostic();
            if (diagnostic != null) {
                diagnostics.emit(diagnostic);
            }
            yield false;
        }
    };
}

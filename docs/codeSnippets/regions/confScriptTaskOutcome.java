return switch (result) {
    case EvaluationResult.Completed<Map<String, Object>> completed ->
            ConfScripts.toJson(completed.value());
    case EvaluationResult.Aborted<Map<String, Object>> aborted -> {
        final AbortKind kind = aborted.abort().kind();
        if (kind != AbortKind.DEADLINE) {
            context.diagnostics().emit(aborted.abort().toDiagnostic());
        }
        final BudgetKind budgetKind = cooperativeBudgetKind(kind);
        if (budgetKind != null) {
            yield context.exceeded(budgetKind);
        }
        if (kind == AbortKind.DEADLINE) {
            throw deadlineExceeded(context.deadline());
        }
        if (kind == AbortKind.CANCELLED) {
            throw CancelledException.shared();
        }
        throw new IllegalStateException("missing cooperative budget mapping: " + kind);
    }
    case EvaluationResult.Failed<Map<String, Object>> failed -> {
        ConfScripts.report(failed, context.diagnostics());
        if (ConfScripts.isGuestError(failed.failure())) {
            yield context.fail();
        }
        throw new IllegalStateException("script evaluation failed", failed.failure());
    }
    case EvaluationResult.Unresponsive<Map<String, Object>> _ ->
            throw new IllegalStateException("caller-thread script evaluation became unresponsive");
};

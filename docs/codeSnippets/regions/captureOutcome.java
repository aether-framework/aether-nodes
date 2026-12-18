final Diagnostics diagnostics = Diagnostics.create();
final Budget budget = Budget.create(BudgetLimits.defaults());
final Outcome<String> outcome = Outcome.capture(diagnostics, () -> {
    budget.step();
    return "compiled";
});
return switch (outcome) {
    case Outcome.Success<String> success -> success.value();
    case Outcome.Failure<String> failure -> "failed: " + failure.diagnostics().size();
    case Outcome.Aborted<String> aborted -> "aborted: " + aborted.reason();
};

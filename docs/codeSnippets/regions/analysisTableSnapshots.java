final UnificationTable<String> table = UnificationTable.create();
final InferenceVar variable = table.newVar(0);
final String observed = table.probe(attempt -> {
    attempt.bind(variable, "probe");
    return attempt.value(variable);
});
final String committed = table.commitIfNonNull(attempt -> {
    attempt.bind(variable, "commit");
    return attempt.value(variable);
});
final String answer = observed + "/" + committed;

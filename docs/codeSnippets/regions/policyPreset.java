final DiagnosticPolicy policy = DiagnosticPolicy.COMMAND_LINE.toBuilder()
        .errorLimit(20)
        .warningsAsErrors(true)
        .level("unused", LintLevel.ALLOW)
        .build();
return policy.errorLimit() + ":" + policy.warningsAsErrors();

final Phase<String, String> validate = Phase.<String, String>of("validate", (context, input) -> {
    context.diagnostics().error("invalid but recoverable input");
    return input.trim();
}).withErrorPolicy(ErrorPolicy.CONTINUE);
final PipelineResult<Integer> result = Pipeline.start(validate)
        .then("measure", (context, input) -> input.length())
        .run("  value  ");
return result.status() + ":" + result.diagnostics().hasErrors();

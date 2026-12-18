final StringBuilder dumped = new StringBuilder();
final PipelineListener listener = new PipelineListener() { };
final RunOptions options = RunOptions.defaults()
        .withDiagnosticPolicy(DiagnosticPolicy.TESTING)
        .withDumpAfter("parse", dumped)
        .withListener(listener);
final Phase<String, String> parse = Phase.<String, String>of("parse", (context, input) -> input.trim())
        .withDumper((artifact, out) -> out.append(artifact));
Pipeline.start(parse).run(" source ", options);
return dumped.toString();

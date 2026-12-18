final DiagnosticCode code = ConfigCodes.INVALID_PORT;
final String markdown = code.space().explanation(code);
return markdown == null ? "no explanation" : markdown.lines().findFirst().orElse("");

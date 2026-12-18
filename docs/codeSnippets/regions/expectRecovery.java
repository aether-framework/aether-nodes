final ParseResult<String> result = Parsing.parse(
        tokens, parser -> parser, parser -> {
            parser.expect(kind(RecoveryKind.IDENT));
            parser.expect(kind(RecoveryKind.SEMI));
            return "declaration";
        });
final Diagnostic diagnostic = result.diagnostics().getFirst();
return result.status() + ": " + diagnostic.message().toPlainString();

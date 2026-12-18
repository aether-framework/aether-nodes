final FormatOptions options = FormatOptions.builder(LineConfigFormatter.commentKinds())
        .maxBlankLines(0)
        .errorPolicy(SyntaxErrorPolicy.SKIP_FILE)
        .verifyWith(LineConfigFormatter::reparse)
        .build();
final FormatResult result = Formatter.create(new LineConfigFormatter(), options)
        .format(LineConfigFormatter.reparse("= x\n"));
return result.problems().getFirst().code().id() + " changed=" + result.changed();

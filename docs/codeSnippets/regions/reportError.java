final Diagnostic diagnostic = Diagnostic.builder(Severity.ERROR, Message.text("expected a number"))
        .primary(span, "not a number")
        .help("write an integer literal")
        .build();
return diagnostic.toString();

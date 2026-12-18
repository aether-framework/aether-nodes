final Suggestion suggestion = Suggestion.of(
        Message.text("replace with an integer"),
        Applicability.MACHINE_APPLICABLE,
        List.of(TextEdit.replace(span, "80")));
return Diagnostic.error(span, "invalid port")
        .withSuggestions(List.of(suggestion))
        .toString();

final ConditionalKeywords keywords = ConditionalKeywords
        .of("if", "elseif", "else", "end")
        .withDefinedForms("ifdef", "ifndef", null, null);
return keywords.names().toString();

final String open = "$" + Character.toString(123);
final String close = Character.toString(125);
final SubstitutionSyntax syntax = SubstitutionSyntax.delimited(open, close)
        .withEscape("$" + open)
        .withArguments('[', ';', ']')
        .withQuotes("\"'");
return syntax;

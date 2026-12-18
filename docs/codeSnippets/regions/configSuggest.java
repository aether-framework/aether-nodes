final List<String> declared = List.of("host", "port", "timeout");
final String typo = NameSuggester.bestMatch("prot", declared);
final String caseOnly = NameSuggester.bestMatch("PORT", declared);
final String unrelated = NameSuggester.bestMatch("colour", declared);
// typo      -> port
// caseOnly  -> port
// unrelated -> null

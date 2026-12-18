final Var length = new Var(Name.of("length"), Ns.VALUE);
final Var left = new Var(Name.of("left"), Ns.VALUE);
final List<Var> ranked = NameSuggestions.rank(Name.of("lenght"), List.of(length, left));
return String.join(", ", ranked.stream().map(symbol -> symbol.name().text()).toList());

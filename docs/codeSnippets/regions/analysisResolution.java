final Var length = new Var(Name.of("length"), Ns.VALUE);
final Resolution<Var> resolution = new Resolution.NotFound<>(Name.of("lenght"), List.of(length));
return switch (resolution) {
    case Resolution.Found<Var>(final Var symbol) -> "found " + symbol.name();
    case Resolution.Overloaded<Var>(final List<Var> candidates) -> "overloaded " + candidates.size();
    case Resolution.Ambiguous<Var>(final List<Var> candidates) -> "ambiguous " + candidates.size();
    case Resolution.NotFound<Var>(final Name name, final List<Var> suggestions) -> suggestions.isEmpty()
            ? "cannot find " + name
            : "cannot find " + name + ", did you mean " + suggestions.getFirst().name();
    case Resolution.Inaccessible<Var>(final Var symbol, final String reason) ->
            "cannot access " + symbol.name() + ": " + reason;
};

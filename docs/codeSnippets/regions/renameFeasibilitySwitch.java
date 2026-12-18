final RenameFeasibility feasibility = navigator.renameFeasibility(List.of(output.span(3, 4)));
return switch (feasibility) {
    case RenameFeasibility.Allowed allowed -> allowed.edits().size() + " edits";
    case RenameFeasibility.Rejected rejected ->
            "cannot rename: " + rejected.reason() + " of " + rejected.macroName();
};

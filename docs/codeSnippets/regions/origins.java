return switch (unit.origin()) {
    case SourceOrigin.Root _ -> "root";
    case SourceOrigin.Included included -> "included at " + included.directive();
    case SourceOrigin.Expanded expanded -> "expansion of " + expanded.name();
    case SourceOrigin.Synthetic synthetic -> synthetic.description();
};

@NotNull
public RenameFeasibility renameFeasibility(@NotNull final Decl declaration) {
    return ExpansionNavigator.of(this.sources).renameFeasibility(this.occurrences(declaration));
}

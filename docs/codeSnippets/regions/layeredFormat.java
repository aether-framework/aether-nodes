@NotNull
static final LineFormat FORMAT = LineFormat.builder()
        .continuation(Continuation.backslash())
        .comments(CommentSyntax.lineComments("#"))
        .sections(SectionSyntax.brackets())
        .entries(EntrySyntax.delimiters("="))
        .build();

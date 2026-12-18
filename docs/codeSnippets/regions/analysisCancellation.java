try (AnalysisHost host = host()) {
    final VfsPath path = VfsPath.of("mem:///old.tiny");
    host.apply(WorkspaceChange.builder().setOverlay(path, "a", List.of()).build());
    final Analysis old = host.snapshot();
    final FileId file = old.fileId(path);
    host.apply(WorkspaceChange.builder().setOverlay(path, "b", List.of()).build());
    try {
        old.parse(file, Cancellation.NONE);
        return "not cancelled";
    } catch (final QueryCancelledException cancelled) {
        return switch (cancelled.reason()) {
            case NEW_REVISION -> "content modified";
            case REQUESTED -> "requested";
            case CLOSED -> "closed";
        };
    }
}

final LoadResult result = SourceLoader.strict().load(file);
final String summary = switch (result) {
    case LoadResult.Loaded loaded -> loaded.text().name() + ": "
            + loaded.text().length() + " characters";
    case LoadResult.Failed failed -> failed.problem().name() + ": " + failed.problem().detail();
};
return summary;

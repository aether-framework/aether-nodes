final byte[] bytes = {'a', (byte) 0xC3, 'b'};
final LoadResult result = SourceLoader.strict()
        .withMalformedInput(MalformedInputPolicy.REPLACE)
        .decode("memory", bytes);
final LoadResult.Loaded loaded = (LoadResult.Loaded) result;
// "a�b", true
return loaded.text().asString() + ", " + loaded.replacedMalformedInput();

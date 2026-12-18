final byte[] bytes = {'a', (byte) 0xC3, 'b'};
final LoadResult result = SourceLoader.strict().decode("memory", bytes);
final LoadProblem problem = ((LoadResult.Failed) result).problem();
// MALFORMED_INPUT at byte 1
return problem.kind() + " at byte " + problem.byteOffset();

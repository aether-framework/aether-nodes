final TokenInput slice = sampleBuffer().slice(1, 3);
final int tokensIncludingSyntheticEof = slice.size();
final String firstText = slice.text(0);
return List.of(tokensIncludingSyntheticEof, firstText, slice.isContiguous());

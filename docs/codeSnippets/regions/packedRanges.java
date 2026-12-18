final long[] packed = {
        TextRange.pack(7, 9),
        TextRange.pack(2, 5),
        TextRange.pack(2, 3)
};
Arrays.sort(packed);
// TextRange[start=2, end=3]
return TextRange.unpack(packed[0]);

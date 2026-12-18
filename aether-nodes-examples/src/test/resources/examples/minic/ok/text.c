#define STR(x) #x
#define CAT(a, b) a##b
#define F(fmt, ...) f(fmt __VA_OPT__(,) __VA_ARGS__)
int f(int a, int b, int c) { return a; }
int CAT(fo, o) = 1;
int text = STR(a  b);
int main() { return F(1) + F(1, 2, 3) + foo; }

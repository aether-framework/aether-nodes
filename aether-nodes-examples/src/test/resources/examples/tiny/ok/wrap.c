#include <stdio.h>
int64_t an_main(void);
int64_t an_main(void) {
    #line 1 "wrap.tiny"
    int64_t v0 = INT64_C(9223372036854775807);
    #line 1 "wrap.tiny"
    int64_t v1 = INT64_C(1);
    #line 1 "wrap.tiny"
    int64_t v2 = ((int64_t)((uint64_t)(v0) + (uint64_t)(v1)));
    #line 1 "wrap.tiny"
    return v2;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}

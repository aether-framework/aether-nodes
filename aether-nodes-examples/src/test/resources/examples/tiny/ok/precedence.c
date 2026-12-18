#include <stdio.h>
int64_t an_main(void);
int64_t an_main(void) {
    #line 1 "precedence.tiny"
    int64_t v0 = INT64_C(1);
    #line 1 "precedence.tiny"
    int64_t v1 = INT64_C(2);
    #line 1 "precedence.tiny"
    int64_t v2 = INT64_C(3);
    #line 1 "precedence.tiny"
    int64_t v3 = ((int64_t)((uint64_t)(v1) * (uint64_t)(v2)));
    #line 1 "precedence.tiny"
    int64_t v4 = ((int64_t)((uint64_t)(v0) + (uint64_t)(v3)));
    #line 1 "precedence.tiny"
    int64_t v5 = INT64_C(4);
    #line 1 "precedence.tiny"
    int64_t v6 = ((int64_t)((uint64_t)(v4) - (uint64_t)(v5)));
    #line 1 "precedence.tiny"
    return v6;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}

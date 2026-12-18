#include <stdio.h>
int64_t an_area(int64_t v0, int64_t v1);
int64_t an_main(void);
int64_t an_area(int64_t v0, int64_t v1) {
    #line 1 "area.tiny"
    int64_t v2 = ((int64_t)((uint64_t)(v0) * (uint64_t)(v1)));
    #line 1 "area.tiny"
    return v2;
}
int64_t an_main(void) {
    #line 2 "area.tiny"
    int64_t v0 = INT64_C(6);
    #line 2 "area.tiny"
    int64_t v1 = INT64_C(7);
    #line 2 "area.tiny"
    int64_t v2 = an_area(v0, v1);
    #line 2 "area.tiny"
    int64_t v3 = INT64_C(1);
    #line 2 "area.tiny"
    int64_t v4 = ((int64_t)((uint64_t)(v2) + (uint64_t)(v3)));
    #line 2 "area.tiny"
    int64_t v5 = INT64_C(1);
    #line 2 "area.tiny"
    int64_t v6 = ((int64_t)((uint64_t)(v4) - (uint64_t)(v5)));
    #line 2 "area.tiny"
    return v6;
}
int main(void) {
    printf("%lld\n", (long long) an_main());
    return 0;
}

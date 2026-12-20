#include "harfa_tuning.h"
#include "test_check.h"

static void test_natural_tuning(void)
{
    static const uint8_t expected[HARFA_STRING_COUNT] = {
        48, 50, 52, 53, 55, 57, 59, 60, 62, 64, 65, 67, 69, 71, 72};
    const harfa_config_state_t config = {0, {0}, 3};
    uint8_t i;

    for (i = 0; i < HARFA_STRING_COUNT; i++) {
        CHECK(harfa_effective_midi(&config, i) == expected[i]);
    }
}

static void test_lever_changes_only_its_step(void)
{
    harfa_config_state_t config = {0, {0}, 3};

    config.lever[5] = 1;
    CHECK(harfa_effective_midi(&config, 5) == 58);
    CHECK(harfa_effective_midi(&config, 12) == 70);
    CHECK(harfa_effective_midi(&config, 4) == 55);
    CHECK(harfa_effective_midi(&config, 6) == 59);

    config.lever[5] = -1;
    CHECK(harfa_effective_midi(&config, 5) == 56);
}

static void test_extremes(void)
{
    harfa_config_state_t config = {-1, {-1, 0, 0, 0, 0, 0, 0}, 3};

    CHECK(harfa_effective_midi(&config, 0) == 35);
    config.octave_shift = 1;
    config.lever[0] = 1;
    CHECK(harfa_effective_midi(&config, 14) == 85);
}

int main(void)
{
    test_natural_tuning();
    test_lever_changes_only_its_step();
    test_extremes();
    return report();
}

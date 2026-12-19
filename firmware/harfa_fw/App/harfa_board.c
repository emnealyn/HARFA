#include "harfa_board.h"

static const harfa_config_state_t config = {0, {0}, 2};
static const harfa_battery_state_t battery = {80, 3900, 0};

void harfa_board_get_config(harfa_config_state_t *out){
    *out = config;
}

void harfa_board_get_battery(harfa_battery_state_t *out){
    *out = battery;
}

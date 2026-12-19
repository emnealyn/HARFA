#ifndef HARFA_BOARD_H
#define HARFA_BOARD_H

#include "harfa_proto.h"

void harfa_board_get_config(harfa_config_state_t *out);
void harfa_board_get_battery(harfa_battery_state_t *out);

#endif

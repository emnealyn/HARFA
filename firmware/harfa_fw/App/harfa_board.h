#ifndef HARFA_BOARD_H
#define HARFA_BOARD_H

#include <stdint.h>

#include "harfa_proto.h"

#define HARFA_BOARD_BUTTON_COUNT 3u

void harfa_board_init(void);
void harfa_board_show_stack_error(void);
void harfa_board_on_button_irq(uint8_t button);

void harfa_board_get_config(harfa_config_state_t *out);
void harfa_board_get_battery(harfa_battery_state_t *out);
void harfa_board_set_leds(uint16_t mask, uint8_t mode);
void harfa_board_lesson_feedback(uint8_t result);

#endif

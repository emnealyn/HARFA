#include "harfa_board.h"

#include <stdbool.h>

#include "stm32wbxx_nucleo.h"

static const harfa_config_state_t config = {0, {0}, 2};
static const harfa_battery_state_t battery = {80, 3900, 0};

void harfa_board_get_config(harfa_config_state_t *out){
    *out = config;
}

void harfa_board_get_battery(harfa_battery_state_t *out){
    *out = battery;
}

static void set_led(Led_TypeDef led, bool on){
    if (on){
        BSP_LED_On(led);
    } else {
        BSP_LED_Off(led);
    }
}

void harfa_board_set_leds(uint16_t mask, uint8_t mode){
    (void)mode;
    set_led(LED1, (mask & (1u << 0)) != 0u);
    set_led(LED2, (mask & (1u << 1)) != 0u);
    set_led(LED3, (mask & (1u << 2)) != 0u);
}

void harfa_board_lesson_feedback(uint8_t result){
    (void)result;
}

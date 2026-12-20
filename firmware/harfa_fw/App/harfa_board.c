#include "harfa_board.h"

#include <stdbool.h>

#include "app_common.h"
#include "harfa_ble_port.h"
#include "hw_if.h"
#include "main.h"
#include "stm32_seq.h"
#include "stm32wbxx_nucleo.h"

#define TICK_PERIOD_US 250000u

typedef struct {
    volatile bool armed;
    volatile bool pressed;
    volatile uint16_t t_ms;
} button_t;

static const harfa_config_state_t config = {0, {0}, 3};
static const harfa_battery_state_t battery = {80, 3900, 0};
static const Button_TypeDef button_ids[HARFA_BOARD_BUTTON_COUNT] = {BUTTON_SW1, BUTTON_SW2, BUTTON_SW3};

static button_t buttons[HARFA_BOARD_BUTTON_COUNT];
static volatile bool tick_pending;
static uint16_t led_mask;
static uint8_t led_mode;
static bool blink_on;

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

static void show_leds(uint16_t mask){
    set_led(LED1, (mask & (1u << 0)) != 0u);
    set_led(LED2, (mask & (1u << 1)) != 0u);
    set_led(LED3, (mask & (1u << 2)) != 0u);
}

void harfa_board_set_leds(uint16_t mask, uint8_t mode){
    led_mask = mask;
    led_mode = mode;
    blink_on = true;
    show_leds(mask);
}

void harfa_board_show_stack_error(void){
    while (1){
        show_leds(0x7u);
        HAL_Delay(100);
        show_leds(0u);
        HAL_Delay(100);
    }
}

void harfa_board_lesson_feedback(uint8_t result){
    (void)result;
}

static void schedule_app(void){
    UTIL_SEQ_SetTask(1u << CFG_TASK_HARFA_APP_ID, CFG_SCH_PRIO_0);
}

static void on_timer(void){
    tick_pending = true;
    schedule_app();
}

void harfa_board_on_button_irq(uint8_t button){
    button_t *b = &buttons[button];

    if (!b->armed){
        return;
    }
    b->armed = false;
    b->t_ms = (uint16_t)HAL_GetTick();
    b->pressed = true;
    schedule_app();
}

static void send_pressed_buttons(void){
    uint8_t i;

    for (i = 0; i < HARFA_BOARD_BUTTON_COUNT; i++){
        if (buttons[i].pressed){
            buttons[i].pressed = false;
            harfa_port_string_played(i, buttons[i].t_ms);
        }
    }
}

static void rearm_released_buttons(void){
    uint8_t i;

    for (i = 0; i < HARFA_BOARD_BUTTON_COUNT; i++){
        if (!buttons[i].armed && BSP_PB_GetState(button_ids[i]) == GPIO_PIN_SET){
            buttons[i].armed = true;
        }
    }
}

static void blink_leds(void){
    if (led_mode == HARFA_LED_MODE_BLINK){
        blink_on = !blink_on;
        show_leds(blink_on ? led_mask : 0u);
    }
}

static void app_task(void){
    send_pressed_buttons();
    if (tick_pending){
        tick_pending = false;
        rearm_released_buttons();
        blink_leds();
        harfa_port_poll();
    }
}

void harfa_board_init(void){
    uint8_t timer_id;

    UTIL_SEQ_RegTask(1u << CFG_TASK_HARFA_APP_ID, UTIL_SEQ_RFU, app_task);
    if (HW_TS_Create(CFG_TIM_PROC_ID_ISR, &timer_id, hw_ts_Repeated, on_timer) != hw_ts_Successful){
        Error_Handler();
    }
    HW_TS_Start(timer_id, TICK_PERIOD_US / CFG_TS_TICK_VAL);
}

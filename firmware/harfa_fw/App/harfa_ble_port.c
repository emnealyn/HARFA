#include "harfa_ble_port.h"

#include "app_common.h"
#include "ble.h"
#include "custom_stm.h"
#include "harfa_board.h"
#include "harfa_device.h"
#include "harfa_link.h"
#include "harfa_session.h"
#include "stm32_seq.h"

static harfa_link_t link_state;
static harfa_session_t session;

static void schedule_tx(void){
    UTIL_SEQ_SetTask(1u << CFG_TASK_HARFA_TX_ID, CFG_SCH_PRIO_0);
}

static void tx_task(void){
    const harfa_link_frame_t *frame;

    while ((frame = harfa_link_peek(&link_state)) != NULL){
        tBleStatus ret = Custom_STM_App_Update_Char_Variable_Length(
            CUSTOM_STM_TX, (uint8_t *)frame->data, frame->len);

        if (ret == BLE_STATUS_INSUFFICIENT_RESOURCES){
            harfa_link_on_tx_busy(&link_state);
            return;
        }
        harfa_link_pop(&link_state);
        harfa_session_poll(&session, HAL_GetTick());
    }
}

void harfa_port_init(void){
    const harfa_session_config_t cfg = {
        .device_info = harfa_device_info(),
        .get_config = harfa_board_get_config,
        .get_battery = harfa_board_get_battery,
        .set_leds = harfa_board_set_leds,
        .lesson_feedback = harfa_board_lesson_feedback,
    };

    harfa_session_init(&session, &link_state, &cfg);
    UTIL_SEQ_RegTask(1u << CFG_TASK_HARFA_TX_ID, UTIL_SEQ_RFU, tx_task);
}

void harfa_port_on_connect(void){
    harfa_session_on_connect(&session);
}

void harfa_port_on_disconnect(void){
    harfa_session_on_disconnect(&session);
}

void harfa_port_on_cccd(bool enabled){
    harfa_link_on_cccd(&link_state, enabled);
    harfa_port_poll();
}

void harfa_port_on_rx_write(uint16_t conn_handle, uint16_t attr_handle, const uint8_t *data, uint8_t len){
    uint8_t att = harfa_session_on_rx(&session, data, len, HAL_GetTick());

    aci_gatt_write_resp(conn_handle, attr_handle, att != 0u ? 1u : 0u, att, 0, NULL);
    schedule_tx();
}

void harfa_port_on_tx_pool_available(void){
    harfa_link_on_tx_pool_available(&link_state);
    schedule_tx();
}

void harfa_port_string_played(uint8_t string_id, uint16_t t_ms){
    harfa_session_string_played(&session, string_id, t_ms);
    schedule_tx();
}

void harfa_port_hardware_error(void){
    harfa_session_hardware_error(&session);
    schedule_tx();
}

void harfa_port_config_changed(void){
    harfa_port_poll();
}

void harfa_port_battery_changed(void){
    harfa_port_poll();
}

void harfa_port_poll(void){
    harfa_session_poll(&session, HAL_GetTick());
    schedule_tx();
}

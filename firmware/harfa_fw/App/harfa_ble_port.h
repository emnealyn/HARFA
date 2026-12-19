#ifndef HARFA_BLE_PORT_H
#define HARFA_BLE_PORT_H

#include <stdbool.h>
#include <stdint.h>

void harfa_port_init(void);
void harfa_port_on_connect(void);
void harfa_port_on_disconnect(void);
void harfa_port_on_cccd(bool enabled);
void harfa_port_on_rx_write(uint16_t conn_handle, uint16_t attr_handle, const uint8_t *data, uint8_t len);
void harfa_port_on_tx_pool_available(void);

void harfa_port_string_played(uint8_t string_id, uint16_t t_ms);
void harfa_port_config_changed(void);
void harfa_port_battery_changed(void);
void harfa_port_hardware_error(void);
void harfa_port_poll(void);

#endif
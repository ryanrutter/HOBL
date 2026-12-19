# Copyright (c) Microsoft. All rights reserved.
# Licensed under the MIT license. See LICENSE file in the project root for full license information.

# Standby helpers for Aluminium (Android desktop) scenarios: wake the DUT and report the standby power calculated
# from the battery charge counter.

import logging
import os
import time
from utilities.open_source.aluminium_battery import average_power, battery_values


TOOL_JAR = os.path.join("utilities", "open_source", "AluminiumAgent", "Output", "AluminiumAgent.jar")
WAKE_CLASS = "com.microsoft.hobl.agent.WakeTool"


def _wake_dir(scenario):
    return scenario.dut_exec_path + "/al_standby_wake"


def schedule_wake(scenario, seconds):
    '''Sets a wakeup alarm on the DUT that presses the wake key after seconds.  Googlebooks disconnect Wi-Fi about 10
    minutes after the screen turns off, so the host can't reach the DUT to wake it after a longer standby; the alarm
    wakes it instead, as an alarm-clock app would, and Wi-Fi reconnects.  The helper is in the agent JAR, copied from
    the repo each time, so the running agent doesn't need to be updated.'''
    stop_wake(scenario)
    folder = _wake_dir(scenario)
    scenario._call(["mkdir", f"-p {folder}"], expected_exit_code="")
    scenario._upload(TOOL_JAR, folder, check_modified=False)
    scenario._call(["sh", f"-c \"CLASSPATH={folder}/AluminiumAgent.jar setsid nohup app_process / {WAKE_CLASS} "
                          f"{int(round(seconds))} {folder}/wake.log > /dev/null 2>&1 < /dev/null &\""])
    for _ in range(10):
        time.sleep(1)
        log = scenario._call(["cat", f"{folder}/wake.log"], expected_exit_code="", fail_on_exception=False, log_output=False) or ""
        if "Wake alarm set" in log:
            logging.info(f"Set a wakeup alarm on the DUT for {int(round(seconds))} seconds from now.")
            return
        if "ERROR" in log:
            break
    scenario.fail(f"Couldn't set the DUT's wakeup alarm: {log.strip() or 'no response from WakeTool'}")


def stop_wake(scenario):
    '''Cancels a pending wakeup alarm from schedule_wake() and removes the helper, logging what it did.'''
    folder = _wake_dir(scenario)
    log = scenario._call(["sh", f"-c \"cat {folder}/wake.log 2>/dev/null\""], expected_exit_code="",
                         fail_on_exception=False, log_output=False) or ""
    for line in log.strip().splitlines():
        logging.info(f"WakeTool: {line.split(' ', 1)[-1]}")
    scenario._call(["pkill", f"-f {WAKE_CLASS}"], expected_exit_code="", fail_on_exception=False)
    scenario._call(["rm", f"-rf {folder}"], expected_exit_code="", fail_on_exception=False)


def read_battery(scenario):
    '''Returns the battery_values() tuple, read just before standby or just after waking.'''
    return battery_values(scenario._call(["dumpsys", "battery"], log_output=False))


def wake(scenario, button_wake="", timeout=300):
    '''Wakes the DUT and unlocks it.  A network request wakes the DUT in connected standby; the wake key turns the
    screen on.  button_wake is an optional host command that presses the DUT's power button.'''
    if button_wake:
        scenario._host_call(button_wake)
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            scenario._call(["input", "keyevent KEYCODE_WAKEUP"], timeout=20)
            state = scenario._call(["sh", "-c \"dumpsys power | grep -m1 mWakefulness=\""], timeout=20)
            if "Awake" in state:
                logging.info("The DUT is awake.")
                # With a screen lock PIN, the DUT wakes to the lock screen.
                scenario._aluminium_unlock()
                return
        except Exception as e:
            logging.debug(f"DUT not reachable yet: {e}")
        time.sleep(10)
    scenario.fail(f"The DUT did not wake up within {timeout:.0f} seconds after standby.")


def write_power(result_dir, start, end, seconds):
    '''Writes standby_power.csv with the charge used and, on battery, the average current and power.'''
    current_ma, power_mw = average_power(start, end, seconds)
    logging.info(f"Standby: {seconds:.0f}s, {(start[0] - end[0]) / 1000.0:.0f} mAh, average {current_ma:.1f} mA, {power_mw:.0f} mW")
    with open(os.path.join(result_dir, "standby_power.csv"), "w") as f:
        f.write(f"standby_duration_s,{seconds:.0f}\n")
        f.write(f"standby_charge_used_mah,{(start[0] - end[0]) / 1000.0:.0f}\n")
        if not start[2] and not end[2]:
            f.write(f"standby_avg_current_ma,{current_ma:.2f}\n")
            f.write(f"standby_avg_power_mw,{power_mw:.1f}\n")

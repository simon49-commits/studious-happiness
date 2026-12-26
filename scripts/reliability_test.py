#!/usr/bin/env python3
"""Reliability test for Location Switcher, run from a computer over adb against an emulator or a phone.

It drives the real app from outside and asks Android's location service what other apps would receive.

    python3 scripts/reliability_test.py path/to/app-debug.apk --erase-app-data

It installs the app, ERASES its saved locations, turns Wi-Fi, mobile data and Location off and on, and restarts
the device several times. On a phone, remove the screen lock first or unlock it by hand after each restart.
Needs Python 3 and adb with exactly one device connected.
"""
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

PKG = "ca.locationswitcher.app"
A, B = (49.8951, -97.1384), (35.6812, 139.7671)
results = []


def adb(*args, check=False):
    r = subprocess.run(["adb", *args], capture_output=True, text=True, errors="replace", timeout=180)
    if check and r.returncode:
        raise RuntimeError(f"adb {' '.join(args)}: {r.stdout}{r.stderr}")
    return r.stdout


def sh(command):
    return adb("shell", command)


# --- What Android reports ---

def gps():
    """(lat, lon, age stamp in ms, is mock) for the GPS provider, or None when it has no location."""
    text = sh("dumpsys location")
    m = re.search(r"^\s*gps provider(?: \[mock\])?:(.*?)(?=^\s*\w+ provider(?: \[mock\])?:|\Z)", text, re.S | re.M)
    m = m and re.search(r"last location=Location\[gps (-?[\d.]+),(-?[\d.]+)(.*?)\]", m.group(1))
    if not m:
        return None
    et = re.search(r"et=\+?((?:\d+(?:ms|[dhms]))+)", m.group(3)).group(1)
    unit = {"d": 86_400_000, "h": 3_600_000, "m": 60_000, "s": 1000, "ms": 1}
    ms = sum(int(n) * unit[u] for n, u in re.findall(r"(\d+)(ms|[dhms])", et))
    return float(m.group(1)), float(m.group(2)), ms, "mock" in m.group(3)


def simulating(point):
    g = gps()
    return bool(g and g[3] and abs(g[0] - point[0]) < 1e-5 and abs(g[1] - point[1]) < 1e-5)


def expect_fresh(point, seconds=10):
    """New updates for this point must keep arriving, not just an old one left in place."""
    until(f"simulating {point}", lambda: simulating(point), 15)
    first = gps()[2]
    time.sleep(seconds)
    assert simulating(point), f"expected {point}, Android has {gps()}"
    moved = gps()[2] - first
    assert moved >= (seconds - 5) * 1000, f"updates stalled: only {moved} ms newer after {seconds} s"
    return f"updates still arriving after {seconds} s"


def expect_real():
    until("real GPS back", lambda: not (gps() and gps()[3]), 10)


def service():
    m = re.search(r"ServiceRecord\{(\w+) .*SimulationService", sh(f"dumpsys activity services {PKG}"))
    return m and m.group(1)


def pid():
    return sh(f"pidof {PKG}").strip()


def notifications():
    text = sh("dumpsys notification --noredact").split("Notification List:", 1)[-1]
    return "\n".join(r for r in text.split("NotificationRecord(") if f"pkg={PKG}" in r[:200])


def until(what, check, seconds=20):
    end = time.time() + seconds
    while time.time() < end:
        if check():
            return
        time.sleep(0.7)
    raise AssertionError(f"timed out waiting for: {what}. GPS: {gps()} service: {service()}")


# --- Using the screen ---

def screen():
    for _ in range(6):
        sh("rm -f /sdcard/ui.xml; uiautomator dump /sdcard/ui.xml")
        xml = sh("cat /sdcard/ui.xml")
        if xml.startswith("<?xml"):
            return ET.fromstring(xml)
        time.sleep(1)
    raise AssertionError("could not read the screen")


def find(text):
    for n in screen().iter("node"):
        if text in (n.get("text"), n.get("content-desc")):
            x0, y0, x1, y1 = map(int, re.findall(r"\d+", n.get("bounds")))
            if x1 > x0 and y1 > y0:
                return (x0 + x1) // 2, (y0 + y1) // 2
    return None


def tap(text, seconds=20):
    spot = None
    end = time.time() + seconds
    while not spot and time.time() < end:
        spot = find(text)
    assert spot, f'"{text}" is not on screen: ' + " | ".join(n.get("text") for n in screen().iter("node") if n.get("text"))
    sh(f"input tap {spot[0]} {spot[1]}")
    time.sleep(1.2)


def swipe_to(text):
    for _ in range(6):
        if find(text):
            return
        sh("input swipe 500 1500 500 900 300")
        time.sleep(0.8)


def open_app():
    sh(f"am start -W -n {PKG}/.MainActivity")
    time.sleep(1.5)


def shade(button):
    sh("cmd statusbar expand-notifications")
    time.sleep(1.5)
    try:
        tap(button, 12)
    finally:
        sh("cmd statusbar collapse")
        time.sleep(1)


def wake():
    sh("input keyevent 224; wm dismiss-keyguard")
    time.sleep(1)


def add(name, point):
    tap("Enter coordinates")
    for label, value in (("Name", name), ("Latitude", f"{point[0]}"), ("Longitude", f"{point[1]}")):
        tap(label)
        sh(f"input text '{value}'")
    tap("Save location")
    time.sleep(1)


def restart_device():
    sh("appops write-settings; sync")
    time.sleep(2)
    adb("reboot")
    time.sleep(15)
    adb("wait-for-device")
    end = time.time() + 170
    while sh("getprop sys.boot_completed").strip() != "1":
        assert time.time() < end, "device did not restart"
        time.sleep(2)
    time.sleep(12)
    sh("settings put global hide_error_dialogs 1")
    wake()


def step(name):
    def run(f):
        try:
            detail = f() or ""
            results.append((True, name))
            print(f"PASS  {name}  {detail}", flush=True)
        except Exception as e:  # Report it and carry on with the next check.
            results.append((False, name))
            print(f"FAIL  {name}: {type(e).__name__}: {e}", flush=True)
            sh("cmd statusbar collapse; cmd location set-location-enabled true; svc wifi enable; svc data enable")
            wake()
    return run


def main():
    if len(sys.argv) != 3 or sys.argv[2] != "--erase-app-data":
        sys.exit(__doc__)
    adb("install", "-r", "-t", sys.argv[1], check=True)
    sh(f"pm clear {PKG}; pm grant {PKG} android.permission.POST_NOTIFICATIONS")
    sh(f"appops set {PKG} android:mock_location allow; dumpsys deviceidle whitelist +{PKG}")  # What the user approves in setup.
    sh("cmd location set-location-enabled true")
    wake()
    open_app()
    add("TestA", A)
    add("TestB", B)
    tap("Settings")
    swipe_to("2 s")
    tap("2 s")
    tap("Home")
    tap("TestA")
    tap("Start simulating")

    @step("Start from the app")
    def _():
        assert "Simulating TestA" in notifications(), "no ongoing notification"
        return expect_fresh(A)

    @step("App minimized")
    def _():
        sh("input keyevent 3")
        return expect_fresh(A, 15)

    @step("Screen locked")
    def _():
        sh("input keyevent 223")
        time.sleep(2)
        assert not re.search(r"mWakefulness=Awake", sh("dumpsys power")), "screen is still on"
        return expect_fresh(A, 30)

    @step("Screen locked, deep sleep (Doze)")
    def _():
        sh("dumpsys battery unplug; input keyevent 223")
        try:
            out = sh("dumpsys deviceidle force-idle")
            assert "idle" in out.lower(), out
            return expect_fresh(A, 40) + ", Doze " + sh("dumpsys deviceidle get deep").strip()
        finally:
            sh("dumpsys deviceidle unforce; dumpsys battery reset")
            wake()

    @step("App closed from recent apps")
    def _():
        open_app()
        task = re.search(rf"taskId=(\d+): {re.escape(PKG)}", sh("am stack list"))
        sh(f"am stack remove {task.group(1)}")
        time.sleep(3)
        assert f": {PKG}" not in sh("am stack list"), "task is still there"
        assert service(), "service ended"
        return expect_fresh(A, 15)

    @step("Switch between saved locations without restarting the service")
    def _():
        before = service()
        open_app()
        tap("TestB")
        expect_fresh(B, 8)
        tap("TestA")
        expect_fresh(A, 8)
        tap("TestB")
        expect_fresh(B, 8)
        assert service() == before, "the service was restarted"
        return "same service throughout"

    @step("Pause and resume from the notification")
    def _():
        sh("input keyevent 3")
        shade("Pause")
        expect_real()
        assert "Paused: TestB" in notifications()
        shade("Resume")
        return expect_fresh(B)

    @step("Internet lost")
    def _():
        sh("svc wifi disable; svc data disable")
        time.sleep(5)
        try:
            assert " 0% packet loss" not in sh("ping -c 1 -W 2 8.8.8.8"), "still online"
            return expect_fresh(B, 12)
        finally:
            sh("svc wifi enable; svc data enable")

    @step("Location (GPS) switched off and on")
    def _():
        sh("cmd location set-location-enabled false")
        until("notice that Location is off", lambda: "Location is off on this phone" in notifications(), 15)
        sh("cmd location set-location-enabled true")
        return "said so, then " + expect_fresh(B)

    if "restarting" in adb("root") or "already running as root" in adb("root"):
        time.sleep(3)
        adb("wait-for-device")

        @step("Android kills the app's process")
        def _():
            old = pid()
            sh(f"kill -9 {old}")
            until("the app to come back", lambda: pid() not in ("", old) and service(), 60)
            return "continued by itself, " + expect_fresh(B)
    else:
        print("SKIP  Android kills the app's process (needs an emulator with root)")

    @step("Phone restarted: asks first, resumes only on tap")
    def _():
        restart_device()
        until("the resume question", lambda: "The phone restarted" in notifications(), 60)
        assert not service(), "started by itself"
        assert not (gps() and gps()[3]), "a mock location is active"
        shade("Resume")
        return expect_fresh(B) + " (last location restored)"

    @step("Mock location permission removed, then phone restarted")
    def _():
        sh(f"appops set {PKG} android:mock_location deny")
        until("told why it stopped", lambda: "no longer the mock location app" in notifications(), 15)
        assert not service(), "service is still there"
        open_app()
        assert find("Stopped by a problem"), "the app doesn't show it"
        sh(f"appops set {PKG} android:mock_location allow")
        open_app()
        tap("Start simulating")
        expect_fresh(B, 6)
        # Taken away while the phone is off: no Resume button, only a request to finish setup.
        sh("input keyevent 3")
        sh(f"am crash {PKG}")
        sh(f"appops set {PKG} android:mock_location deny")
        restart_device()
        until("a message", lambda: f"pkg={PKG}" in notifications(), 60)
        assert '"Resume"' not in notifications(), "offers Resume without permission"
        assert not service() and not (gps() and gps()[3]), "started without permission"
        return "stayed off and said why"

    sh(f"appops set {PKG} android:mock_location allow")  # Even if the step above failed.

    @step("Stopped by the user: stays off after closing the app and restarting")
    def _():
        open_app()
        tap("Resume" if find("Resume") else "Start simulating")
        expect_fresh(B, 6)
        sh("input keyevent 3")
        shade("Stop")
        expect_real()
        until("service gone", lambda: not service())
        restart_device()
        time.sleep(15)
        assert not service() and not (gps() and gps()[3]), "it came back"
        assert f"pkg={PKG}" not in notifications(), "it asked again after Stop"
        open_app()
        assert find("Off: apps see your real location"), "wrong status"
        assert find("TestB"), "last location was not kept"
        return "last location kept, simulation off"

    failed = [n for ok, n in results if not ok]
    print(f"\n{len(results) - len(failed)} of {len(results)} passed")
    sys.exit(1 if failed else 0)


if __name__ == "__main__":
    main()

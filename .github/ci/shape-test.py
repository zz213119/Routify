#!/usr/bin/env python3
"""What a device with a speed limit really gets.

The shaper scripts this applies are the app's own output: `LimitsScriptTest` writes them from `LimitsEnforcer` into
`mobile/build/shaper`, they are shipped in the build artifact, and here they are applied unchanged on the emulator's
network interface. A known amount of traffic is then sent through the shaped class and measured at the receiving end,
so the number below is what a limited device would actually see.

Three things are checked:
  * a class set to 500 kB/s delivers close to 500 kB/s, not much less;
  * the speed is held by queueing: the class drops nothing, only the queue in front of it may signal;
  * a device with no speed of its own keeps the whole line.

Run on the runner with the emulator up (`adb` available); exits non-zero when the shaper does not hold the speed.
"""
import atexit
import re
import socket
import subprocess
import sys
import time

DEV = "eth0"
HOST = "10.0.2.2"          # the emulator's gateway, which is this runner
BLOCK = 65536
COUNT = 80                 # 5 MiB
PORT = 9999
LIMIT = 500                # kB/s set on the class
TOLERANCE_LOW = 380        # a paced TCP flow lands a little under the class rate
TOLERANCE_HIGH = 650

report = []


def log(line):
    print(line, flush=True)
    report.append(line)


# The report also goes out as an annotation, which can be read without downloading the run's log.
atexit.register(lambda: print("::notice title=shaper::" + "%0A".join(
    line.replace("%", "%25").replace("\r", "").replace("\n", "%0A") for line in report), flush=True))


def adb(*args, timeout=180):
    return subprocess.run(["adb", *args], capture_output=True, text=True, timeout=timeout)


def shell(cmd, timeout=180):
    r = adb("shell", cmd, timeout=timeout)
    return (r.stdout or "") + (r.stderr or "")


def push(local, remote):
    r = adb("push", local, remote)
    if r.returncode != 0:
        log(f"could not push {local}: {r.stderr.strip()}")
        sys.exit(1)


def measure(label):
    """Sends COUNT blocks from the emulator and times how fast they arrive here."""
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", PORT))
    srv.listen(1)
    srv.settimeout(180)
    sender = subprocess.Popen(
        ["adb", "shell", f"dd if=/dev/zero bs={BLOCK} count={COUNT} 2>/dev/null | nc {HOST} {PORT}"],
        stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
    try:
        conn, _ = srv.accept()
    except socket.timeout:
        sender.kill()
        log(f"{label}: nothing arrived")
        sys.exit(1)
    conn.settimeout(90)
    start = time.time()
    received = 0
    try:
        while received < COUNT * BLOCK:
            chunk = conn.recv(1 << 16)
            if not chunk:
                break
            received += len(chunk)
    except socket.timeout:
        pass
    elapsed = time.time() - start
    conn.close()
    srv.close()
    try:
        sender.wait(timeout=60)
    except subprocess.TimeoutExpired:
        sender.kill()
    rate = received / 1024.0 / elapsed if elapsed > 0 else 0
    log(f"{label}: {received / 1048576.0:.2f} MiB in {elapsed:.2f} s = {rate:.0f} kB/s")
    return rate


def measure_incoming(label):
    """Sends COUNT blocks to the emulator, as a client uploading to the phone does, and times their arrival."""
    srv = socket.socket()
    srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    srv.bind(("0.0.0.0", PORT))
    srv.listen(1)
    srv.settimeout(180)
    receiver = subprocess.Popen(["adb", "shell", f"nc {HOST} {PORT} </dev/null | wc -c"],
                                stdout=subprocess.PIPE, text=True)
    try:
        conn, _ = srv.accept()
        start = time.time()
        conn.settimeout(180)
        conn.sendall(bytes(COUNT * BLOCK))
        conn.shutdown(socket.SHUT_WR)
        out, _ = receiver.communicate(timeout=180)
    except (socket.timeout, subprocess.TimeoutExpired):
        receiver.kill()
        log(f"{label}: nothing arrived")
        sys.exit(1)
    elapsed = time.time() - start
    conn.close()
    srv.close()
    received = int(out.strip() or 0)
    rate = received / 1024.0 / elapsed if elapsed > 0 else 0
    log(f"{label}: {received / 1048576.0:.2f} MiB in {elapsed:.2f} s = {rate:.0f} kB/s")
    return rate


def class_stats(dev):
    """(classid, dropped) for every class, plus the dropped count of every queue under them."""
    text = shell(f"/system/bin/tc -s class show dev {dev}")
    classes = {}
    current = None
    for line in text.splitlines():
        found = re.search(r"class htb (\S+)", line)
        if found:
            current = found.group(1)
            classes.setdefault(current, 0)
        dropped = re.search(r"\(dropped (\d+)", line)
        if dropped and current:
            classes[current] += int(dropped.group(1))
    queues = 0
    for line in shell(f"/system/bin/tc -s qdisc show dev {dev}").splitlines():
        dropped = re.search(r"\(dropped (\d+)", line)
        if dropped:
            queues += int(dropped.group(1))
    return classes, queues


def check(what, value, low, high):
    ok = low <= value <= high
    log(f"{what}: {'ok' if ok else 'WRONG'} ({value:.0f} kB/s, expected {low}-{high})")
    return ok


def device():
    """The interface the emulator really sends by: recent images use wlan0, not eth0. Waits for the network, which
    comes up some time after the boot is reported complete."""
    shell("svc wifi enable")
    for _ in range(90):
        found = re.search(r"\bdev (\S+)", shell("ip route get 10.0.2.2 2>/dev/null"))
        if found:
            return found.group(1)
        time.sleep(2)
    log("the emulator's network never came up")
    log(shell("ip -4 -o addr; ip rule").strip())
    sys.exit(1)


def main():
    adb("root")
    adb("wait-for-device")
    time.sleep(3)
    whoami = shell("id -u").strip()
    log(f"shell uid {whoami}")
    if whoami != "0":
        log("no root on this emulator; the shaper cannot be measured")
        sys.exit(1)
    version = shell("/system/bin/tc -V").strip() or "(no tc)"
    log(f"tc: {version}")
    global DEV
    DEV = device()
    log(f"the emulator sends by {DEV}")
    # The scripts are the app's own output; only the interface name is the emulator's rather than a phone's.
    for name in ("down", "up"):
        script = open(f"out/shaper/{name}.sh").read().replace("'eth0'", f"'{DEV}'")
        open(f"/tmp/shaper-{name}.sh", "w").write(script)
        push(f"/tmp/shaper-{name}.sh", f"/data/local/tmp/shaper-{name}.sh")

    # 1. nothing shaped: the whole line, which is what an unlimited device keeps.
    shell(f"/system/bin/tc qdisc del dev {DEV} root 2>/dev/null")
    baseline = measure("no shaper")

    # 2. download: what the client receives, queued on the interface the client is on.
    shell("sh /data/local/tmp/shaper-down.sh")
    classes = shell(f"/system/bin/tc class show dev {DEV}")
    log(classes.strip())
    log(shell(f"/system/bin/tc filter show dev {DEV}").strip())
    if "7a01:16" not in classes:
        log("the download class was not installed")
        sys.exit(1)
    down = measure("download limited to 500 kB/s")
    down_classes, down_queues = class_stats(DEV)
    log(f"download classes: {down_classes}, queues: {down_queues} dropped")

    # 3. upload: what a client sends, taken where it comes in and queued on the IFB device.
    shell(f"/system/bin/tc qdisc del dev {DEV} root 2>/dev/null")
    incoming = measure_incoming("incoming, no shaper")
    ifb = shell("/system/bin/ip link add probe_ifb type ifb && /system/bin/ip link del probe_ifb && echo HAS_IFB")
    has_ifb = "HAS_IFB" in ifb
    log(f"kernel {shell('uname -r').strip()}, IFB {'available' if has_ifb else 'missing: ' + ifb.strip()}")
    # A rule bound to the real interface: redirected packets must still match it, as Xray's interception needs.
    rule = f"PREROUTING -i {DEV} -s {HOST} -p tcp"
    log(shell("sh /data/local/tmp/shaper-up.sh; echo script exit $?").strip())
    shell(f"iptables -t mangle -I {rule}")
    classes = shell("/system/bin/tc class show dev routify_ifb")
    log(classes.strip())
    log(shell(f"/system/bin/tc filter show dev {DEV} ingress").strip())
    if has_ifb:
        if "7a02:16" not in classes:
            log("the upload class was not installed")
            sys.exit(1)
        up = measure_incoming("upload limited to 500 kB/s")
        up_classes, up_queues = class_stats("routify_ifb")
        log(f"upload classes: {up_classes}, queues: {up_queues} dropped")
    else:
        # Without the IFB driver nothing may be redirected, or the client's upload would be dropped.
        up = None
        measure_incoming("upload on a kernel without IFB")
    counted = 0
    for line in shell("iptables -t mangle -nvxL PREROUTING").splitlines():
        fields = line.split()
        if HOST in fields and DEV in fields:
            counted += int(fields[1])
    log(f"bytes iptables saw on {DEV} from the client: {counted}")
    shell(f"iptables -t mangle -D {rule}")
    shell(f"/system/bin/tc filter del dev {DEV} ingress pref 1; /system/bin/ip link del routify_ifb")

    ok = True
    ok &= check("download", down, TOLERANCE_LOW, TOLERANCE_HIGH)
    if up is None:
        log("upload: NOT MEASURED, this kernel has no IFB")
    else:
        ok &= check("upload", up, TOLERANCE_LOW, TOLERANCE_HIGH)
    ok &= counted >= COUNT * BLOCK
    # The emulator's own link varies between runs (1.4 to 5 MB/s), so the comparison is against the shaped rate:
    # an unlimited device must get well over what a limited one gets, not some fixed number.
    unlimited_ok = baseline > 2.5 * LIMIT and baseline > 2.5 * max(down, up or 0)
    log(f"an unlimited device keeps the line: {'ok' if unlimited_ok else 'WRONG'} ({baseline:.0f} kB/s)")
    ok &= unlimited_ok
    ok &= incoming > 2.5 * LIMIT
    log(f"incoming without a limit: {incoming:.0f} kB/s")
    # The class itself must not throw anything away: a limited device retransmitting is what the queueing replaced.
    measured = [("download", down_classes)] + ([("upload", up_classes)] if up is not None else [])
    for name, classes in measured:
        dropped = classes.get("7a01:16" if name == "download" else "7a02:16", 0)
        held = dropped == 0
        log(f"the {name} class dropped {dropped} packets: {'ok' if held else 'WRONG'}")
        ok &= held

    with open("report-shape.txt", "w") as f:
        f.write("\n".join(report) + "\n")
    if not ok:
        log("the shaper did not hold the speed")
        sys.exit(1)


if __name__ == "__main__":
    main()

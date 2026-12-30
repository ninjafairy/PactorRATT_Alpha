"""Puts a PTC-IIe into Packet, or back into Pactor, as another program would. PactorRATT itself refuses PR.

  python ptc2e_packet.py COM13 PR    Packet. The modem's Packet lamp should light (manual, 10.4.13)
  python ptc2e_packet.py COM13 PT    Pactor again (10.4.15)

It has one signal processor and does one of the two at a time. It isn't known whether it still takes a Pactor call after PR,
and PactorRATT's driver doesn't look. liveTests.ps1 -Setup ptc finds out. Transmits nothing, and changes no setting.
"""
import sys

import serial

from ptc2_probe import Link, Probe, recorder


def main():
    if len(sys.argv) != 3 or sys.argv[2] not in ("PR", "PT"):
        raise SystemExit(__doc__)
    log = recorder("target/teststation/ptc2e-packet.log")

    def say(line):
        log("--", line)
    with serial.Serial(sys.argv[1], 9600, timeout=0.5) as port:
        probe = Probe(Link(port, log), say)
        probe.enter()
        try:
            probe.find_channel()
            print(f"{sys.argv[2]}: the PTC-IIe says {probe.ask(sys.argv[2])!r}")
        finally:
            probe.leave()


if __name__ == "__main__":
    sys.exit(main())

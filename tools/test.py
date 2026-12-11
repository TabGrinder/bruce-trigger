#!/usr/bin/env python3
"""Run deterministic USB, menu-control and renderer tests on JDK 17."""
from pathlib import Path
import re
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/tabgrinder/brucetrigger"
tests = root / "tests"
production = """
CardFiles PocketDocument ThemeRecord CommandPolicy ConsoleBuffer DisplayText FirmwareCompatibility FirmwareMemoryLog
FrameDecoder FrameValidator LcdRaster MirrorSampling MirrorViewport NativeMirrorStream
NativePowerDialog NativeText PacedUsbWriter RotaryGesture SelectedTransportListener
StockGlyphs TransportListener UsbController UsbDiagnostics UsbMirrorBridge UsbProfile
UsbSerialSession WindowBudget
""".split()

with tempfile.TemporaryDirectory() as classes:
    sources = [src / (name + ".java") for name in production] + sorted(tests.rglob("*.java"))
    subprocess.run(["javac", "--release", "8", "-d", classes, *map(str, sources)], check=True)
    runs = 0
    for path in sorted(tests.rglob("*.java")):
        source = path.read_text(encoding="utf-8")
        if not re.search(r"public static void main\s*\(", source):
            continue
        package = re.search(r"^package ([\w.]+);", source, re.MULTILINE)
        name = (package[1] + "." if package else "") + path.stem
        args = [str(tests / "fixtures/lcd-raster.csv")] if path.stem == "LcdRasterTest" else []
        subprocess.run(["java", "-cp", classes, name, *args], cwd=root, check=True)
        runs += 1
    print(f"Passed {runs} host test programs.")

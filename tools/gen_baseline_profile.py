#!/usr/bin/env python3
"""
Baseline Profile üretici.

R8 sınıf/metot adlarını kısalttığı için joker (**) kurallar son APK'da eşleşmiyor. Bu betik,
küçültülmemiş debug APK'daki sınıfları okuyup sıcak yollar için açık kurallar yazar; R8 bunları
derlemede yeni adlara kendisi çevirir.

Kullanım:  ./gradlew assembleDebug && python3 tools/gen_baseline_profile.py
"""
import glob
import os
import re
import subprocess
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
APK = os.path.join(ROOT, "app/build/outputs/apk/debug/app-debug.apk")
OUT = os.path.join(ROOT, "app/src/main/baseline-prof.txt")
DEXDUMP = sorted(glob.glob(os.path.expanduser("~/android-sdk/build-tools/*/dexdump")) +
                 glob.glob(os.path.join(os.environ.get("ANDROID_HOME", "/nonexistent"), "build-tools/*/dexdump")))[-1]

# Açılış, akış kaydırma, video başlatma ve ağ yolları
PACKAGES = [
    "Lcom/mesflit/reelix/",
    "Landroidx/media3/exoplayer/",
    "Landroidx/media3/common/",
    "Landroidx/media3/datasource/",
    "Landroidx/media3/extractor/mp4/",
    "Landroidx/media3/ui/",
    "Lokhttp3/",
    "Lokio/",
    "Lcoil/",
    "Lkotlinx/serialization/json/",
    "Lkotlinx/coroutines/",
]
# Sadece yükleme ekranında kullanılanlar açılış profiline girmesin
SKIP = ["Landroidx/media3/exoplayer/dash/", "Landroidx/media3/exoplayer/hls/", "Landroidx/media3/exoplayer/smoothstreaming/",
        "Landroidx/media3/exoplayer/offline/", "Landroidx/media3/exoplayer/drm/", "Landroidx/media3/exoplayer/source/ads/",
        "Landroidx/media3/exoplayer/scheduler/", "Landroidx/media3/exoplayer/text/", "Landroidx/media3/exoplayer/metadata/",
        "Landroidx/media3/exoplayer/image/", "Landroidx/media3/exoplayer/video/spherical/", "Landroidx/media3/exoplayer/dash",
        "Landroidx/media3/common/text/", "Landroidx/media3/common/util/GlUtil", "Landroidx/media3/common/audio/",
        "Lkotlinx/coroutines/channels/", "Lkotlinx/coroutines/selects/", "Lkotlinx/coroutines/debug/",
        "Lcom/mesflit/reelix/data/VideoEditor", "Lcom/mesflit/reelix/ui/UploadScreen"]


def main():
    if not os.path.exists(APK):
        sys.exit("Önce: ./gradlew assembleDebug")
    tmp = "/tmp/reelix-dex"
    os.makedirs(tmp, exist_ok=True)
    subprocess.run(["unzip", "-o", "-q", APK, "classes*.dex", "-d", tmp], check=True)
    classes, methods = set(), []
    cls = None
    name = None
    for dex in sorted(glob.glob(os.path.join(tmp, "classes*.dex"))):
        out = subprocess.run([DEXDUMP, dex], capture_output=True, text=True, errors="replace").stdout
        for line in out.splitlines():
            m = re.match(r"\s+Class descriptor\s+: '(L[^']+;)'", line)
            if m:
                cls = m.group(1)
                ok = any(cls.startswith(p) for p in PACKAGES) and not any(cls.startswith(s) for s in SKIP)
                if not ok:
                    cls = None
                else:
                    classes.add(cls)
                continue
            if cls is None:
                continue
            m = re.match(r"\s+name\s+: '([^']+)'", line)
            if m:
                name = m.group(1)
                continue
            m = re.match(r"\s+type\s+: '(\([^']*)'", line)
            if m and name:
                methods.append(f"HSP{cls}->{name}{m.group(1)}")
                name = None
    with open(OUT, "w") as f:
        f.write("# Üretildi: tools/gen_baseline_profile.py — elle düzenlemeyin\n")
        f.write("\n".join(sorted(classes)) + "\n")
        f.write("\n".join(sorted(set(methods))) + "\n")
    print(f"{len(classes)} sınıf, {len(set(methods))} metot -> {OUT}")


if __name__ == "__main__":
    main()

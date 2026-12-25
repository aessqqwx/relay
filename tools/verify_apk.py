"""Check both the APK envelope and all embedded native libraries."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
from zipfile import ZipFile

apk = Path(sys.argv[1])
full = '--live-only' not in sys.argv
sdk = Path(os.environ["ANDROID_HOME"])
tools = sdk / 'build-tools/35.0.0'
llvm = sdk / 'ndk/28.0.13004108/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-readelf'
subprocess.run([tools / 'apksigner', 'verify', '--verbose', apk], check=True)
subprocess.run([tools / 'zipalign', '-c', '-P', '16', '4', apk], check=True)
with ZipFile(apk) as source, tempfile.TemporaryDirectory() as work:
    assert source.testzip() is None
    libraries = [item for item in source.namelist() if item.endswith('.so')]
    assert 'lib/arm64-v8a/librelay_engine.so' in libraries
    assert ('lib/arm64-v8a/librelay_speech.so' in libraries) == full
    model = 'assets/ggml-base-q5_1.bin'
    assert (model in source.namelist()) == full
    if full:
        assert source.getinfo(model).compress_type == 0
        assert source.getinfo(model).file_size > 50_000_000
    for name in libraries:
        assert name.startswith('lib/arm64-v8a/')
        path = source.extract(name, work)
        report = subprocess.check_output([llvm, '-lW', '-h', '-d', path], text=True)
        assert 'AArch64' in report
        loads = [line.split()[-1] for line in report.splitlines() if line.strip().startswith('LOAD ')]
        assert loads and all(int(alignment, 16) >= 16384 for alignment in loads), (name, loads)
        assert 'libwhisper.so' not in report and 'libggml' not in report
        print(name, loads)
print('Verified', apk)

"""Build the optional offline recognizer. All downloads are checked before use."""
from hashlib import sha256
from pathlib import Path
import shutil
import subprocess
import sys

sdk, work, output, assets = map(Path, sys.argv[1:])
root = Path(__file__).resolve().parent
cache = work.parent / 'downloads'
cache.mkdir(parents=True, exist_ok=True)
output.mkdir(parents=True, exist_ok=True)


def fetch(name, url, expected):
    target = cache / name
    if not target.exists():
        temp = target.with_suffix('.partial')
        subprocess.run(['curl', '--fail', '--location', '--retry', '3', '--silent',
                        '--show-error', url, '-o', temp], check=True)
        temp.replace(target)
    if sha256(target.read_bytes()).hexdigest() != expected:
        raise ValueError(f'Checksum failed for {target}')
    return target


archive = fetch('whisper.tar.gz',
    'https://codeload.github.com/ggml-org/whisper.cpp/tar.gz/refs/tags/v1.7.6',
    '166140e9a6d8a36f787a2bd77f8f44dd64874f12dd8359ff7c1f4f9acb86202e')
model = fetch('ggml-base-q5_1.bin',
    'https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-base-q5_1.bin',
    '422f1ae452ade6f30a004d7e5c6a43195e4433bc370bf23fac9cc591f01a8898')
work.mkdir(parents=True, exist_ok=True)
source = work / 'whisper.cpp-1.7.6'
if not (source / '.ready').exists():
    subprocess.run(['tar', 'xzf', archive, '-C', work], check=True)
    (source / '.ready').touch()
cmake = sdk / 'cmake/3.22.1/bin/cmake'
ndk = sdk / 'ndk/28.0.13004108'
build = work / 'build'
subprocess.run([cmake, '-S', root, '-B', build, '-G', 'Ninja',
                f'-DCMAKE_MAKE_PROGRAM={cmake.parent}/ninja',
                f'-DWHISPER_SOURCE={source}', '-DANDROID_ABI=arm64-v8a',
                f'-DCMAKE_TOOLCHAIN_FILE={ndk}/build/cmake/android.toolchain.cmake',
                '-DANDROID_PLATFORM=android-31', '-DANDROID_STL=c++_static',
                '-DCMAKE_BUILD_TYPE=Release'], check=True)
subprocess.run([cmake, '--build', build, '--target', 'relay_speech', '-j2'], check=True)
shutil.copyfile(build / 'librelay_speech.so', output / 'librelay_speech.so')
assets.mkdir(parents=True, exist_ok=True)
shutil.copyfile(model, assets / model.name)
shutil.copyfile(source / 'LICENSE', assets / 'whisper.cpp-LICENSE.txt')
shutil.copyfile(root / 'Whisper-LICENSE.txt', assets / 'Whisper-LICENSE.txt')

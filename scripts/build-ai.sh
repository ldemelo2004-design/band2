#!/usr/bin/env bash
set -euo pipefail
SDK="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
echo "ANDROID_HOME=$SDK" >> "$GITHUB_ENV"
MANAGER="$(find "$SDK/cmdline-tools" -name sdkmanager -type f | sort -V | tail -n 1)"
if [ ! -f "$SDK/platforms/android-35/android.jar" ] || [ ! -x "$SDK/build-tools/35.0.0/apksigner" ]; then
  "$MANAGER" --sdk_root="$SDK" "platforms;android-35" "build-tools;35.0.0"
fi
NDK="$(find "$SDK/ndk" -name android.toolchain.cmake -print 2>/dev/null | sort -V | tail -1 | sed 's@/build/cmake/android.toolchain.cmake@@' || true)"
if [ -z "$NDK" ]; then
  "$MANAGER" --sdk_root="$SDK" "ndk;27.2.12479018"
  NDK="$SDK/ndk/27.2.12479018"
fi
git clone --depth 1 --branch b9354 https://github.com/ggml-org/llama.cpp.git "$RUNNER_TEMP/band2-llama"
SRC="$RUNNER_TEMP/band2-llama"
ABI="${BAND2_ABI:-arm64-v8a}"
cmake -S app/src/main/cpp -B "$SRC/build" -G Ninja -DLLAMA_SOURCE="$SRC" \
  -DCMAKE_BUILD_TYPE=Release -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static \
  -DBUILD_SHARED_LIBS=OFF -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_CPU_ARM_ARCH=armv8-a \
  -DLLAMA_OPENSSL=OFF -DLLAMA_CURL=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_EXAMPLES=OFF -DLLAMA_BUILD_TOOLS=OFF
cmake --build "$SRC/build" --target band2_llama -j 2
mkdir -p app/src/main/jniLibs/$ABI app/src/main/assets/licenses
cp "$SRC/build/libband2_llama.so" app/src/main/jniLibs/$ABI/libband2_llama.so
cp "$SRC/LICENSE" app/src/main/assets/licenses/llama.cpp.txt
case "${BAND2_MODEL:-artist}" in
artist)
  MODEL_URL="https://huggingface.co/unsloth/Qwen3.5-4B-GGUF/resolve/5f544fe/Qwen3.5-4B-UD-IQ2_M.gguf"
  MODEL_SHA="cb4c45ca42c0d7777667e94e3963f8e59e939b3665098328ce601feb5be129c1"
  MODEL_ID="qwen35-4b-iq2m"
  LICENSE_URL="https://huggingface.co/Qwen/Qwen3.5-4B/raw/main/LICENSE"
  ;;
full)
  MODEL_URL="https://huggingface.co/unsloth/Qwen3.5-2B-GGUF/resolve/e16cafb2dd14c4371d49ba6447e0e9cb558b4bc9/Qwen3.5-2B-Q4_K_M.gguf"
  MODEL_SHA="aaf42c8b7c3cab2bf3d69c355048d4a0ee9973d48f16c731c0520ee914699223"
  MODEL_ID="qwen35-2b-q4km"
  LICENSE_URL="https://huggingface.co/Qwen/Qwen3.5-2B/raw/main/LICENSE"
  ;;
performance)
  MODEL_URL="https://huggingface.co/ggml-org/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_0.gguf"
  MODEL_SHA="da2572f16c06133561ce56accaa822216f2391ef4d37fba427801cd6736417d4"
  MODEL_ID="qwen3-06b-q4"
  LICENSE_URL="https://huggingface.co/Qwen/Qwen3-0.6B/raw/main/LICENSE"
  ;;
*) exit 2;;
esac
curl --fail --location --retry 3 -o app/src/main/assets/producer.gguf "$MODEL_URL"
echo "$MODEL_SHA  app/src/main/assets/producer.gguf" | sha256sum -c -
printf '%s\n' "$MODEL_ID" > app/src/main/assets/model-id.txt
printf '%s\n' "$MODEL_SHA" > app/src/main/assets/model-sha.txt
curl --fail --location --retry 3 -o app/src/main/assets/licenses/Qwen.txt "$LICENSE_URL"

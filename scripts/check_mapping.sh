#!/usr/bin/env bash
# Some engines make Kotlin/Java objects from native code, by name. If the shrinker renames those classes the app closes the
# moment the engine is used, and only in the shrunk builds. Give it the mapping.txt of such a build.
set -euo pipefail
MAP=$1
for c in ai.onnxruntime.TensorInfo ai.onnxruntime.OnnxTensor ai.onnxruntime.OnnxValue ai.onnxruntime.NodeInfo ai.onnxruntime.OrtException \
  org.tensorflow.lite.NativeInterpreterWrapper org.tensorflow.lite.Tensor com.reelcap.app.whisper.WhisperLib; do
  if ! grep -qxF "$c -> $c:" "$MAP"; then
    echo "::error::$c was renamed or removed by the shrinker ($(grep -m1 "^$c -> " "$MAP" || echo "not in the app")). Its engine finds it by name: see app/proguard-rules.pro."
    exit 1
  fi
done
echo "native engines: their classes kept their names"

#!/bin/bash -e
# Restore the ONNX models from the last complete release into gitignored assets.
# Verify every artifact against the inference contract in ml/Models.kt.
cd "$(dirname "$0")/.."
REPO=../..  # monorepo root: model tooling and the bench venv live there
DEST=app/src/main/assets/models
mkdir -p "$DEST"

# YOLO11n-seg is exported locally; it is not present in the historical APK below.
if [ ! -s "$DEST/yolo11n-seg.onnx" ]; then
  if [ -x "$REPO/.venv-bench/bin/python" ]; then
    "$REPO/.venv-bench/bin/python" "$REPO/models/export_person.py"
  else
    python3 "$REPO/models/export_person.py"
  fi
fi

MODELS=(genderage.onnx htdemucs_s26_f16.onnx nsfw_mnv2_140_int8.onnx yamnet.onnx)
for model in "${MODELS[@]}"; do
  if [ ! -s "$DEST/$model" ]; then
    APK=$(mktemp)
    trap 'rm -f "$APK"' EXIT
    curl -fL --retry 3 -o "$APK" \
      https://github.com/haithamassoli/NaqiHalalVideoFilter/releases/download/v1.4.4/naqi-1.4.4.apk
    for missing in "${MODELS[@]}"; do
      [ -s "$DEST/$missing" ] || unzip -p "$APK" "assets/models/$missing" > "$DEST/$missing"
    done
    break
  fi
done

# Spleeter 2-stem (the Fast music remover) is the one Naqi Web builds; build it there and copy it over.
if [ ! -s "$DEST/spleeter-2stems.onnx" ]; then
  [ -s "$REPO/apps/web/public/models/spleeter-2stems.onnx" ] || "$REPO/apps/web/scripts/build-spleeter.sh"
  cp "$REPO/apps/web/public/models/spleeter-2stems.onnx" "$DEST/"
fi

shasum -a 256 -c <<EOF
4fde69b1c810857b88c64a335084f1c3fe8f01246c9a191b48c7bb756d6652fb  $DEST/genderage.onnx
df8a2c2c8dd06ca279f58646dacc007b3e1e07436f31a3189408f0336c56eba5  $DEST/htdemucs_s26_f16.onnx
6070dd6da875025b4c8df960a3a46dff583fb2bf8a499e214f98a8984674bba9  $DEST/nsfw_mnv2_140_int8.onnx
afe82472f2f6250570b63d4f106e7a74b5232cfd17086d39076d80a4273d01f8  $DEST/yamnet.onnx
3dc5eaf764fc3c12daa4b69a295be426eb0870dbd400afe09c18d0f66e3a50de  $DEST/spleeter-2stems.onnx
a119f46d1eb44acefb071c9733b2f12fc9bd89cfc581f7df4151cdb6ba758c41  $DEST/yolo11n-seg.onnx
EOF

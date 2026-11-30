#!/bin/bash
# Porpoise 5.0: SMAA's compute shaders into src/porpoise_smaa_shaders.inc, and
# its two lookup textures into src/porpoise_smaa_textures.inc. Run by hand
# after changing shaders/smaa (glslangValidator, python3).
set -euo pipefail
here=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
root="$here/../.."
out="$root/src/porpoise_smaa_shaders.inc"
tmp=$(mktemp -d)
: > "$out"
for pass in edges weights blend; do
    for preset in high ultra; do
        defs=(); [[ $preset == ultra ]] && defs=(-DPORPOISE_ULTRA)
        glslangValidator -V --target-env vulkan1.0 "${defs[@]}" --vn "porpoise_smaa_${pass}_${preset}" \
            -o "$tmp/$pass-$preset.inc" "$here/$pass.comp" >/dev/null
        cat "$tmp/$pass-$preset.inc" >> "$out"
    done
done
rm -rf "$tmp"
python3 "$here/textures.py" "$root/src/porpoise_smaa_textures.inc" "${SMAA_TEXTURES:-/tmp/smaa/Textures}" # a checkout of iryoku/smaa

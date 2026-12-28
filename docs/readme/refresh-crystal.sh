#!/usr/bin/env bash
# Выполнять после crystalGallery в обоих модулях. Для обложки нужен ImageMagick.
set -eu
cd "$(dirname "$0")/crystal"
src=../../../app/build/screenshots
for lang in ru en; do
  for scene in android person calendar matrix focus; do
    cp "$src/crystal_${lang}_$scene.png" "$lang-$scene.png"
  done
  cp "$src/desktop_crystal_${lang}_today.png" "$lang-windows.png"
  cp "$src/desktop_crystal_${lang}_calendar.png" "$lang-windows-calendar.png"
  cp "$src/desktop_crystal_${lang}_notes.png" "$lang-notes.png"
  convert "$lang-windows.png" "$lang-android.png" -resize x1080 -bordercolor '#10161d' -border 14x24 +append -border 10x0 -depth 8 "cover-$lang.png"
done

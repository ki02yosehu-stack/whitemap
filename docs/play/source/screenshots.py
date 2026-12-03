"""画面テストで撮ったストア用スクリーンショットを docs/play/screenshots/ にコピーする。

Play の条件（JPEG か 24 ビット PNG＝透過なし、長辺 3840px 以下・短辺 320px 以上、縦横比 2:1 以内）を確かめ、
透過を白で塗りつぶしてから保存する。

    ./gradlew testGithubDebugUnitTest --tests '*StoreScreenshot*'
    python3 docs/play/source/screenshots.py
"""
import glob
import os

from PIL import Image

SRC = "app/build/outputs/store-screenshots"
DST = "docs/play/screenshots"

os.makedirs(DST, exist_ok=True)
for path in sorted(glob.glob(os.path.join(SRC, "*.png"))):
    im = Image.open(path).convert("RGBA")
    w, h = im.size
    assert 320 <= min(w, h) and max(w, h) <= 3840, (path, w, h)
    assert max(w, h) <= 2 * min(w, h), (path, w, h)
    flat = Image.new("RGB", im.size, "white")
    flat.paste(im, mask=im.getchannel("A"))
    out = os.path.join(DST, os.path.basename(path))
    flat.save(out, optimize=True)
    print(out, w, h)

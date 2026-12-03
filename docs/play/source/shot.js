// アイコンとフィーチャー グラフィックを PNG にする: python3 feature.py ja && python3 feature.py en && node shot.js "$PWD"（このフォルダで実行）
const { chromium } = require('playwright');
(async () => {
  const b = await chromium.launch();
  const [,, dir] = process.argv;
  for (const [f, w, h, out] of [['icon.html',512,512,'icon-512.png'],['feature-ja.html',1024,500,'feature-graphic.png'],['feature-en.html',1024,500,'feature-graphic-en.png']]) {
    const p = await b.newPage({ viewport: { width: w, height: h }, deviceScaleFactor: 1 });
    await p.goto('file://' + dir + '/' + f); await p.evaluate(() => document.fonts.ready); await p.waitForTimeout(500);
    await p.screenshot({ path: dir + '/' + out, clip: { x: 0, y: 0, width: w, height: h } });
  }
  await b.close();
})();

// public/gloss.svg → public/gloss.png(256) + public/gloss.ico(16~256). Electron(headless)로 그려서 따로 그림 도구가 필요 없다.
//   npx electron scripts/icons.cjs --ozone-platform=headless
// 결과 파일은 저장소에 넣는다(아이콘을 바꿀 때만 다시 돌린다).
const {app, BrowserWindow} = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const pub = path.resolve(__dirname, '../public');
const SIZES = [16, 24, 32, 48, 64, 128, 256];

app.whenReady().then(async () => {
  const svg = fs.readFileSync(path.join(pub, 'gloss.svg'), 'utf8');
  const win = new BrowserWindow({show: false, width: 256, height: 256, frame: false, transparent: true, webPreferences: {offscreen: true}});
  const pngs = [];
  for (const size of SIZES) {
    win.setContentSize(size, size);
    const html = `<html><body style="margin:0;background:transparent"><img src="data:image/svg+xml;base64,${Buffer.from(svg).toString('base64')}" width="${size}" height="${size}" style="display:block"></body></html>`;
    await win.loadURL('data:text/html;base64,' + Buffer.from(html).toString('base64'));
    await new Promise(r => setTimeout(r, 200));
    const image = (await win.webContents.capturePage({x: 0, y: 0, width: size, height: size})).resize({width: size, height: size, quality: 'best'});
    pngs.push(image.toPNG());
  }
  fs.writeFileSync(path.join(pub, 'gloss.png'), pngs[pngs.length - 1]);
  // ICO: 헤더 6바이트 + 항목 16바이트×n + PNG 데이터(Vista 이후 PNG 항목 허용).
  const header = Buffer.alloc(6); header.writeUInt16LE(0, 0); header.writeUInt16LE(1, 2); header.writeUInt16LE(SIZES.length, 4);
  const dir = Buffer.alloc(16 * SIZES.length);
  let offset = 6 + dir.length;
  SIZES.forEach((size, i) => {
    const d = i * 16;
    dir.writeUInt8(size >= 256 ? 0 : size, d); dir.writeUInt8(size >= 256 ? 0 : size, d + 1);
    dir.writeUInt8(0, d + 2); dir.writeUInt8(0, d + 3); dir.writeUInt16LE(1, d + 4); dir.writeUInt16LE(32, d + 6);
    dir.writeUInt32LE(pngs[i].length, d + 8); dir.writeUInt32LE(offset, d + 12);
    offset += pngs[i].length;
  });
  fs.writeFileSync(path.join(pub, 'gloss.ico'), Buffer.concat([header, dir, ...pngs]));
  console.log('icons: ' + SIZES.join(', '));
  app.exit(0);
});

// public/gloss.svg → public/gloss.png(256) + public/gloss.ico(16~256) + public/gloss.icns(Mac, 16~1024).
// Electron(headless)로 그려서 따로 그림 도구가 필요 없다(Linux에서도 Mac 아이콘을 만든다).
//   npx electron scripts/icons.cjs --ozone-platform=headless
// 결과 파일은 저장소에 넣는다(아이콘을 바꿀 때만 다시 돌린다).
const {app, BrowserWindow} = require('electron');
const fs = require('node:fs');
const path = require('node:path');
const pub = path.resolve(__dirname, '../public');
const SIZES = [16, 24, 32, 48, 64, 128, 256];
// Mac 아이콘: 애플 격자처럼 1024 캔버스에 824 크기(여백 약 10%)로 그려 다른 Mac 앱 아이콘과 크기를 맞춘다.
// [ICNS 형식, 픽셀]. ic11~ic14는 Retina(@2x). 항목은 모두 PNG.
const ICNS = [['icp4', 16], ['icp5', 32], ['icp6', 64], ['ic07', 128], ['ic08', 256], ['ic09', 512], ['ic10', 1024],
  ['ic11', 32], ['ic12', 64], ['ic13', 256], ['ic14', 512]];
const MAC_SCALE = 824 / 1024;

app.whenReady().then(async () => {
  const svg = fs.readFileSync(path.join(pub, 'gloss.svg'), 'utf8');
  const win = new BrowserWindow({show: false, width: 256, height: 256, frame: false, transparent: true, webPreferences: {offscreen: true}});
  async function render(size, scale = 1) {
    win.setContentSize(size, size);
    const inner = Math.round(size * scale), pad = Math.floor((size - inner) / 2);
    const html = `<html><body style="margin:0;background:transparent"><img src="data:image/svg+xml;base64,${Buffer.from(svg).toString('base64')}" width="${inner}" height="${inner}" style="display:block;margin:${pad}px 0 0 ${pad}px"></body></html>`;
    await win.loadURL('data:text/html;base64,' + Buffer.from(html).toString('base64'));
    await new Promise(r => setTimeout(r, 200));
    return (await win.webContents.capturePage({x: 0, y: 0, width: size, height: size})).resize({width: size, height: size, quality: 'best'}).toPNG();
  }
  const pngs = [];
  for (const size of SIZES) pngs.push(await render(size));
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
  // ICNS: 'icns' + 전체 길이(BE) + [형식 4바이트 + 항목 길이(BE, 머리 8바이트 포함) + PNG]×n.
  const mac = new Map();
  for (const size of new Set(ICNS.map(([, s]) => s))) mac.set(size, await render(size, MAC_SCALE));
  const entries = ICNS.map(([type, size]) => {
    const head = Buffer.alloc(8); head.write(type, 0, 'ascii'); head.writeUInt32BE(8 + mac.get(size).length, 4);
    return Buffer.concat([head, mac.get(size)]);
  });
  const icnsHead = Buffer.alloc(8); icnsHead.write('icns', 0, 'ascii');
  icnsHead.writeUInt32BE(8 + entries.reduce((n, e) => n + e.length, 0), 4);
  fs.writeFileSync(path.join(pub, 'gloss.icns'), Buffer.concat([icnsHead, ...entries]));
  console.log('icons: ' + SIZES.join(', ') + ' · icns: ' + [...mac.keys()].join(', '));
  app.exit(0);
});

// 실제 Electron + JVM 백엔드로 주요 흐름을 눌러 보고 화면을 찍는다(개발 PC 점검용; 실계정·네트워크 없이).
//   source desktop/scripts/env.sh && npm --prefix desktop/ui run build && ./gradlew -p desktop stageLib && npm --prefix desktop/ui run smoke
//   배포본 점검: GLOSS_SMOKE_APP=<꺼낸 Gloss>/resources/app GLOSS_DESKTOP_HOME=<꺼낸 Gloss> npm --prefix desktop/ui run smoke
// 화면은 GLOSS_SHOTS(기본 desktop/build/smoke)에 PNG로. Linux에서 디스플레이 없이 돌리려고 Chromium headless(ozone)를 쓴다.
const {spawn} = require('node:child_process');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const ui = path.resolve(__dirname, '..');
const shots = process.env.GLOSS_SHOTS || path.resolve(ui, '../build/smoke');
fs.rmSync(shots, {recursive: true, force: true});
fs.mkdirSync(shots, {recursive: true});
const data = fs.mkdtempSync(path.join(os.tmpdir(), 'gloss-smoke-'));
// GLOSS_SMOKE_APP: 배포 ZIP에서 꺼낸 resources/app(그 경우 GLOSS_DESKTOP_HOME = 꺼낸 Gloss 폴더)로 같은 점검을 돌린다.
const args = [process.env.GLOSS_SMOKE_APP ? path.resolve(process.env.GLOSS_SMOKE_APP) : ui];
if (process.platform === 'linux' && !process.env.GLOSS_SMOKE_DISPLAY) args.push('--ozone-platform=headless', '--disable-gpu');
const child = spawn(require('electron'), args, {stdio: 'inherit', env: {...process.env,
  GLOSS_DATA_HOME: data, GLOSS_NO_UPDATE_CHECK: '1', GLOSS_SMOKE_SCRIPT: path.join(__dirname, 'smoke-driver.cjs'), GLOSS_SHOTS: shots}});
child.on('exit', code => {
  fs.rmSync(data, {recursive: true, force: true});
  console.log(code === 0 ? `점검 통과, 화면: ${shots}` : `점검 실패(${code})`);
  process.exit(code ?? 1);
});

// 개발 실행: UI 빌드 → JVM jar·의존성 모으기(build/stage/lib) → Electron.
//   source desktop/scripts/env.sh && npm --prefix desktop/ui run dev
// 실제 데이터 폴더 대신 GLOSS_DATA_HOME=/tmp/gloss-dev 처럼 따로 쓰는 것을 권장한다.
const {spawnSync, spawn} = require('node:child_process');
const path = require('node:path');
const fs = require('node:fs');
const ui = path.resolve(__dirname, '..');
const root = path.resolve(ui, '../..');
const win = process.platform === 'win32';
const run = (cmd, args, cwd) => { const r = spawnSync(cmd, args, {cwd, stdio: 'inherit', shell: win}); if (r.status !== 0) process.exit(r.status ?? 1); };

run(win ? 'npx.cmd' : 'npx', ['vite', 'build'], ui);
run(path.join(root, win ? 'gradlew.bat' : 'gradlew'), ['-p', 'desktop', 'stageLib', '-q'], root);
const electron = require('electron');
if (!fs.existsSync(electron)) { console.error('Electron 실행 파일이 없어요: node node_modules/electron/install.js'); process.exit(1); }
const child = spawn(electron, [ui, ...process.argv.slice(2)], {stdio: 'inherit', env: process.env});
child.on('exit', code => process.exit(code ?? 0));

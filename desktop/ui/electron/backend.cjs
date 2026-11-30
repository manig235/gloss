// JVM 백엔드를 찾고 띄운다. 배포본: 앱 폴더의 jre/ + lib/ + runtime/. 개발: desktop/build/stage/lib + JAVA_HOME(또는 PATH의 java).
const fs = require('node:fs');
const path = require('node:path');
const {spawn} = require('node:child_process');

/** 앱 폴더(jre·lib·runtime이 있는 곳). Windows·Linux는 실행 파일 옆, Mac 앱 번들은 Contents/Resources. */
function appHome(app) {
  if (process.env.GLOSS_DESKTOP_HOME) return path.resolve(process.env.GLOSS_DESKTOP_HOME);
  if (!app.isPackaged) return path.resolve(__dirname, '../..');
  return process.platform === 'darwin' ? process.resourcesPath : path.dirname(process.execPath);
}

/** 사용자 데이터 폴더(JVM의 AppPaths와 같은 규칙). 테스트는 GLOSS_DATA_HOME으로 따로. */
function dataHome(app) {
  if (process.env.GLOSS_DATA_HOME) return path.resolve(process.env.GLOSS_DATA_HOME);
  if (process.platform === 'win32') return path.join(process.env.LOCALAPPDATA || app.getPath('appData'), 'Gloss');
  if (process.platform === 'darwin') return path.join(app.getPath('home'), 'Library/Application Support/Gloss');
  return path.join(process.env.XDG_DATA_HOME || path.join(app.getPath('home'), '.local/share'), 'gloss');
}

function javaPath(home, packaged) {
  const exe = process.platform === 'win32' ? 'java.exe' : 'java';
  const bundled = [path.join(home, 'jre/bin', exe), path.join(home, 'jre/Contents/Home/bin', exe)].find(p => fs.existsSync(p));
  if (bundled) return bundled;
  if (packaged) return null;
  if (process.env.GLOSS_JAVA) return process.env.GLOSS_JAVA;
  if (process.env.JAVA_HOME) return path.join(process.env.JAVA_HOME, 'bin', exe);
  return exe;
}

function libDir(home, packaged) {
  const lib = path.join(home, 'lib');
  if (packaged || fs.existsSync(path.join(lib))) return lib;
  return path.join(home, 'build/stage/lib');
}

function startBackend({app, home, data}) {
  const java = javaPath(home, app.isPackaged);
  if (!java) throw Error('동봉된 Java를 찾지 못했어요. 앱을 다시 받아 주세요.');
  const lib = libDir(home, app.isPackaged);
  const env = {...process.env};
  delete env.JAVA_TOOL_OPTIONS; delete env._JAVA_OPTIONS; delete env.JDK_JAVA_OPTIONS;
  const args = ['-Xmx1g', '-Djava.awt.headless=true', '-Dfile.encoding=UTF-8', '-Dstdout.encoding=UTF-8', `-Dgloss.home=${home}`, `-Dgloss.data=${data}`,
    '-cp', path.join(lib, '*'), 'io.github.manig235.gloss.desktop.BridgeMainKt'];
  return spawn(java, args, {cwd: home, stdio: ['pipe', 'pipe', 'pipe'], windowsHide: true, env});
}

module.exports = {appHome, dataHome, startBackend};

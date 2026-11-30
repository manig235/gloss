// 새 버전 확인(영민이 updates.cjs와 같은 방식). GitHub 공개 releases에서 이 OS의 태그(windows-v*, mac-v*)만 본다.
// 안드로이드 Latest(v*)는 쓰지 않는다. 업로드가 끝난 정확한 자산만 고르고, 내려받기는 브라우저로(앱이 직접 설치하지 않는다).
const fs = require('node:fs');
const REPO = 'https://github.com/manig235/gloss';
const API = 'https://api.github.com/repos/manig235/gloss/releases';
const INTERVAL = 6 * 60 * 60 * 1000, RETRY = 60 * 60 * 1000;
const parse = v => /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/.test(v || '') ? v.split('.').map(Number) : null;
function newer(a, b) { const x = parse(a), y = parse(b); if (!x || !y) return false; for (let i = 0; i < 3; i++) if (x[i] !== y[i]) return x[i] > y[i]; return false; }

/** 플랫폼별 태그 접두사와 자산 이름(package_windows.py·package_mac.py가 만드는 이름). Mac은 CPU별 dmg:
 *  Apple Silicon에서 Rosetta로 도는 x64 앱이면 main.cjs가 arch='arm64'를 넘겨 네이티브 dmg로 옮겨 가게 한다. */
function channel(platform, arch) {
  if (platform === 'win32') return {tag: 'windows', assets: v => [`gloss-windows-x64-v${v}.zip`, `gloss-windows-x64-setup-v${v}.exe`]};
  if (platform === 'darwin') return {tag: 'mac', assets: v => [`gloss-mac-${arch === 'arm64' ? 'arm64' : 'x64'}-v${v}.dmg`]};
  return null;
}

function pick(releases, current, ch) {
  if (!ch || !parse(current) || !Array.isArray(releases)) return null;
  let best = null;
  for (const release of releases) {
    if (!release || release.draft || release.prerelease) continue;
    const match = new RegExp(`^${ch.tag}-v(\\d+\\.\\d+\\.\\d+)$`).exec(release.tag_name || '');
    if (!match || !newer(match[1], current)) continue;
    const version = match[1], names = ch.assets(version);
    const asset = (release.assets || []).find(a => names.includes(a?.name) && a.state === 'uploaded');
    if (!asset || asset.browser_download_url !== `${REPO}/releases/download/${ch.tag}-v${version}/${asset.name}`) continue;
    if (!best || newer(version, best.version)) best = {version, url: asset.browser_download_url, releaseUrl: `${REPO}/releases/tag/${ch.tag}-v${version}`, text: `Gloss ${version} 업데이트가 있어요.`, notes: typeof release.body === 'string' ? release.body.slice(0, 4000) : ''};
  }
  return best;
}

function createUpdater({file, current, fetcher, platform = process.platform, arch = process.arch, clock = Date.now, onChange = () => {}}) {
  const ch = channel(platform, arch);
  let cache = {};
  try { if (fs.statSync(file).size <= 16000) cache = JSON.parse(fs.readFileSync(file, 'utf8')) || {}; } catch {}
  let available = cache.available && cache.available.version && newer(cache.available.version, current) ? cache.available : null;
  let checking = false, error = null, pending = null, retryAt = 0;
  let checkedAt = Number.isSafeInteger(cache.checkedAt) ? Math.min(cache.checkedAt, clock()) : 0;
  const snapshot = () => ({available, checking, error, checkedAt});
  const save = () => { try { fs.writeFileSync(file + '.tmp', JSON.stringify({available, checkedAt})); fs.renameSync(file + '.tmp', file); } catch {} };
  async function fetchReleases() {
    const response = await fetcher(`${API}?per_page=50`, {headers: {Accept: 'application/vnd.github+json'}, signal: AbortSignal.timeout(15000)});
    if (!response.ok) throw Error('Update unavailable');
    const text = await response.text();
    if (text.length > 4 * 1024 * 1024) throw Error('Update response too large');
    return JSON.parse(text);
  }
  function check(force = false) {
    if (!ch) return Promise.resolve(snapshot());
    if (pending) return pending;
    if (!force && (clock() < retryAt || (checkedAt > 0 && clock() - checkedAt < INTERVAL))) return Promise.resolve(snapshot());
    checking = true; error = null; onChange(snapshot());
    pending = (async () => {
      try { available = pick(await fetchReleases(), current, ch); checkedAt = clock(); retryAt = 0; save(); }
      catch { retryAt = clock() + RETRY; error = '업데이트를 확인하지 못했어요. 잠시 뒤 다시 시도해 주세요.'; }
      finally { checking = false; pending = null; onChange(snapshot()); }
      return snapshot();
    })();
    return pending;
  }
  return {snapshot, check};
}

module.exports = {createUpdater, pick, channel, newer, INTERVAL};

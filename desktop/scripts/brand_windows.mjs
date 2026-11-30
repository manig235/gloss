// Windows 실행 파일(Electron 사본)에 Gloss 아이콘·버전 정보를 넣고 확인한다(영민이 brand_windows.cjs와 같은 방식).
//   node desktop/scripts/brand_windows.mjs <Gloss.exe>        넣기 + 확인
//   node desktop/scripts/brand_windows.mjs --verify <exe|->   확인만(- = 표준 입력)
import fs from 'node:fs';
import path from 'node:path';
import assert from 'node:assert/strict';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const ui = path.resolve(here, '../ui');
const R = createRequire(path.join(ui, 'package.json'))('resedit/cjs');
const {load} = R;
const ResEdit = await load();
const icon = ResEdit.Data.IconFile.from(fs.readFileSync(path.join(ui, 'public/gloss.ico')));
const bytes = item => Buffer.from(item.isRaw() ? item.bin : item.generate());

function verify(binary) {
  const exe = ResEdit.NtExecutable.from(binary, {ignoreCert: true});
  const resources = ResEdit.NtExecutableResource.from(exe);
  const groups = ResEdit.Resource.IconGroupEntry.fromEntries(resources.entries);
  assert(groups.length > 0, '실행 파일에 아이콘이 없어요');
  for (const group of groups) {
    const images = group.getIconItemsFromEntries(resources.entries);
    assert.equal(images.length, icon.icons.length, '아이콘 크기가 빠졌어요');
    images.forEach((item, i) => assert(bytes(item).equals(bytes(icon.icons[i].data)), '다른 아이콘이 남아 있어요'));
  }
  const info = ResEdit.Resource.VersionInfo.fromEntries(resources.entries)[0];
  assert.equal(info.getStringValues({lang: 1033, codepage: 1200}).ProductName, 'Gloss');
  console.log('PASS: Gloss 아이콘(' + icon.icons.map(i => i.data.width || 256).join(', ') + ' px)·버전 정보');
}

if (process.argv[2] === '--verify') verify(fs.readFileSync(process.argv[3] === '-' ? 0 : process.argv[3]));
else {
  const target = process.argv[2];
  const exe = ResEdit.NtExecutable.from(fs.readFileSync(target), {ignoreCert: true});
  const resources = ResEdit.NtExecutableResource.from(exe);
  const groups = ResEdit.Resource.IconGroupEntry.fromEntries(resources.entries);
  assert(groups.length > 0, 'Electron 원본에 아이콘 그룹이 없어요');
  for (const group of groups) ResEdit.Resource.IconGroupEntry.replaceIconsForResource(resources.entries, group.id, group.lang, icon.icons.map(i => i.data));
  const version = JSON.parse(fs.readFileSync(path.join(ui, 'package.json'), 'utf8')).version.split('.').map(Number);
  for (const info of ResEdit.Resource.VersionInfo.fromEntries(resources.entries)) {
    info.setFileVersion(...version, 0, 1033); info.setProductVersion(...version, 0, 1033);
    info.setStringValues({lang: 1033, codepage: 1200}, {FileDescription: 'Gloss', ProductName: 'Gloss', InternalName: 'Gloss', OriginalFilename: 'Gloss.exe', CompanyName: 'Gloss', LegalCopyright: 'Apache-2.0'});
    info.outputToResourceEntries(resources.entries);
  }
  resources.outputResource(exe);
  const output = Buffer.from(exe.generate());
  verify(output);
  fs.writeFileSync(target, output);
}
